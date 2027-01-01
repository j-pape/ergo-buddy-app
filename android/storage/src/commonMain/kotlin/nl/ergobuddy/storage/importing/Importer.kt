package nl.ergobuddy.storage.importing

import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.FavoriteRepository
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.ProfileRepository
import nl.ergobuddy.storage.SampleFile
import nl.ergobuddy.storage.SessionRepository
import nl.ergobuddy.storage.SyncKind
import nl.ergobuddy.storage.SyncState
import nl.ergobuddy.storage.toEntity
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** What an export holds, for the report. */
enum class ImportKind { PROFILE, DEVICE, SESSION, FAVORITE, WORKOUT, MEASUREMENT, PLAN, TEST_ADVICE }

enum class SkipReason {
    /** The phone already has exactly this. */
    ALREADY_PRESENT,

    /** The phone has something else under the same key; it was kept. */
    LOCAL_KEPT,

    /** The file has a running plan and the phone too. */
    ACTIVE_PLAN_EXISTS,
}

data class Skipped(val kind: ImportKind, val label: String, val reason: SkipReason)

sealed interface ImportReport {
    /** The file was refused and nothing changed. [reason] names the place in the file. */
    data class Rejected(val reason: String) : ImportReport

    /**
     * @property added what was new, per kind
     * @property replaced what overwrote something local: an explicitly replaced profile, or a workout with a newer version
     * @property skipped everything in the file that was not stored, with why
     */
    data class Imported(
        val format: Int,
        val added: Map<ImportKind, Int>,
        val replaced: Map<ImportKind, Int>,
        val skipped: List<Skipped>,
    ) : ImportReport
}

/**
 * Restores an export (format 1 to 4). The whole file is checked before anything is written, and everything is stored in one transaction: all or
 * nothing. Importing twice gives no duplicates. Local data is never overwritten, except a workout by a newer version of it and the profile when
 * [import] is told to. The link with an account is not restored: link again afterwards.
 */
class Importer(private val db: ErgoDatabase, private val fileSystem: FileSystem, private val root: Path) {
    private val sessions = SessionRepository(db, fileSystem, root)

