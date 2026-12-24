package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WorkoutModelTest {
    @Test
    fun demoWorkoutExercisesAllTargetTypes() {
        val targets = DemoWorkouts.pyramid.blocks.mapNotNull { it.target }
        assertTrue(targets.any { it is Target.Power })
        assertTrue(targets.any { it is Target.HeartRate })
        assertTrue(targets.any { it is Target.Split })
        assertTrue(DemoWorkouts.pyramid.blocks.any { it.target == null })
        assertEquals(2040, DemoWorkouts.pyramid.totalDurationSec)
    }

    @Test
    fun invalidRangesAreRejected() {
        assertFailsWith<IllegalArgumentException> { Target.Power(300, 200) }
        assertFailsWith<IllegalArgumentException> { Target.Split(120, 110) }
        assertFailsWith<IllegalArgumentException> { Target.HeartRate(-1, 10) }
        assertFailsWith<IllegalArgumentException> { BlockDuration.Time(0) }
        assertFailsWith<IllegalArgumentException> { Workout("empty", emptyList()) }
    }

    @Test
    fun metricsOfTargets() {
        assertEquals(TargetMetric.POWER, Target.Power(1, 2).metric)
        assertEquals(TargetMetric.HEART_RATE, Target.HeartRate(1, 2).metric)
        assertEquals(TargetMetric.SPLIT, Target.Split(1, 2).metric)
    }
}
