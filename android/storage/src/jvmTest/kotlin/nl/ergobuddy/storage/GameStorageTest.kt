package nl.ergobuddy.storage

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceGroupResult
import nl.ergobuddy.core.race.RaceGroupRow
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.storage.importing.ImportReport
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a game leaves on a session: stored, exported, imported, and what stays as it was without one. */
class GameStorageTest {
    private val fs = FakeFileSystem()
    private val databases = mutableListOf<ErgoDatabase>()
    private fun database() = inMemoryErgoDatabase().also { databases += it }

    @AfterTest fun close() = databases.forEach { it.close() }

    private fun race(ms: Long = 461_300, complete: Boolean = true, gap: Boolean = false, group: RaceGroupResult? = null) = RaceGame(
        course = "2000", complete = complete, dataGap = gap, finishMs = ms.takeIf { complete }, scoredMs = ms.takeIf { complete }, legMs = if (complete) listOf(ms) else emptyList(),
        checkpointsMs = if (complete) List(20) { (it + 1) * ms / 20 } else emptyList(), stoppedDm = if (complete) null else 8_321, machineMetres = 2003.4,
        opponent = RaceOpponent(RaceOpponent.GHOST, 470_000), group = group,
    )

    private fun raceSession(startedAt: Long, game: GameRecord?, demo: Boolean = false) =
        testRecord("Race 2 km", startedAt, RecordingSource(demo = demo, machineKind = "PM5", heartRateSource = RecordingSource.NONE)).copy(
            workoutId = "race-2000", timeInTargetPct = null, ftpCandidateW = null, game = game,
        )

    @Test fun aRaceStaysOnItsSessionThroughSaveAndLoad() = runTest {
        val data = AppData(database(), fs, "/a".toPath())
        val group = RaceGroupResult(3, 6, listOf(RaceGroupRow("Yara", 1, true, 455_000, 2000.0), RaceGroupRow("Daan", 6, false, null, 1530.5)))
        val record = raceSession(1_798_000_000_000, race(group = group).toRecord())
        val id = data.sessions.save(record)
        val back = data.sessions.get(id)!!.record
        assertEquals(record.game, back.game)
        val read = RaceGame.from(back.game)!!
        assertEquals(race(group = group), read)
        assertEquals(group.rows, read.group!!.rows)
        // the other sessions have none
        val plain = data.sessions.get(data.sessions.save(testRecord()))!!.record
        assertNull(plain.game)
    }

    @Test fun aGameOfAnUnknownTypeOrVersionIsKeptExactlyAndSeenAsAPlainSession() = runTest {
        val unknown = GameRecord.parse("""{"type":"slingshot","v":3,"rounds":[1,2,3],"extra":{"x":null}}""")!!
        val newer = GameRecord.parse("""{"type":"race","v":2,"course":"2000","anything":true}""")!!
        val data = AppData(database(), fs, "/b".toPath())
        val a = data.sessions.save(raceSession(1_798_000_000_001, unknown))
        val b = data.sessions.save(raceSession(1_798_000_000_002, newer))
        assertEquals(unknown.json, data.sessions.get(a)!!.record.game!!.json)
        assertEquals(newer.json, data.sessions.get(b)!!.record.game!!.json)
        assertNull(RaceGame.from(data.sessions.get(a)!!.record.game), "not a race")
        assertNull(RaceGame.from(data.sessions.get(b)!!.record.game), "a version this one does not know")
        assertTrue(data.sessions.raceBests().isEmpty())
        // through an export and an import they are still the same
        val file = data.exportJson(1234, "0.6.0")
        assertTrue("\"format\": 5" in file)
        val other = AppData(database(), fs, "/b2".toPath())
        other.importJson(file)
        assertEquals(setOf(unknown.json, newer.json), other.sessions.all().mapNotNull { it.record.game?.json }.toSet())
    }

    @Test fun anExportWithoutAGameIsAsOldAppsCanReadItAndOneWithAGameIsFormatFive() = runTest {
        val plain = AppData(database(), fs, "/c".toPath())
        plain.profile.save(testProfile)
        plain.sessions.save(testRecord())
        val old = plain.exportJson(1, "0.6.0")
        assertTrue("\"format\": 2" in old && "\"game\"" !in old, old.take(200))
        val withRace = AppData(database(), fs, "/c2".toPath())
        withRace.profile.save(testProfile)
        withRace.sessions.save(raceSession(1_798_000_000_000, race().toRecord()))
        val file = withRace.exportJson(1, "0.6.0")
        assertTrue("\"format\": 5" in file && "\"game\": {\"type\":\"race\"" in file, file.take(300))
    }

