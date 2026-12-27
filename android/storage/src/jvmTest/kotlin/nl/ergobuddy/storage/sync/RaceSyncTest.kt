package nl.ergobuddy.storage.sync

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceMachine
import nl.ergobuddy.core.race.RaceGroupResult
import nl.ergobuddy.core.race.RaceGroupRow
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.testProfile
import nl.ergobuddy.storage.testRecord
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Contract 1.2: the result of a race and the sex go to the server only when its changes page asks for them, and are sent again when that changes. */
class RaceSyncTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val server = FakeSyncServer()
    private val tokens = MemoryTokenStore()
    private var appVersion = "0.6.0"
    private val data by lazy { AppData(db, fs, "/data/sessions".toPath(), tokens) }

    private fun engine() = SyncEngine(db, data.sessions, server, tokens, DeviceInfo("Pixel 8", "android", appVersion), clock = { 1_800_000_000_000 })

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }
    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private suspend fun link() { assertEquals(LinkResult.Linked("Account acc-1"), engine().link(server.newCode("acc-1"))) }
    private suspend fun sync() = assertIs<SyncResult.Done>(engine().sync())

    private fun race(course: RaceCourse = RaceCourse.M2000, complete: Boolean = true, gap: Boolean = false) = RaceGame(
        machine = "PM5",
        course = course.id, complete = complete, dataGap = gap, finishMs = if (complete) 460_000 else null, scoredMs = if (complete) 443_100 else null,
        legMs = if (course.isBroken) listOf(230_000, 130_000, 100_000) else emptyList(), checkpointsMs = listOf(1, 2, 3),
        group = RaceGroupResult(1, 2, listOf(RaceGroupRow("Sanne", 1, true, 443_100, 2000.0), RaceGroupRow("Noor", 2, true, 450_000, 2000.0))),
    )

    private suspend fun saveRace(game: RaceGame, startedAt: Long = 1_798_000_000_000, source: RecordingSource = RecordingSource(demo = false, machineKind = "PM5", heartRateSource = RecordingSource.STRAP)): String {
        val id = data.sessions.save(testRecord("Race 2 km", startedAt, source).copy(workoutId = "race-${game.course}", game = game.toRecord()))
        return db.sessions().get(id)!!.uuid
    }

    @Test fun aRaceGoesWithItsGameOnlyWhenTheServerAnnouncedIt() = runTest {
        link()
        val uuid = saveRace(race())
        sync()
        assertNull(server.account().sessions[uuid]!!.game, "an older server, or one that did not name the game, gets none")
        server.account().games = mapOf("race" to 1)
        sync()
        val game = assertNotNull(server.account().sessions[uuid]!!.game)
        assertEquals(GameUpload("race", 1, "2000", 443_100, null, true, false, "PM5"), game)
    }

    @Test fun onlyTheResultGoesNeverNamesOfOthersTheGroupRowsOrCheckpoints() = runTest {
        val upload = gameUpload(testRecord().copy(game = race().toRecord(), source = RecordingSource(false, "PM5", RecordingSource.STRAP)), mapOf("race" to 1))!!
        val text = upload.toString()
        assertTrue("Sanne" !in text && "Noor" !in text && "checkpoints" !in text)
    }

    @Test fun aBrokenTwoKilometreSendsTheTwoHardPartsOnly() {
        val upload = gameUpload(testRecord().copy(game = race(RaceCourse.BROKEN_2000).toRecord()), mapOf("race" to 1))!!
        assertEquals("broken-2000", upload.course)
        assertEquals(listOf(230_000L, 100_000L), upload.legs)
        assertEquals(443_100, upload.timeMs)
    }

    @Test fun aStoppedRaceAndOtherGamesSendNoGame() {
        assertNull(gameUpload(testRecord().copy(game = race(complete = false).toRecord()), mapOf("race" to 1)))
        assertNull(gameUpload(testRecord(), mapOf("race" to 1)))
        assertNull(gameUpload(testRecord().copy(game = nl.ergobuddy.core.session.GameRecord("slingshot", 1, "{}")), mapOf("race" to 1)))
    }

    @Test fun theMachineKeptWithTheRaceIsSentAndAnOlderRaceIsOther() {
        fun machine(m: String?) = gameUpload(testRecord().copy(game = race(gap = true).copy(machine = m).toRecord()), mapOf("race" to 1))!!
        assertEquals("WATERROWER", machine("WATERROWER").machine)
        assertEquals("PM5", machine("PM5").machine)
        assertEquals("OTHER", machine(null).machine)
        assertTrue(machine("PM5").gap == true)
    }

    @Test fun onlyADeviceThatIsRecognisablyAWaterRowerIsOne() {
        val ftms = nl.ergobuddy.core.erg.ErgDeviceKind.FTMS_ROWER
        assertEquals("WATERROWER", RaceMachine.of(ftms, "S4 Comms"))
        assertEquals("WATERROWER", RaceMachine.of(ftms, "WaterRower Club"))
        assertEquals("OTHER", RaceMachine.of(ftms, "RP3 Dynamic"))
        assertEquals("OTHER", RaceMachine.of(ftms, null))
        assertEquals("PM5", RaceMachine.of(nl.ergobuddy.core.erg.ErgDeviceKind.PM5, "PM5 430012345"))
        assertEquals("OTHER", RaceMachine.of(nl.ergobuddy.core.erg.ErgDeviceKind.DEMO_PM5, null))
    }

    @Test fun racesThatWentWithoutTheGameGoAgainWhenItIsAnnouncedOnceAndNotAgainAfterwards() = runTest {
        link()
        val race = saveRace(race())
        val ordinary = data.sessions.save(testRecord("Drempel", 1_797_000_000_000)).let { db.sessions().get(it)!!.uuid }
        sync()
        server.log.clear()
        server.account().games = mapOf("race" to 1)
        val first = sync()
        assertEquals(1, first.sent, "only the race goes again")
        assertNotNull(server.account().sessions[race]!!.game)
        assertNull(server.account().sessions[ordinary]!!.game)
        server.log.clear()
        assertEquals(0, sync().sent, "once is enough")
        // an update of the app sends it again, once
        appVersion = "0.6.1"
        assertEquals(1, sync().sent)
        assertEquals(0, sync().sent)
    }

    @Test fun theSexGoesOnlyWhileTheServerAsksAndTheProfileGoesAgainWhenTheAskChanges() = runTest {
        link()
        data.profile.save(testProfile.copy(sex = Sex.VROUW))
        sync()
        assertNull(server.account().profile!!.sex, "the sex stays on the phone")
        server.account().profileFields = setOf("sex")
        server.account().profileFieldsSince = "2027-01-01T00:00:00Z"
        sync()
        assertEquals("VROUW", server.account().profile!!.sex)
        // somebody who left and joined again between two syncs: the same fields, a new since
        server.account().profile = null
        server.account().profileFieldsSince = "2027-02-01T00:00:00Z"
        sync()
        assertEquals("VROUW", server.account().profile!!.sex, "sent again for a new since")
        // they left: the server stops asking, and the profile goes without the sex
        server.account().profileFields = emptySet()
        server.account().profileFieldsSince = null
        sync()
        assertNull(server.account().profile!!.sex)
        // nothing changed: nothing is sent
        assertEquals(0, sync().sent)
    }

    @Test fun anUnknownSexIsSaidSo() = runTest {
        link()
        data.profile.save(testProfile.copy(sex = Sex.ONBEKEND))
        server.account().profileFields = setOf("sex")
        sync()
        assertEquals("ONBEKEND", server.account().profile!!.sex)
    }

    @Test fun aStoppedRaceASlingshotAndABingoAreSentOnceOverThreeSyncsNotEveryTime() = runTest {
        link()
        server.account().games = mapOf("race" to 1)
        val stopped = saveRace(race(complete = false), startedAt = 1_798_000_001_000)
        val slingshot = data.sessions.save(testRecord("Slingshot", 1_798_000_002_000).copy(workoutId = null, game = nl.ergobuddy.core.session.GameRecord("slingshot", 1, "{\"type\":\"slingshot\",\"v\":1}"))).let { db.sessions().get(it)!!.uuid }
        val bingo = data.sessions.save(testRecord("Bingo", 1_798_000_003_000).copy(workoutId = null, game = nl.ergobuddy.core.session.GameRecord("bingo", 1, "{\"type\":\"bingo\",\"v\":1}"))).let { db.sessions().get(it)!!.uuid }
        assertEquals(3, sync().sent, "each goes once")
        assertEquals(0, sync().sent)
        assertEquals(0, sync().sent)
        assertNull(server.account().sessions[stopped]!!.game)
        assertNull(server.account().sessions[slingshot]!!.game)
        assertNull(server.account().sessions[bingo]!!.game)
    }

    @Test fun aRaceGoesAgainAfterTheFirstAnnouncementAndAfterAnUpdateOnce() = runTest {
        link()
        val race = saveRace(race(), startedAt = 1_798_000_001_000)
        saveRace(race(complete = false), startedAt = 1_798_000_002_000)
        assertEquals(2, sync().sent, "sent before the game was announced")
        server.account().games = mapOf("race" to 1)
        // both go once under the announcement: the finished race with its game, the stopped one (no result) without
        assertEquals(2, sync().sent, "both once under the announcement")
        assertNotNull(server.account().sessions[race]!!.game)
        assertEquals(0, sync().sent)
        appVersion = "0.6.1"
        assertEquals(2, sync().sent, "once after an update")
        assertEquals(0, sync().sent)
        assertEquals(0, sync().sent)
    }
}
