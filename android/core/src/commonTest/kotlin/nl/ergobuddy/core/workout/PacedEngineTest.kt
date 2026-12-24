package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals

/** A group workout's clock is set from outside: it never waits and never pauses, so that every phone is in the same block. */
class PacedEngineTest {
    private val workout = Workout(
        "x",
        listOf(
            Block("a", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(100, 120)),
            Block("b", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(100, 120)),
        ),
    )

    @Test
    fun theClockRunsWithoutAnyStrokeAndBlocksChangeOnTime() {
        val engine = WorkoutEngine(workout, EngineConfig(paced = true))
        assertEquals(RunStatus.RUNNING, engine.start(0).status)
        assertEquals(0, engine.tick(59_999).blockIndex)
        val second = engine.tick(61_000)
        assertEquals(1, second.blockIndex)
        assertEquals(RunStatus.RUNNING, second.status)
        assertEquals(RunStatus.FINISHED, engine.tick(120_000).status)
    }

    @Test
    fun aLateStarterIsStraightAwayWhereTheGroupIs() {
        val engine = WorkoutEngine(workout, EngineConfig(paced = true))
        engine.start(0)
        val state = engine.tick(90_000)
        assertEquals(1, state.blockIndex)
        assertEquals(90_000, state.totalElapsedMs)
    }
}
