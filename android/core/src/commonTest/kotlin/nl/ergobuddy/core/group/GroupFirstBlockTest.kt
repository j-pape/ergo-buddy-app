package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Without a warm-up the group starts cold with a work block. */
class GroupFirstBlockTest {
    private val workout = GroupWorkout(listOf(block(BlockKind.INTERVAL, 240), block(BlockKind.REST, 60), block(BlockKind.INTERVAL, 240)))

    @Test
    fun theCountdownComesBeforeTheFirstBlock() {
        val clock = SharedClock().apply { update(0, ClockEstimate(0, 0.0, 1, 0.0), false) }
        val planner = CountdownPlanner(workout)
        val cues = (0L..10_000L step 100).flatMap { planner.due(it, clock, 8_000, 0) }
        assertEquals(listOf(CountWord.THREE, CountWord.TWO, CountWord.ONE), cues.map { it.word })
        assertEquals(listOf(5_000L, 6_000L, 7_000L), cues.map { it.playAtLocalMs })
    }

    @Test
    fun startingFromStandstillCountsAsOffTargetNotAsMissingData() {
        val tracker = ScoreTracker(workout)
        tracker.observe(-2_000, RowingStatus.STANDSTILL)
        for (t in 0L..240_000L step 1_000) tracker.observe(t, if (t < 6_000) RowingStatus.STANDSTILL else RowingStatus.IN_TARGET)
        val score = assertNotNull(tracker.score(0, 1))
        assertEquals(240_000, score.usableMs)
        assertEquals(234_000, score.inTargetMs)
    }

    @Test
    fun readyWithOneStrokeAndALateJoinerInTheFirstBlockCounts() {
        val room = Room("mark", "sanne", "late", workout = workout)
        for (name in listOf("mark", "sanne")) {
            room.deliver(name, room.session(name).join(room.now))
            room.deliver(name, room.session(name).setChecks(ReadyChecks(true, true, true, strokeSeen = true), room.now))
        }
        assertEquals(true, room.session("mark").members(room.now).all { it.checks.ready })
        room.deliver("mark", room.session("mark").start(room.now))
        val start = room.session("mark").startAtMs!!
        room.run(start + 100_000)
        room.deliver("late", room.session("late").join(room.now))
        // the relay gives a late joiner the start
        room.session("late").receive(id("mark"), GroupMessage.Start(1, start, workout.fingerprint), room.now)
        room.run(start + workout.totalMs + 5_000)
        val data = room.session("mark").rankingData(room.now)!!
        val first = Standings.block(data, 0).first { it.id == id("late") }
        assertEquals(true, first.late)
        assertNotNull(first.rank)
        assertNotNull(Standings.overall(data).first { it.id == id("late") }.rank)
    }

    @Test
    fun theLastBlockShowsItsResultBeforeTheFinalOne() {
        val room = Room("mark", "sanne", workout = workout)
        room.joinAll()
        room.deliver("mark", room.session("mark").start(room.now))
        val start = room.session("mark").startAtMs!!
        val presenter = PelotonPresenter(room.session("mark"))
        val frames = ArrayList<Pair<Long, PelotonFrame>>()
        room.run(start + workout.totalMs + 6_000) { frames += (it - start - workout.totalMs) to presenter.frame(it) }
        assertEquals(2, workout.blocks.lastIndex)
        assertEquals(3, frames.first { it.first >= 1_000 }.second.blockOutcome?.blockNumber)
        assertEquals(PelotonMode.FINAL, frames.last().second.mode)
        assertEquals(2, frames.count { it.second.coachLine != null })
    }
}
