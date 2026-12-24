package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.Workout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class GroupWorkoutTest {
    @Test
    fun distanceAndOpenEndedWorkoutsAreRefused() {
        assertNull(testWorkout.refusal)
        assertEquals(GroupRefusal.DISTANCE_BLOCKS, GroupWorkout(listOf(GroupBlock(BlockKind.INTERVAL, null, true))).refusal)
        assertEquals(GroupRefusal.OPEN_ENDED, GroupWorkout(testWorkout.blocks, openEnded = true).refusal)
        assertEquals(GroupRefusal.EMPTY, GroupWorkout(emptyList()).refusal)
        assertEquals(GroupRefusal.TOO_LONG, GroupWorkout(listOf(block(BlockKind.FREE, 5 * 3600))).refusal)
    }

    @Test
    fun aSoloWorkoutWithADistanceBlockIsRefused() {
        val solo = Workout("500 m", listOf(Block("Sprint", BlockKind.INTERVAL, BlockDuration.Distance(500))))
        assertEquals(GroupRefusal.DISTANCE_BLOCKS, GroupWorkout.of(solo).refusal)
    }

    @Test
    fun positionsFollowTheSchedule() {
        assertNull(testWorkout.blockAt(-1))
        assertEquals(0, testWorkout.blockAt(0))
        assertEquals(1, testWorkout.blockAt(60_000))
        assertEquals(5, testWorkout.blockAt(699_999))
        assertNull(testWorkout.blockAt(700_000))
        assertEquals(700_000, testWorkout.totalMs)
    }

    @Test
    fun comesFromTheSoloWorkoutAndHasAFingerprint() {
        val group = GroupWorkout.of(DemoWorkouts.pyramid)
        assertNull(group.refusal)
        assertEquals((DemoWorkouts.pyramid.totalDurationSec - 600) * 1000L, group.totalMs, "without the 5 minutes warm-up and cool-down")
        assertEquals(group.fingerprint, GroupWorkout.of(DemoWorkouts.pyramid).fingerprint)
        assertNotEquals(group.fingerprint, testWorkout.fingerprint)
    }

    @Test
    fun countdownIsPlannedAheadWithTheAudioDelayTakenOff() {
        val clock = SharedClock().apply { update(0, ClockEstimate(0, 50_000.0, 1, 0.0), false) }
        val planner = CountdownPlanner(testWorkout)
        val cues = ArrayList<Pair<Long, PlannedCue>>()
        for (local in 40_000L..120_000L step 100) planner.due(local, clock, START, audioDelayMs = 120).forEach { cues += local to it }
        // start and the first block change
        assertEquals(listOf(CountWord.THREE, CountWord.TWO, CountWord.ONE, CountWord.THREE, CountWord.TWO, CountWord.ONE), cues.map { it.second.word })
        assertEquals(START - 3_000 - 50_000 - 120, cues.first().second.playAtLocalMs)
        cues.forEach { (seen, cue) -> assertEquals(true, cue.playAtLocalMs - seen >= 1_000, "planned at least 1 s ahead") }
    }
}
