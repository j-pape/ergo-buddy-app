package nl.ergobuddy.core.group

import nl.ergobuddy.core.race.RaceCourse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameTest {
    private val me = MemberId("a")

    private fun session(game: Game, self: MemberId = me) = GroupSession(self, me, "Sanne", game.plan).apply { join(1_000) }

    @Test
    fun aDocumentGivesItsGameAndAnythingUnknownGivesNone() {
        assertEquals(Game.Race(RaceCourse.BROKEN_2000), Game.of("race", course = "broken-2000"))
        assertEquals(Game.Slingshot, Game.of("slingshot"))
        assertEquals(Game.Bingo(BingoLevel.HARD), Game.of("bingo", level = "hard"))
        assertNull(Game.of("race", course = "5000"))
        assertNull(Game.of("race"))
        assertNull(Game.of("bingo", level = "extreme"))
        assertNull(Game.of("tug-of-war"))
    }

    @Test
    fun theRoundsAreTheScheduleAndEveryGameHasItsOwnFingerprint() {
        assertEquals(480_000, Game.Slingshot.plan.totalMs)
        assertEquals(720_000, Game.Bingo(BingoLevel.EASY).plan.totalMs)
        val games = RaceCourse.ALL.map { Game.Race(it) } + Game.Slingshot + BingoLevel.entries.map { Game.Bingo(it) }
        assertEquals(games.size, games.map { it.plan.fingerprint }.toSet().size)
        assertTrue(games.all { it.plan.refusal == null })
    }

    @Test
    fun aShotIsTheSummedWattsDividedByTenInWholeMetres() {
        assertEquals(43, Game.Slingshot.metres(439))
        // the total is cut once, not the sum of the cut shots
        assertEquals(87, Game.Slingshot.metres(439 + 439))
    }

    @Test
    fun slingshotSendsNothingUntilTheRoundIsOverAndThenOnce() {
        val session = session(Game.Slingshot)
        val game = RoundsGame(session, Game.Slingshot)
        session.start(2_000)
        val start = session.startAtMs!!
        fun rounds(at: Long) = session.tick(start + at).filterIsInstance<GroupMessage.Round>()
        game.report(0, 500, 3, over = false)
        assertEquals(emptyList(), rounds(5_000))
        game.report(0, 4_000, 3, over = true)
        assertEquals(listOf(listOf(0, 4_000, 0)), rounds(30_100).map { listOf(it.round, it.points, it.streak) })
        game.report(0, 4_500, 0, over = true)
        game.report(0, 4_500, 0, over = false)
        assertEquals(emptyList(), rounds(31_000))
        assertEquals(listOf(4_000), session.reconnected(start + 32_000).filterIsInstance<GroupMessage.Round>().map { it.points })
    }

    @Test
    fun bingoSendsRunningPointsAtMostOnceASecond() {
        val bingo = Game.Bingo(BingoLevel.EASY)
        val session = session(bingo)
        val game = RoundsGame(session, bingo)
        session.start(2_000)
        val start = session.startAtMs!!
        val sent = ArrayList<Int>()
        var points = 0
        for (at in 0L..3_900L step 100) {
            game.report(0, ++points, 1, over = false)
            sent += session.tick(start + at).filterIsInstance<GroupMessage.Round>().map { it.points }
        }
        assertEquals(4, sent.size, "$sent")
    }

    @Test
    fun whoJoinsAfterTheStartSendsNothingAndIsNotInTheRace() {
        val race = Game.Race(RaceCourse.M500)
        val starter = session(race)
        starter.start(2_000)
        val late = GroupSession(MemberId("b"), me, "Eva", race.plan)
        val message = GroupMessage.Start(2_000, starter.startAtMs, race.plan.fingerprint)
        late.receive(me, message, 3_000)
        late.join(starter.startAtMs!! + 1)
        assertTrue(late.isLate(MemberId("b")))
        val game = RaceGame(late, race)
        game.rowing(nl.ergobuddy.core.race.RaceTrack.constantPace(RaceCourse.M500, 100_000)!!)
        assertTrue(late.tick(starter.startAtMs!! + 5_000).none { it is GroupMessage.Progress })
        assertTrue(game.ranking(starter.startAtMs!! + 5_000).rows.none { it.id == "b" })
    }
}
