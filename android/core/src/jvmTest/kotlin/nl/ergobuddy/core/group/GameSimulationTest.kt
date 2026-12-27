package nl.ergobuddy.core.group

import nl.ergobuddy.core.group.GroupSimulation.Network
import nl.ergobuddy.core.group.GroupSimulation.Plan
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RacePoint
import nl.ergobuddy.core.race.RaceRanking
import nl.ergobuddy.core.race.RaceTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Each game with 20 virtual phones: delay, loss, drift, lost connections, rowers who leave and one who joins too late. */
class GameSimulationTest {
    private val networks = listOf(Network.MOBILE, Network.BAD_MOBILE, Network.MOBILE.copy(loss = 0.05))

    /** The phones that must agree at the end: all but those that were too late, left, were removed or never came back. */
    private val there = (0 until 20) - setOf(1, 2, 3, 6)

    private fun plans(end: Long) = mapOf(
        1 to Plan(joinsAt = 20_000), // too late
        2 to Plan(leavesAt = 70_000),
        4 to Plan(offline = listOf(40_000L..110_000L)), // silent for longer than 20 s, then back
        5 to Plan(offline = listOf(end - 40_000..end + 2_000)),
        6 to Plan(offline = listOf(90_000L..Long.MAX_VALUE)),
        7 to Plan(offline = listOf(-9_000L..15_000L)), // misses the countdown
        3 to Plan(removedAt = 60_000),
    )

    private class Race(val games: HashMap<Int, GroupRace>, val report: GroupSimulation.Report)

    /** A steady rower: [speed] metres a second, a sample a second, the exact end of every leg. */
    private fun rower(course: RaceCourse, game: GroupRace, session: GroupSession, speed: Double): (Long) -> Unit {
        val track = RaceTrack(course)
        var second = 0L
        return { now ->
            val start = session.startAtMs
            if (start != null) {
                while (!track.isFinished && (second + 1) * 1000 <= now - start) {
                    second++
                    val metres = minOf(speed * second, course.totalMetres.toDouble())
                    for (leg in course.legs.indices) {
                        val legEnd = course.legStart(leg + 1)
                        if (legEnd <= metres && track.lastCourseMetres < legEnd) track.add(RacePoint((legEnd / speed * 1000).toLong(), leg, course.legs[leg].metres.toDouble()))
                    }
                    if (!track.isFinished) {
                        val leg = course.legAt(metres)
                        track.add(RacePoint(second * 1000, leg, metres - course.legStart(leg)))
                    }
                }
                game.rowing(track)
            }
        }
    }

    private fun race(course: RaceCourse, network: Network, seed: Int, plans: Map<Int, Plan>): Race {
        val game = Game.Race(course)
        val games = HashMap<Int, GroupRace>()
        val report = GroupSimulation(
            game.plan, network, seed, plans = plans, lossBreaksConnection = true,
            player = { index, session ->
                val mine = GroupRace(session, game).also { games[index] = it }
                // no two alike, and one slower than all the others
                rower(course, mine, session, 3.6 + index * 0.07)
            },
            lengthMs = (course.totalMetres / 3.6 * 1000).toLong() + 60_000,
        ).run()
        return Race(games, report)
    }

    private fun Race.ranking(phone: Int): RaceRanking = games.getValue(phone).ranking(report.endMs)

    @Test
    fun aRaceEndsWithTheSameRankingOnEveryPhone() {
        for ((seed, network) in networks.withIndex()) {
            for (course in listOf(RaceCourse.M500, RaceCourse.BROKEN_2000)) {
                val end = (course.totalMetres / 3.6 * 1000).toLong()
                val race = race(course, network, seed + 20, plans(end))
                val first = race.ranking(0)
                assertTrue(first.final, "$course $network: $first")
                there.forEach { assertEquals(first, race.ranking(it), "phone $it, ${course.id}, $network") }
                val rows = first.rows.associateBy { it.id }
                assertTrue("p1" !in rows && "p3" !in rows, "too late and removed are not in it")
                assertEquals(18, rows.size)
                // the fastest first
                assertEquals("p19", first.rows.first().id)
                assertTrue(rows.getValue("p4").finished && rows.getValue("p5").finished, "who came back finished")
                for (gone in listOf("p2", "p6")) {
                    val row = rows.getValue(gone)
                    assertTrue(!row.finished && row.out && row.courseMetres > 0, "$gone stopped with the last metres: $row")
                    assertEquals(row.courseMetres, (row.courseMetres * 10).toInt() / 10.0, "whole decimetres")
                }
            }
        }
    }

    private class Rounds(val games: HashMap<Int, GroupRounds>, val report: GroupSimulation.Report)

    /** Points that only depend on the phone and the round; a running figure every second, the final when the round is over. */
    private fun rounds(game: Game.InRounds, network: Network, seed: Int, plans: Map<Int, Plan>): Rounds {
        val games = HashMap<Int, GroupRounds>()
        val report = GroupSimulation(
            game.plan, network, seed, plans = plans, lossBreaksConnection = true,
            player = { index, session ->
                val mine = GroupRounds(session, game).also { games[index] = it }
                var over = 0
                val play: (Long) -> Unit = { now ->
                    val start = session.startAtMs
                    if (start != null && now >= start) {
                        val at = now - start
                        while (over < game.rounds && at >= over * game.periodMs + game.roundMs) {
                            mine.report(over, points(index, over), 1, over = true)
                            over++
                        }
                        val round = (at / game.periodMs).toInt()
                        val into = at % game.periodMs
                        if (round < game.rounds && into < game.roundMs) {
                            mine.report(round, (points(index, round) * into / game.roundMs).toInt(), 2, over = false)
                        }
                    }
                }
                play
            },
        ).run()
        return Rounds(games, report)
    }

    private fun points(index: Int, round: Int) = 100 + index * 10 + round

    private fun Rounds.standings(phone: Int): Pair<List<TotalScore>, List<List<RoundScore>>> {
        val game = games.getValue(phone)
        return game.totalStanding(report.endMs) to (0 until game.game.rounds).map { game.roundStanding(it, report.endMs) }
    }

    private fun assertSameGame(game: Game.InRounds) {
        for ((seed, network) in networks.withIndex()) {
            val end = game.plan.totalMs
            val played = rounds(game, network, seed + 30, plans(end))
            val first = played.standings(0)
            there.forEach {
                assertEquals(first, played.standings(it), "phone $it, ${game.type}, $network")
                assertTrue(played.games.getValue(it).isFinal(played.report.endMs), "phone $it")
            }
            val totals = first.first.associateBy { it.id.value }
            assertTrue("p1" !in totals && "p3" !in totals)
            val all = (0 until game.rounds).sumOf { points(19, it) }
            assertEquals(TotalScore(MemberId("p19"), 1, all, 0), totals.getValue("p19"))
            // whoever lost the connection and came back has every round again
            for (back in listOf(4, 5, 7)) assertEquals((0 until game.rounds).sumOf { points(back, it) }, totals.getValue("p$back").points, "p$back")
            val gone = totals.getValue("p6")
            assertTrue(gone.missed > 0, "rounds without a score: $gone")
            assertNull(first.second.last().first { it.id.value == "p6" }.points)
            assertNotNull(first.second.last().first { it.id.value == "p19" }.points)
        }
    }

    @Test
    fun slingshotEndsWithTheSameStandingsOnEveryPhone() = assertSameGame(Game.Slingshot)

    @Test
    fun bingoEndsWithTheSameStandingsOnEveryPhone() = assertSameGame(Game.Bingo(BingoLevel.MEDIUM))
}
