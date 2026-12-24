package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestTargetsTest {
    private fun block(kind: BlockKind, sec: Int, target: Target? = null) = Block("b", kind, BlockDuration.Time(sec), target)

    @Test
    fun longRestsGetThirtyToFiftyPercentOfFtp() {
        val w = RestTargets.apply(Workout("w", listOf(block(BlockKind.INTERVAL, 240, Target.Power(200, 220)), block(BlockKind.REST, 120))), 200)
        assertEquals(Target.Power(60, 100), w.blocks[1].target)
        assertEquals(Target.Power(200, 220), w.blocks[0].target)
    }

    @Test
    fun shortRestsStayWithoutTarget() {
        val w = RestTargets.apply(Workout("w", listOf(block(BlockKind.REST, 10), block(BlockKind.REST, 59))), 200)
        assertTrue(w.blocks.all { it.target == null })
    }

    @Test
    fun restTimeNeverCountsOnTargetAndStandingStillIsNotWrong() {
        val w = RestTargets.apply(Workout("w", listOf(block(BlockKind.INTERVAL, 20, Target.Power(100, 140)), block(BlockKind.REST, 90))), 200)
        val e = WorkoutEngine(w, EngineConfig(waitForFirstStroke = false))
        e.start(0)
        var st = e.tick(0)
        var strokes = 0
        for (t in 1..40) { strokes++; st = e.onSample(WorkoutSample(t * 1000L, if (t <= 20) 120.0 else 80.0, 22.0, strokeCount = strokes)) }
        assertEquals(1, st.blockIndex)
        assertEquals(TargetStatus.IN_RANGE, st.target!!.status, "in the light range")
        // the rower stops: no strokes, the machine still repeats 20 W; far below the light target is never wrong
        for (t in 41..80) st = e.onSample(WorkoutSample(t * 1000L, 20.0, 22.0, strokeCount = strokes))
        assertTrue(st.target!!.status != TargetStatus.TOO_LOW)
        assertEquals(RunStatus.RUNNING, st.status, "the rest clock keeps running")
        // time in target of the rest block: nothing measured
        assertNull(st.blockResults[1].fractionInRange)
        assertEquals(0L, st.blockResults[1].measuredMs)
    }

    @Test
    fun theTestBlockDoesNotAutoPause() {
        val w = Workout("t", listOf(Block("Test", BlockKind.TEST, BlockDuration.Time(1200))))
        val e = WorkoutEngine(w)
        e.start(0)
        var st = e.tick(0)
        var strokes = 0
        for (t in 1..10) { strokes++; st = e.onSample(WorkoutSample(t * 1000L, 200.0, 24.0, strokeCount = strokes)) }
        for (t in 11..60) st = e.onSample(WorkoutSample(t * 1000L, 0.0, 0.0, strokeCount = strokes))
        assertEquals(RunStatus.RUNNING, st.status)
        assertTrue(st.totalElapsedMs > 50_000)
    }

    @Test
    fun otherBlocksStillAutoPause() {
        val w = Workout("t", listOf(Block("Werk", BlockKind.INTERVAL, BlockDuration.Time(1200))))
        val e = WorkoutEngine(w)
        e.start(0)
        var st = e.tick(0)
        var strokes = 0
        for (t in 1..10) { strokes++; st = e.onSample(WorkoutSample(t * 1000L, 200.0, 24.0, strokeCount = strokes)) }
        for (t in 11..30) st = e.onSample(WorkoutSample(t * 1000L, 0.0, 0.0, strokeCount = strokes))
        assertEquals(RunStatus.PAUSED, st.status)
    }
}
