package nl.ergobuddy.storage

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DAO and repository tests on the JVM with bundled SQLite (an in-memory database) and a fake file system. */
class DatabaseTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val root = "/data/sessions".toPath()

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }

    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private val profile = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.5, heightCm = 172, maxHr = 185, restHr = 55, ftpW = 200, ftpTestedAt = 1_700_000_000_000,
        hrZoneMethod = HrZoneMethod.KARVONEN, powerZoneBoundsPct = listOf(50, 70, 85, 100, 115), hrZoneBounds = listOf(120, 135, 150, 170),
        createdAt = 42, onboardingDone = true,
    )

    private fun record(name: String = "Drempel 3×8", startedAt: Long = 1000, withSamples: Boolean = true, ftpCandidate: Int? = null) = SessionRecord(
        workoutId = "drempel-3x8", workoutName = name, startedAtMs = startedAt, durationSec = 2700, distanceM = 9000, avgPowerW = 180, avgHeartRate = 150,
        avgSplitSec = 125, avgSpm = 24, timeInTargetPct = 82, ftpUsedW = 200, ftpEstimated = true, completed = true, ftpCandidateW = ftpCandidate,
        blocks = listOf(
            BlockRecord(1, "Drempel 1", BlockKind.INTERVAL, "190–205 W", 480, 90, 198, 160),
            BlockRecord(0, "Warming-up", BlockKind.WARMUP, "100–130 W", 600, 70, 115, null),
            BlockRecord(2, "Rust", BlockKind.REST, "", 180, null, null, null),
        ),
        samples = if (withSamples) List(60) { SamplePoint(it + 1, 100 + it, 120, 24, 125) } else emptyList(),
    )

    @Test
    fun profileRoundTripIncludingJsonBoundsAndNulls() = runTest {
        val repo = ProfileRepository(db.profile())
        assertNull(repo.get())
        repo.save(profile)
        assertEquals(profile, repo.get())
        val minimal = UserProfile(name = "Jan", birthYear = 1970, weightKg = 90.0, heightCm = 185)
        repo.save(minimal)
        assertEquals(minimal, repo.get(), "there is only one profile row; the second save replaces the first")
        assertEquals(1, db.profile().observe().first()?.id)
        repo.clear()
        assertNull(repo.observe().first())
    }

    @Test
    fun profileEntityStoresBoundsAsJsonText() = runTest {
        ProfileRepository(db.profile()).save(profile)
        val e = db.profile().get()!!
        assertEquals("[50,70,85,100,115]", e.powerZoneBounds)
        assertEquals("[120,135,150,170]", e.hrZoneBounds)
        assertEquals("KARVONEN", e.hrZoneMethod)
        assertEquals("VROUW", e.sex)
    }

    @Test
    fun devicesAreUpsertedAndOrderedByLastSeen() = runTest {
        val dao = db.devices()
        dao.upsert(DeviceEntity("AA:01", "WaterRower", "ERGOMETER", 100))
        dao.upsert(DeviceEntity("AA:02", "Polar H10", "HEART_RATE", 200))
        dao.upsert(DeviceEntity("AA:01", "WaterRower ComModule", "ERGOMETER", 300))
        assertEquals(listOf("AA:01", "AA:02"), dao.observeAll().first().map { it.address })
        assertEquals("WaterRower ComModule", dao.observeAll().first().first().name)
        dao.delete("AA:01")
        assertEquals(1, dao.observeAll().first().size)
        dao.deleteAll()
        assertTrue(dao.observeAll().first().isEmpty())
    }

    @Test
    fun sessionWithBlocksAndSamplesRoundTrips() = runTest {
        val repo = SessionRepository(db, fs, root)
        val rec = record(ftpCandidate = 195)
        val id = repo.save(rec)
        val stored = assertNotNull(repo.get(id))
        assertEquals(id, stored.id)
        assertEquals(rec.copy(blocks = rec.blocks.sortedBy { it.index }, samples = emptyList()), stored.record)
        assertEquals(195, stored.record.ftpCandidateW)
        assertEquals(rec.samples, repo.loadSamples(id))
        val name = db.sessions().get(id)!!.samplesPath!!
        assertEquals("s-${db.sessions().get(id)!!.uuid}.ebs", name)
        assertTrue(fs.exists(root / name))
        assertFalse(fs.exists(root / "$name.tmp"))
    }

    @Test
    fun sessionWithoutSamplesHasNoFile() = runTest {
        val repo = SessionRepository(db, fs, root)
        val id = repo.save(record(withSamples = false))
        assertNull(db.sessions().get(id)!!.samplesPath)
        assertEquals(emptyList(), repo.loadSamples(id))
        assertFalse(fs.exists(root))
    }

    @Test
    fun sessionsAreListedNewestFirst() = runTest {
        val repo = SessionRepository(db, fs, root)
        repo.save(record("oud", startedAt = 1000))
        repo.save(record("nieuw", startedAt = 3000))
        repo.save(record("midden", startedAt = 2000))
        assertEquals(listOf("nieuw", "midden", "oud"), repo.observeAll().first().map { it.record.workoutName })
        assertEquals(3, repo.observeAll().first().first().record.blocks.size)
    }

    @Test
    fun deleteRemovesBlocksAndFile() = runTest {
        val repo = SessionRepository(db, fs, root)
        val a = repo.save(record("a"))
        val b = repo.save(record("b"))
        repo.delete(a)
        assertNull(repo.get(a))
        assertTrue(db.sessions().blocksOf(a).isEmpty(), "blocks are deleted with the session (cascade)")
        assertEquals(1, fs.list(root).size, "only the file of b is left")
        assertTrue(fs.exists(root / db.sessions().get(b)!!.samplesPath!!))
        assertEquals(3, db.sessions().blocksOf(b).size)
    }

    @Test
    fun deleteAllWipesEverything() = runTest {
        val repo = SessionRepository(db, fs, root)
        repo.save(record("a"))
        repo.save(record("b"))
        repo.deleteAll()
        assertTrue(repo.observeAll().first().isEmpty())
        assertTrue(fs.list(root).isEmpty())
    }

    @Test
    fun missingSampleFileGivesEmptySeries() = runTest {
        val repo = SessionRepository(db, fs, root)
        val id = repo.save(record())
        fs.delete(root / db.sessions().get(id)!!.samplesPath!!)
        assertEquals(emptyList(), repo.loadSamples(id))
    }

    @Test
    fun intListJson() {
        assertEquals("[1,2]", encodeIntList(listOf(1, 2)))
        assertNull(encodeIntList(null))
        assertEquals(listOf(1, 2), decodeIntList(" [1, 2] "))
        assertEquals(emptyList(), decodeIntList("[]"))
        assertNull(decodeIntList(null))
    }

    @Test
    fun exportJsonHasEverythingAndEscapesText() = runTest {
        val data = AppData(db, fs, root)
        data.profile.save(profile.copy(name = "Sa\"nne\n"))
        data.devices.save(DeviceEntity("AA:01", "Water\\Rower", "ERGOMETER", 5))
        data.sessions.save(record(withSamples = true))
        val json = data.exportJson(1234, "0.1.0")
        assertTrue("\"appVersion\": \"0.1.0\"" in json && "\"exportedAt\": 1234" in json, json)
        assertTrue("\"name\": \"Sa\\\"nne\\n\"" in json, json)
        assertTrue("\"name\": \"Water\\\\Rower\"" in json, json)
        assertTrue("\"workoutName\": \"Drempel 3×8\"" in json && "\"powerW\": [100,101" in json, json)
        assertTrue("\"avgPowerW\": null" in json, "missing values are null")
        assertEquals(json.count { it == '{' }, json.count { it == '}' }, "braces balance")
        assertEquals(json.count { it == '[' }, json.count { it == ']' }, "brackets balance")
    }

    @Test
    fun wipeAllRemovesRowsAndFiles() = runTest {
        val data = AppData(db, fs, root)
        data.profile.save(profile)
        data.devices.save(DeviceEntity("AA:01", "Rower", "ERGOMETER", 5))
        data.sessions.save(record())
        data.wipeAll()
        assertNull(data.profile.get())
        assertTrue(data.devices.observeAll().first().isEmpty())
        assertTrue(data.sessions.all().isEmpty())
        assertTrue(fs.list(root).isEmpty())
    }
}
