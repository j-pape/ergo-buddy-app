package nl.ergobuddy.storage.sync

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.slingshot.RoundScore
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotGameJson
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.inMemoryErgoDatabase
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

/** The result of a whole game of Slingshot goes to the website the way a race does: only while the server names the game, once per announcement and app version. */
class SlingshotSyncTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val server = FakeSyncServer()
    private val tokens = MemoryTokenStore()
    private var appVersion = "0.7.0"
    private val data by lazy { AppData(db, fs, "/data/sessions".toPath(), tokens) }

    private fun engine() = SyncEngine(db, data.sessions, server, tokens, DeviceInfo("Pixel 8", "android", appVersion), clock = { 1_800_000_000_000 })

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }
    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private suspend fun link() { assertEquals(LinkResult.Linked("Account acc-1"), engine().link(server.newCode("acc-1"))) }
    private suspend fun sync() = assertIs<SyncResult.Done>(engine().sync())

    private fun attempt(rounds: Int = 5, rules: Int = 2, interrupted: Boolean = false, demo: Boolean = false, machine: String? = "PM5") = SlingshotAttempt(
        List(rounds) { RoundScore(it + 1, 3000 + it * 100, 14, interrupted && it == 2) }, List(rounds) { emptyList() }, demo, rules, machine,
    )

    private suspend fun saveSlingshot(a: SlingshotAttempt, startedAt: Long = 1_798_000_000_000): String {
        val id = data.sessions.save(testRecord("Slingshot", startedAt, RecordingSource(demo = a.demo, machineKind = "PM5")).copy(workoutId = "slingshot", game = SlingshotGameJson.toRecord(a), completed = a.complete))
        return db.sessions().get(id)!!.uuid
    }

    private suspend fun saveRace(startedAt: Long = 1_797_000_000_000): String {
        val race = nl.ergobuddy.core.race.RaceGame(
            machine = "PM5", course = "2000", complete = true, dataGap = false, finishMs = 460_000, scoredMs = 443_100, legMs = emptyList(), checkpointsMs = listOf(1),
            group = nl.ergobuddy.core.race.RaceGroupResult(1, 1, listOf(nl.ergobuddy.core.race.RaceGroupRow("Sanne", 1, true, 443_100, 2000.0))),
        )
        val id = data.sessions.save(testRecord("Race 2 km", startedAt, RecordingSource(demo = false, machineKind = "PM5")).copy(workoutId = "race-2000", game = race.toRecord()))
        return db.sessions().get(id)!!.uuid
    }

    @Test fun aWholeGameGoesWithItsRoundsOnlyWhileTheServerNamesSlingshot() = runTest {
        link()
        val uuid = saveSlingshot(attempt())
        server.account().games = mapOf("race" to 1)
        sync()
        assertNull(server.account().sessions[uuid]!!.game, "a server that names only the race gets no Slingshot")
        server.account().games = mapOf("race" to 1, "slingshot" to 1)
        sync()
        val game = assertNotNull(server.account().sessions[uuid]!!.game)
        assertEquals("slingshot", game.type)
        assertEquals(2, game.rules)
        assertEquals(listOf(3000, 3100, 3200, 3300, 3400), game.rounds!!.map { it.points })
        assertEquals(16_000, game.total)
        assertEquals("PM5", game.machine)
        assertEquals(false, game.interrupted)
    }

    @Test fun onlyAWholeGameOfTheCurrentRulesOffTheDemoRowerGoes() {
        val games = mapOf("slingshot" to 1)
        fun up(a: SlingshotAttempt) = gameUpload(testRecord().copy(workoutId = "slingshot", game = SlingshotGameJson.toRecord(a), source = RecordingSource(demo = a.demo)), games)
        assertNotNull(up(attempt()))
        assertNull(up(attempt(rounds = 3)), "stopped")
        assertNull(up(attempt(rounds = 10, rules = 1)), "a game of the first test builds")
        assertNull(up(attempt(demo = true)), "the demo rower")
        assertEquals(true, up(attempt(interrupted = true))!!.interrupted)
        assertEquals("OTHER", up(attempt(machine = null))!!.machine, "a game from before the machine was kept")
    }

    @Test fun aPhoneThatSentItsRacesDoesNotSendThemAgainWhenSlingshotIsNamed() = runTest {
        appVersion = "0.6.0"
        link()
        val race = saveRace()
        server.account().games = mapOf("race" to 1)
        assertEquals(1, sync().sent)
        // the marker of a race is what it always was
        assertEquals("race:1@0.6.0", gameMarker(mapOf("race" to 1), "0.6.0"))
        // the server now names Slingshot too, and the phone has a Slingshot that was played earlier
        val sling = saveSlingshot(attempt())
        sync()
        server.log.clear()
        server.account().games = mapOf("race" to 1, "slingshot" to 1)
        val sent = sync()
        assertEquals(1, sent.sent, "only the Slingshot goes: the race is not sent again")
        assertNotNull(server.account().sessions[sling]!!.game)
        assertNotNull(server.account().sessions[race]!!.game)
        assertEquals(0, sync().sent, "once is enough")
        // an update of the app sends both again, once
        appVersion = "0.7.0"
        assertEquals(2, sync().sent)
        assertEquals(0, sync().sent)
    }

    @Test fun noOtherGameThanRaceAndSlingshotIsEverSent() = runTest {
        assertNull(gameMarker(mapOf("climb" to 1, "tug" to 1, "dive" to 1, "command" to 1, "bingo" to 1), "0.7.0", "climb"))
        assertNull(gameMarker(mapOf("bingo" to 1), "0.7.0", "bingo"))
        link()
        val id = data.sessions.save(testRecord("Bergop", 1_798_100_000_000).copy(workoutId = "climb", game = GameRecord("climb", 1, "{\"type\":\"climb\",\"score\":3940}")))
        val uuid = db.sessions().get(id)!!.uuid
        server.account().games = mapOf("race" to 1, "slingshot" to 1, "climb" to 1, "tug" to 1)
        sync()
        assertNull(server.account().sessions[uuid]!!.game)
        assertEquals(0, sync().sent)
    }
}
