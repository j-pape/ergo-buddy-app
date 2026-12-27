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
    fun theSlingshotOfTheFiveRoundsHasTheFingerprintOfTheContractAndNotThatOfTheTenRoundsOfTheFirstBuilds() {
        // contracts/group/fixtures/slingshot.json: 5 rounds of 30 s with 20 s rest, identity slingshot:2
        assertEquals(5, Game.Slingshot.rounds)
        assertEquals(30_000L, Game.Slingshot.roundMs)
        assertEquals(20_000L, Game.Slingshot.restMs)
        assertEquals(230_000, Game.Slingshot.plan.totalMs)
        assertEquals("slingshot:2", Game.Slingshot.plan.game)
        assertEquals(1842846666L, Game.Slingshot.plan.fingerprint)
        // the first builds: 10 rounds, identity slingshot. A phone with that plan must not take a start of the new one (and the other way round)
        val oldBlocks = (0 until 10).flatMap {
            listOf(GroupBlock(nl.ergobuddy.core.workout.BlockKind.INTERVAL, 30_000, hasTarget = false), GroupBlock(nl.ergobuddy.core.workout.BlockKind.REST, 20_000, hasTarget = false))
        }.dropLast(1)
        val old = GroupWorkout(oldBlocks, game = "slingshot")
        assertTrue(old.fingerprint != Game.Slingshot.plan.fingerprint)
        // and the same number of rounds with the old identity would still differ, so the identity alone separates the two
        val sameBlocksOldName = GroupWorkout((0 until 5).flatMap {
            listOf(GroupBlock(nl.ergobuddy.core.workout.BlockKind.INTERVAL, 30_000, hasTarget = false), GroupBlock(nl.ergobuddy.core.workout.BlockKind.REST, 20_000, hasTarget = false))
        }.dropLast(1), game = "slingshot")
        assertTrue(sameBlocksOldName.fingerprint != Game.Slingshot.plan.fingerprint)
    }

    @Test
    fun theRoundsAreTheScheduleAndEveryGameHasItsOwnFingerprint() {
        assertEquals(230_000, Game.Slingshot.plan.totalMs)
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
        val game = GroupRounds(session, Game.Slingshot)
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
        val game = GroupRounds(session, bingo)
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
    fun equalPointsShareThePlaceAndStandInTheOrderOfJoining() {
        val session = session(Game.Slingshot)
        val game = GroupRounds(session, Game.Slingshot)
        for ((id, joined) in listOf("c" to 3L, "b" to 2L, "d" to 4L)) {
            session.receive(MemberId(id), GroupMessage.Presence(1, id, joined, ReadyChecks(), null, 0), 1_000)
        }
        session.start(2_000)
        val start = session.startAtMs!!
        for ((id, points) in listOf("c" to 500, "b" to 500, "d" to 900)) {
            session.receive(MemberId(id), GroupMessage.Round(start + 30_000, 0, points, 0, final = true), start + 31_000)
        }
        game.report(0, 100, 0, over = true)
        session.tick(start + 31_000)
        assertEquals(listOf("d" to 1, "b" to 2, "c" to 2, "a" to 4), game.roundStanding(0, start + 31_000).map { it.id.value to it.place })
        assertEquals(listOf(1, 2, 2, 4), game.totalStanding(start + 31_000).map { it.place })
    }

    @Test
    fun aRowerWhoStopsEarlySendsTheLastPlaceWithTheLeaving() {
        val race = Game.Race(RaceCourse.M500)
        val session = session(race)
        val game = GroupRace(session, race)
        session.start(2_000)
        val start = session.startAtMs!!
        val track = nl.ergobuddy.core.race.RaceTrack(RaceCourse.M500)
        game.rowing(track)
        track.add(nl.ergobuddy.core.race.RacePoint(20_000, 0, 80.0))
        session.tick(start + 20_000)
        track.add(nl.ergobuddy.core.race.RacePoint(20_900, 0, 84.26))
        val last = session.leave(start + 20_900).filterIsInstance<GroupMessage.Progress>().single()
        assertEquals(843 to 20_900L, last.distanceDm to last.elapsedMs)
        assertEquals(84.3, game.ranking(start + 21_000).rows.single().courseMetres)
    }

    @Test
    fun theOwnFinishIsOneAndTheSameEverywhere() {
        val race = Game.Race(RaceCourse.M500)
        val session = session(race)
        val game = GroupRace(session, race)
        session.start(2_000)
        val start = session.startAtMs!!
        val engine = nl.ergobuddy.core.race.RaceEngine(RaceCourse.M500)
        engine.start(10_000)
        game.rowing(engine.track)
        var t = 10_000L
        var strokes = 0
        while (engine.tick(t).status == nl.ergobuddy.core.race.RaceStatus.RUNNING) {
            t += 700
            strokes++
            engine.onSample(nl.ergobuddy.core.workout.WorkoutSample(t, 263.0, 30.0, null, null, strokes))
            session.tick(start + (t - 10_000))
        }
        session.tick(start + (t - 10_000) + 2_000)
        // the screen reads the engine, the lane and the standing what was sent, and what is saved is the engine's run
        val shown = engine.tick(t).finishMs
        val row = game.ranking(start + (t - 10_000) + 2_000).rows.single()
        assertEquals(shown, row.finishMs)
        assertEquals(engine.run().scoredMs, row.scoredMs)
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
        val game = GroupRace(late, race)
        game.rowing(nl.ergobuddy.core.race.RaceTrack.constantPace(RaceCourse.M500, 100_000)!!)
        assertTrue(late.tick(starter.startAtMs!! + 5_000).none { it is GroupMessage.Progress })
        assertTrue(game.ranking(starter.startAtMs!! + 5_000).rows.none { it.id == "b" })
    }

    @Test
    fun theLengthOfAGameInMinutesFollowsItsOwnSchedule() {
        // Slingshot: 5 x 30 s with 4 x 20 s rest = 230 s; Bingo: 5 x 2 min with 4 x 30 s rest = 12 min
        assertEquals(230_000, Game.Slingshot.plan.totalMs)
        assertEquals(4, Game.Slingshot.minutes)
        for (level in BingoLevel.entries) {
            assertEquals(720_000, Game.Bingo(level).plan.totalMs)
            assertEquals(12, Game.Bingo(level).minutes)
        }
        // and it is the schedule that says it: rounded to whole minutes, at least one
        for (g in RaceCourse.ALL.map { Game.Race(it) } + Game.Slingshot + BingoLevel.entries.map { Game.Bingo(it) }) {
            assertEquals(maxOf(1, ((g.plan.totalMs + 30_000) / 60_000).toInt()), g.minutes)
        }
    }
}
