package nl.ergobuddy.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import nl.ergobuddy.core.energy.Energy
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.energy.EnergyStamp
import nl.ergobuddy.core.energy.EnergyStore
import nl.ergobuddy.core.energy.SeededPick
import nl.ergobuddy.core.energy.fnv1a
import nl.ergobuddy.core.session.BlockRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.race.RaceBest
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceRecordItem
import nl.ergobuddy.core.race.RaceRecords
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** The single local profile (decision: no account). */
class ProfileRepository(private val dao: ProfileDao) {
    fun observe(): Flow<UserProfile?> = dao.observe().map { it?.toDomain() }

    suspend fun get(): UserProfile? = dao.get()?.toDomain()

    suspend fun save(profile: UserProfile) = dao.upsert(profile.toEntity())

    suspend fun clear() = dao.delete()
}

/** A stored session: its database id, its stable [uuid] and the record (with block results; samples are loaded separately with [SessionRepository.loadSamples]). */
data class StoredSession(
    val id: Long, val record: SessionRecord, val uuid: String,
    /** The energy generated in Wh (unrounded); null = none known (no power, or not computed yet). */
    val energyWh: Double? = null,
    /** The comparison shown with the energy, or null. */
    val comparisonId: String? = null,
)

/**
 * Sessions: the summary and block results in the database, the 1 Hz sample series as a file under [root] (`s-<uuid>.ebs`, older ones `s<id>.ebs`, see [SampleFile]); the
 * file path is stored relative to [root] in the session row.
 */