    /** A failure while storing (a full disk, for instance) is thrown, with nothing changed. */
    suspend fun import(json: String, replaceProfile: Boolean = false, dryRun: Boolean = false): ImportReport {
        val data = try {
            ExportParser.parse(json)
        } catch (e: InvalidExport) {
            return ImportReport.Rejected(e.message.orEmpty())
        }
        val tally = Tally()
        val files = mutableListOf<Path>()
        var done = false
        try {
            db.transactions().run {
                store(data, replaceProfile, tally, files, dryRun)
                // a preview does exactly what an import does and then rolls back
                if (dryRun) throw RollBack()
            }
            done = true
        } catch (_: RollBack) {
            done = true
        } finally {
            if (!done) files.forEach { fileSystem.delete(it, mustExist = false) }
        }
        // the imported sessions get their energy (and what fits beside their neighbours) now; a problem there never fails the import, the app fills it in later
        if (!dryRun && (tally.added[ImportKind.SESSION] ?: 0) > 0) {
            try { sessions.backfillEnergy() } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: Exception) { }
        }
        return ImportReport.Imported(data.format, tally.added, tally.replaced, tally.skipped)
    }

    private class RollBack : Exception()

    private class Tally {
        val added = mutableMapOf<ImportKind, Int>()
        val replaced = mutableMapOf<ImportKind, Int>()
        val skipped = mutableListOf<Skipped>()

        fun add(kind: ImportKind) { added[kind] = (added[kind] ?: 0) + 1 }
        fun replace(kind: ImportKind) { replaced[kind] = (replaced[kind] ?: 0) + 1 }
        fun skip(kind: ImportKind, label: String, same: Boolean) {
            skipped += Skipped(kind, label, if (same) SkipReason.ALREADY_PRESENT else SkipReason.LOCAL_KEPT)
        }
    }

    private suspend fun store(data: ExportData, replaceProfile: Boolean, tally: Tally, files: MutableList<Path>, dryRun: Boolean) {
        data.profile?.let { profile ->
            val repository = ProfileRepository(db.profile())
            val local = repository.get()
            when {
                local == null -> { repository.save(profile); tally.add(ImportKind.PROFILE) }
                local == profile -> tally.skip(ImportKind.PROFILE, profile.name, same = true)
                replaceProfile -> { repository.save(profile); tally.replace(ImportKind.PROFILE) }
                else -> tally.skip(ImportKind.PROFILE, profile.name, same = false)
            }
        }

        val devices = db.devices().all().associateBy { it.address }
        for (device in data.devices) {
            val local = devices[device.address]
            if (local == null) { db.devices().upsert(device); tally.add(ImportKind.DEVICE) }
            else tally.skip(ImportKind.DEVICE, device.name, same = local == device)
        }

        val sessionIds = storeSessions(data.sessions, data.format, tally, files, dryRun)

        val favorites = db.favorites().all().map { it.workoutId }.toSet()
        for (favorite in data.favorites) {
            if (favorite.workoutId in favorites) tally.skip(ImportKind.FAVORITE, favorite.workoutId, same = true)
            else { FavoriteRepository(db).set(favorite.workoutId, true, favorite.createdAt); tally.add(ImportKind.FAVORITE) }
        }

        for (workout in data.workouts) {
            val local = db.workouts().get(workout.id)
            when {
                local == null -> { db.workouts().upsert(workout); tally.add(ImportKind.WORKOUT) }
                workout.version > local.version -> { db.workouts().upsert(workout); tally.replace(ImportKind.WORKOUT) }
                else -> tally.skip(ImportKind.WORKOUT, workout.name, same = local.version == workout.version && local.document == workout.document)
            }
        }

        for (imported in data.fitness) {
            val sessionId = sessionIds.getValue(imported.sessionUuid)
            val measurement = imported.measurement.copy(sessionId = sessionId)
            val local = db.fitness().ofSession(sessionId)
            if (local == null) { db.fitness().upsert(measurement); tally.add(ImportKind.MEASUREMENT) }
            else tally.skip(ImportKind.MEASUREMENT, imported.sessionUuid, same = local == measurement)
        }

        for (stored in data.plans) {
            val plan = stored.plan
            val same = db.plans().all().firstOrNull { it.createdAt == plan.createdAt && it.goal == plan.goal && it.startEpochDay == plan.startEpochDay }
            when {
                same != null -> tally.skip(ImportKind.PLAN, plan.goal, same = same.copy(id = 0, remoteId = null, remoteVersion = null, remoteState = null) == plan)
                plan.status == PlanEntity.ACTIVE && db.plans().active() != null ->
                    tally.skipped += Skipped(ImportKind.PLAN, plan.goal, SkipReason.ACTIVE_PLAN_EXISTS)
                else -> { db.plans().save(plan, stored.weeks, stored.workouts, stored.ownWorkouts); tally.add(ImportKind.PLAN) }
            }
        }

        data.testAdvice?.let { advice ->
            val local = db.testAdvice().get()
            if (local == null) { db.testAdvice().save(advice); tally.add(ImportKind.TEST_ADVICE) }
            else tally.skip(ImportKind.TEST_ADVICE, "test suggestion", same = local == advice)
        }

        restoreTombstones(data)
    }

    /** Returns the local session id of every session in the file. */
    private suspend fun storeSessions(
        imported: List<ImportedSession>, format: Int, tally: Tally, files: MutableList<Path>, dryRun: Boolean,
    ): Map<String, Long> {
        val dao = db.sessions()
        val ids = HashMap<String, Long>()
        for ((uuid, record) in imported.sortedBy { it.sourceId }) {
            // by id first; else by what identifies a session, for sessions that got their id in another way (format 1, the migration)
            val local = dao.byUuid(uuid) ?: dao.allEntities().firstOrNull {
                it.startedAt == record.startedAtMs && it.durationS == record.durationSec && it.workoutName == record.workoutName
            }
            if (local != null) {
                ids[uuid] = local.id
                val stored = sessions.get(local.id)!!.record.copy(samples = sessions.loadSamples(local.id))
                tally.skip(ImportKind.SESSION, "${record.workoutName} (${record.startedAtMs})", same = stored.comparable() == record.comparable())
                continue
            }
            val name = if (record.samples.isEmpty()) null else "s-$uuid.ebs"
            if (name != null && !dryRun) {
                fileSystem.createDirectories(root)
                val tmp = root / "$name.tmp"
                files += tmp
                files += root / name
                // format 1 is from before the distance was computed from watts: marked, so the distance shown comes from the samples
                fileSystem.sink(tmp).buffer().use { SampleFile.write(it, record.samples, machineDistance = format == 1) }
                fileSystem.atomicMove(tmp, root / name)
            }
            ids[uuid] = dao.insertWithBlocks(record.toEntity(name, uuid), record.blocks.map { it.toEntity(0) })
            tally.add(ImportKind.SESSION)
        }
        return ids
    }

    /**
     * A session without what may differ for the same session: what recorded it (not in format 1) and the split and distance, which the app derives
     * from the watts while older sessions have the machine's own values stored.
     */
    private fun SessionRecord.comparable() = copy(source = null, avgSplitSec = null, distanceM = null, samples = samples.map { it.copy(splitSec = null) })

    /** Deletions that still had to reach the server (and sessions the server refuses to take again) must survive a reinstall. */
    private suspend fun restoreTombstones(data: ExportData) {
        for (item in data.syncItems) {
            // GONE and DECLINED are about a session that is here: do not send it
            val gone = item.state == SyncState.GONE || item.state == SyncState.DECLINED
            if (item.state != SyncState.PENDING_DELETE && !gone) continue
            val present = when (item.kind) {
                SyncKind.SESSION -> db.sessions().byUuid(item.entityId) != null
                SyncKind.FAVORITE -> db.favorites().all().any { it.workoutId == item.entityId }
                else -> true
            }
            // a deletion of something that is here now must not be carried out
            if (present != gone) continue
            if (db.sync().item(item.accountId, item.kind, item.entityId) == null) db.sync().putItem(item)
        }
    }
}