    @Test fun aRaceSurvivesExportAndImportAndStaysTheSameRace() = runTest {
        val source = AppData(database(), fs, "/d".toPath())
        source.profile.save(testProfile)
        val game = race(group = RaceGroupResult(1, 2, listOf(RaceGroupRow("Jij", 1, true, 461_300, 2000.0)))).toRecord()
        source.sessions.save(raceSession(1_798_000_000_000, game))
        source.sessions.save(testRecord("Eerder", 1_797_000_000_000))
        val target = AppData(database(), fs, "/e".toPath())
        val report = target.importJson(source.exportJson(1, "0.6.0"))
        assertTrue(report !is ImportReport.Rejected, "$report")
        val races = target.sessions.all().filter { it.record.game != null }
        assertEquals(1, races.size)
        assertEquals(game.json, races.single().record.game!!.json)
        // importing it again changes nothing
        target.importJson(source.exportJson(1, "0.6.0"))
        assertEquals(2, target.sessions.all().size)
    }

    @Test fun aGameInAFileOfAnOlderFormatIsRefused() = runTest {
        val source = AppData(database(), fs, "/f".toPath())
        source.profile.save(testProfile)
        source.sessions.save(raceSession(1_798_000_000_000, race().toRecord()))
        val file = source.exportJson(1, "0.6.0")
        val target = AppData(database(), fs, "/g".toPath())
        val report = target.importJson(file.replace("\"format\": 5", "\"format\": 4"))
        assertTrue(report is ImportReport.Rejected, "$report")
        assertTrue(target.sessions.all().isEmpty())
        // and a damaged game is refused as well
        val damaged = target.importJson(file.replace("\"game\": {\"type\":\"race\"", "\"game\": {\"type\":\"Race!\""))
        assertTrue(damaged is ImportReport.Rejected, "$damaged")
    }

    @Test fun theBestTimeIsPerCourseWithItsDateAndNeverFromAGapAStopOrTheDemo() = runTest {
        val data = AppData(database(), fs, "/h".toPath())
        data.sessions.save(raceSession(1_000, race(470_000).toRecord()))
        data.sessions.save(raceSession(2_000, race(455_000).toRecord()))
        data.sessions.save(raceSession(3_000, race(440_000, gap = true).toRecord()))
        data.sessions.save(raceSession(4_000, race(430_000).toRecord(), demo = true))
        data.sessions.save(raceSession(5_000, race(complete = false).toRecord()))
        data.sessions.save(raceSession(6_000, race(455_000).toRecord()))
        val best = data.sessions.raceBests()["2000"]!!
        assertEquals(455_000L, best.scoredMs)
        assertEquals(2_000L, best.startedAtMs, "the same time later does not take the date")
        assertNotNull(best.key)
        assertNull(data.sessions.raceBests()["500"])
    }

    /** Sessions never come back from the server; a file is the only way in, and what is here is never replaced by what a file holds. */
    @Test fun aFileNeverTakesTheGameOffASessionThatIsAlreadyHere() = runTest {
        val here = AppData(database(), fs, "/i".toPath())
        here.profile.save(testProfile)
        val record = raceSession(1_798_000_000_000, race().toRecord())
        val id = here.sessions.save(record)
        // the same session as an older export had it: no game
        val older = AppData(database(), fs, "/j".toPath())
        older.profile.save(testProfile)
        older.sessions.save(record.copy(game = null))
        val report = here.importJson(older.exportJson(1, "0.5.0"))
        assertTrue(report !is ImportReport.Rejected, "$report")
        assertEquals(record.game, here.sessions.get(id)!!.record.game, "the game stays")
        assertEquals(1, here.sessions.all().size)
        // and the other way round: a file with a game does not put one on a plain session that is here
        val plain = AppData(database(), fs, "/k".toPath())
        plain.profile.save(testProfile)
        val plainId = plain.sessions.save(record.copy(game = null))
        plain.importJson(AppData(database(), fs, "/l".toPath()).also { it.profile.save(testProfile); it.sessions.save(record) }.exportJson(1, "0.6.0"))
        assertNull(plain.sessions.get(plainId)!!.record.game)
    }
}