class SessionRepository(
    private val db: ErgoDatabase,
    private val fileSystem: FileSystem,
    private val root: Path,
) : SessionSink, EnergyStore {
    private val dao get() = db.sessions()

    /** Distance derived from watts per old session, so each sample file is read only once. */
    private val derivedDistances = HashMap<Long, Int?>()

    /**
     * The stored session as the app shows it. A session from before the distance was computed from watts (sample file `EBS1`) gets the distance
     * derived from its samples, without changing anything that is stored; without power in the samples the stored distance stays.
     */
    private fun stored(entity: SessionEntity, blocks: List<SessionBlockEntity>): StoredSession {
        val record = entity.toDomain(blocks)
        val derived = entity.samplesPath?.let { derivedDistance(entity.id, root / it) }
        // the energy is only read when the current rule computed it; before that (0) the background fill has not reached the session yet
        val current = entity.energyVersion >= Energy.VERSION
        return StoredSession(
            entity.id, if (derived != null) record.copy(distanceM = derived) else record, entity.uuid,
            energyWh = if (current) entity.energyWh else null, comparisonId = if (current) entity.comparisonId else null,
        )
    }

    private fun derivedDistance(id: Long, file: Path): Int? {
        if (id in derivedDistances) return derivedDistances[id]
        if (!fileSystem.exists(file)) return null
        val distance = runCatching {
            fileSystem.source(file).buffer().use { if (SampleFile.hasMachineDistance(it)) SampleFile.distanceFromWatts(SampleFile.read(it)) else null }
        }.getOrNull()
        derivedDistances[id] = distance
        return distance
    }

    /**
     * The sample file comes first (a temporary name, then renamed), named after the session's uuid because the database id is not known yet; the session
     * row with its blocks and the path goes in one transaction after that. A session is therefore never visible without its samples (something that
     * observes the sessions, like the fitness measurement or the sync, would otherwise see it without a series and judge it wrongly). A crash in between
     * leaves only an orphan file, which [removeOrphans] cleans up.
     */
    override suspend fun save(record: SessionRecord): Long {
        val uuid = newSessionUuid()
        val name = if (record.samples.isEmpty()) null else "s-$uuid.ebs"
        if (name != null) {
            fileSystem.createDirectories(root)
            val tmp = root / "$name.tmp"
            fileSystem.sink(tmp).buffer().use { SampleFile.write(it, record.samples) }
            fileSystem.atomicMove(tmp, root / name)
        }
        // once started the insert is finished even when the caller is cancelled: a cancellation that arrives after the commit must not cost the file of a
        // session that exists. Only a real failure removes the file again.
        try {
            return withContext(NonCancellable) {
                // the energy never makes a save fail: whatever goes wrong there leaves the session without it (the background fill tries again)
                val stamp = runCatching { stampOf(record.samples, record.blocks, record.avgPowerW, record.durationSec, uuid, null, dao.recentComparisonIds(RECENT_KNOWN)) }.getOrNull()
                val entity = record.toEntity(name, uuid).let { if (stamp == null) it else it.copy(energyWh = stamp.wh, energyVersion = Energy.VERSION, comparisonId = stamp.comparisonId) }
                dao.insertWithBlocks(entity, record.blocks.map { it.toEntity(0) })
            }
        } catch (e: Exception) {
            name?.let { fileSystem.delete(root / it, mustExist = false) }
            throw e
        }
    }

    /**
     * Deletes leftovers of an interrupted save or import in the sample folder: `s-<uuid>.ebs` that no session points to, and temporary files
     * (`s-<uuid>.ebs.tmp`, the old `s<digits>.ebs.tmp`). Nothing else is touched: not the markers that live in the same folder, not an old `s<digits>.ebs`
     * (a session of before may have lost its row, its file is still the user's data), not unknown files, not folders. A file whose age is not known, or
     * younger than [olderThanMs], stays: it may belong to a save in progress. An import writes each file just before the row of that session, so a file
     * never waits long for its row; and this runs at the start of the app, not while an import runs.
     */
    suspend fun removeOrphans(nowMs: Long, olderThanMs: Long = 10 * 60_000L): Int {
        val files = fileSystem.listOrNull(root) ?: return 0
        val used = dao.allSamplesPaths().toSet()
        var removed = 0
        for (file in files) {
            val meta = fileSystem.metadataOrNull(file) ?: continue
            if (!meta.isRegularFile) continue
            val name = file.name
            val leftover = when {
                TEMP_FILE.matches(name) -> true
                NEW_FILE.matches(name) -> name !in used
                else -> false
            }
            if (!leftover) continue
            val modified = meta.lastModifiedAtMillis ?: continue
            if (nowMs - modified < olderThanMs) continue
            fileSystem.delete(file, mustExist = false)
            removed++
        }
        return removed
    }

    // ---- energy

    override suspend fun stamp(sessionId: Long): EnergyStamp? = dao.get(sessionId)?.let {
        if (it.energyVersion >= Energy.VERSION) EnergyStamp(it.energyWh, it.comparisonId) else EnergyStamp(null, null)
    }

    override suspend fun recentComparisonIds(limit: Int): List<String> = dao.recentComparisonIds(limit)

    override suspend fun setComparison(sessionId: Long, comparisonId: String) = dao.setComparison(sessionId, comparisonId)

    /**
     * Computes the energy of the sessions that have none by the current rule ([Energy.VERSION]), oldest first and a comparison for each that fits
     * the ones before it, so that neighbours differ. Safe to run again at any time (after a crash or a restart it goes on where it was, and it
     * does nothing when everything is done); a missing or broken sample file only means the blocks or the average are used. Works in small batches
     * off the main thread, so the app stays usable. Returns how many sessions it filled in.
     */
    suspend fun backfillEnergy(batchSize: Int = 20): Int = backfillLock.withLock {
        var done = 0
        while (true) {
            val batch = dao.pendingEnergy(Energy.VERSION, batchSize)
            if (batch.isEmpty()) break
            val stamps = ArrayList<Triple<Long, Double?, String?>>()
            val chosen = ArrayList<String>() // comparisons of this batch, oldest first: not written yet, but the next session must differ from them
            for (row in batch) {
                val stamp = withContext(Dispatchers.Default) {
                    runCatching {
                        val samples = runCatching { loadSamples(row.id) }.getOrDefault(emptyList())
                        val keep = row.comparisonId?.takeIf { row.energyWh != null && row.energyVersion > 0 }
                        stampOf(samples, dao.blocksOf(row.id).map { it.toDomain() }, row.avgPowerW, row.durationS, row.uuid, keep, chosen.asReversed() + dao.comparisonIdsBefore(row.startedAt, RECENT_KNOWN))
                    }.getOrNull()
                }
                stamps += Triple(row.id, stamp?.wh, stamp?.comparisonId)
                stamp?.comparisonId?.let { chosen += it }
            }
            dao.setEnergies(stamps)
            done += stamps.size
            yield()
        }
        done
    }

    private val backfillLock = Mutex()

    /** Energy and comparison for a session. [keep] is a comparison it already has: kept while it still fits. */
    private fun stampOf(
        samples: List<SamplePoint>, blocks: List<BlockRecord>, avgPowerW: Int?, durationSec: Int, uuid: String, keep: String?, recent: List<String>,
    ): EnergyStamp {
        val wh = Energy.of(samples, blocks, avgPowerW, durationSec) ?: return EnergyStamp(null, null)
        val suitable = EnergyComparisons.suitable(wh).map { it.id }
        val comparison = if (keep != null && keep in suitable) keep
        else EnergyComparisons.choose(wh, recent, SeededPick(fnv1a(uuid))::next)?.id
        return EnergyStamp(wh, comparison)
    }

    private companion object {
        /** How many earlier comparisons are looked at when choosing (the last five are skipped, the rest tells what was not shown for longest). */
        const val RECENT_KNOWN = 30
        const val UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
        val NEW_FILE = Regex("s-$UUID\\.ebs")
        val TEMP_FILE = Regex("(s-$UUID|s[0-9]+)\\.ebs\\.tmp")
    }

    /** Newest first; without samples. */
    fun observeAll(): Flow<List<StoredSession>> = dao.observeAll().map { list -> list.map { stored(it, dao.blocksOf(it.id)) } }

    /** All sessions, newest first, without samples (for the export). */
    suspend fun all(): List<StoredSession> = dao.observeAll().first().map { stored(it, dao.blocksOf(it.id)) }

    /** The best time per race course (see [RaceRecords] for what counts); the demo rower and races with a gap or not rowed to the end never do. */
    suspend fun raceBests(): Map<String, RaceBest> = RaceRecords.bests(
        all().mapNotNull { s -> RaceGame.from(s.record.game)?.let { RaceRecordItem(s.uuid, s.record.startedAtMs, it, s.record.isDemo) } },
    )

    suspend fun get(id: Long): StoredSession? = dao.getWithBlocks(id)?.let { stored(it.session, it.blocks) }

    /** The 1 Hz series of a session; empty if there is none (or the file is gone). */
    suspend fun loadSamples(id: Long): List<SamplePoint> {
        val path = dao.get(id)?.samplesPath ?: return emptyList()
        val file = root / path
        if (!fileSystem.exists(file)) return emptyList()
        return fileSystem.source(file).buffer().use { SampleFile.read(it) }
    }

    /** Deletes a session (row, block results, sample file). If it may be on the server, its deletion is queued for sync. */
    suspend fun delete(id: Long) {
        val path = dao.get(id)?.samplesPath
        dao.deleteAndQueue(id)
        path?.let { fileSystem.delete(root / it, mustExist = false) }
        derivedDistances.remove(id)
    }

    /** "Alle gegevens wissen": all sessions and their files. Local only: nothing is queued for the server. */
    suspend fun deleteAll() {
        dao.deleteAll()
        db.sync().deleteItems(SyncKind.SESSION)
        // the whole folder, so files left behind by an interrupted save or import go too
        fileSystem.listOrNull(root)?.forEach { fileSystem.delete(it, mustExist = false) }
        derivedDistances.clear() // ids can be handed out again
    }
}

/** The paired devices (remembered, so that a workout finds them again). */
class DeviceRepository(private val dao: DeviceDao) {
    fun observeAll(): Flow<List<DeviceEntity>> = dao.observeAll()

    suspend fun all(): List<DeviceEntity> = dao.all()

    suspend fun save(device: DeviceEntity) = dao.upsert(device)

    suspend fun forget(address: String) = dao.delete(address)

    suspend fun clear() = dao.deleteAll()
}
