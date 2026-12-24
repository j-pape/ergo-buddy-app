package nl.ergobuddy.core.motivation

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MotivationEngineTest {
    private fun block(sec: Int, kind: BlockKind = BlockKind.INTERVAL, target: Target? = Target.Power(200, 220)) =
        Block("b", kind, BlockDuration.Time(sec), target)

    /** Runs a workout second by second with a power function of the elapsed second and collects all events with their time. */
    private fun run(
        workout: Workout,
        seconds: Int,
        config: MotivationConfig = MotivationConfig(),
        power: (Int) -> Double = { 210.0 },
    ): List<Pair<Int, MotivationEvent>> {
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val motivation = MotivationEngine(config)
        val events = ArrayList<Pair<Int, MotivationEvent>>()
        engine.start(0)
        for (s in 1..seconds) {
            val now = s * 1000L
            val state = engine.onSample(WorkoutSample(now, powerW = power(s), strokeCount = s))
            motivation.onState(state, now).forEach { events.add(s to it) }
        }
        return events
    }

    @Test
    fun blockStartHalfwayLast10AndCountdown() {
        val events = run(Workout("w", listOf(block(60, target = null), block(60, target = null))), 61)
        val types = events.map { it.second.type }
        assertEquals(MotivationType.BLOCK_START, types.first())
        // first block: start at the first second, halfway at 30 s, preview of the next block at 30 s remaining, last 10 s at 50 s, countdown 3-2-1
        val firstBlock = events.filter { it.first <= 60 }
        assertEquals(1, firstBlock.count { it.second.type == MotivationType.HALFWAY })
        assertEquals(50, firstBlock.single { it.second.type == MotivationType.LAST_10_SECONDS }.first)
        assertEquals(listOf(3, 2, 1), firstBlock.filter { it.second.type == MotivationType.COUNTDOWN }.map { it.second.params["seconds"] })
        assertEquals(listOf(57, 58, 59), firstBlock.filter { it.second.type == MotivationType.COUNTDOWN }.map { it.first })
        // the next block starts at 60 s
        val starts = events.filter { it.second.type == MotivationType.BLOCK_START }
        assertEquals(2, starts.size)
        assertEquals(60, starts[1].first) // elapsed 60 s is exactly the boundary: block 1 begins
    }

    @Test
    fun noDuplicatesOfOncePerBlockTriggers() {
        val events = run(Workout("w", listOf(block(40, target = null))), 41)
        for (type in listOf(MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.LAST_10_SECONDS)) {
            assertEquals(1, events.count { it.second.type == type }, "type $type")
        }
    }

    @Test
    fun previewOfNextBlockOnlyForLongBlocks() {
        val long = run(Workout("w", listOf(block(120, target = null), block(60, target = null))), 119)
        assertEquals(1, long.count { it.second.type == MotivationType.NEXT_BLOCK_PREVIEW })
        assertEquals(mapOf("next_block" to 1), long.first { it.second.type == MotivationType.NEXT_BLOCK_PREVIEW }.second.params)
        val short = run(Workout("w", listOf(block(40, target = null), block(60, target = null))), 39)
        assertEquals(0, short.count { it.second.type == MotivationType.NEXT_BLOCK_PREVIEW })
        val last = run(Workout("w", listOf(block(120, target = null))), 119)
        assertEquals(0, last.count { it.second.type == MotivationType.NEXT_BLOCK_PREVIEW })
    }

    @Test
    fun workoutDoneAtTheEnd() {
        val events = run(Workout("w", listOf(block(30, target = null))), 40)
        val done = events.filter { it.second.type == MotivationType.WORKOUT_DONE }
        assertEquals(1, done.size)
        assertEquals(MotivationPriority.CRITICAL, done.single().second.priority)
    }

    @Test
    fun outOfRangeLowAfterSustainedAndBackInRange() {
        val workout = Workout("w", listOf(block(300)))
        // in range until 30 s, then too low until 80 s, then in range again
        val events = run(workout, 120) { s -> if (s in 31..80) 150.0 else 210.0 }
        val low = events.filter { it.second.type == MotivationType.WENT_OUT_OF_RANGE_LOW }
        assertTrue(low.isNotEmpty())
        // not immediately: the smoothed value needs a few seconds and then the status must be sustained for 5 s
        assertTrue(low.first().first >= 31 + 5, "first low at ${low.first().first}")
        val back = events.filter { it.second.type == MotivationType.BACK_IN_RANGE }
        assertEquals(1, back.size)
        assertTrue(back.single().first > 80)
    }

    @Test
    fun outOfRangeHighIsReportedAsHigh() {
        val events = run(Workout("w", listOf(block(300))), 80) { s -> if (s > 30) 260.0 else 210.0 }
        assertTrue(events.any { it.second.type == MotivationType.WENT_OUT_OF_RANGE_HIGH })
        assertTrue(events.none { it.second.type == MotivationType.WENT_OUT_OF_RANGE_LOW })
    }

    @Test
    fun noRangeFeedbackInTheGracePeriodOfABlock() {
        // way too low right from the start: nothing before the 10 s grace + 5 s sustain
        val events = run(Workout("w", listOf(block(300))), 14) { 100.0 }
        assertTrue(events.none { it.second.type == MotivationType.WENT_OUT_OF_RANGE_LOW })
    }

    @Test
    fun noBackInRangeWithoutAnEarlierReport() {
        // a short dip (2 s, smoothed over 4 s: below the range for 5 samples, sustain needs 5 s) never becomes a report, so no "back in range" either
        val events = run(Workout("w", listOf(block(300))), 100) { s -> if (s in 40..41) 150.0 else 210.0 }
        assertTrue(events.none { it.second.type == MotivationType.WENT_OUT_OF_RANGE_LOW })
        assertTrue(events.none { it.second.type == MotivationType.BACK_IN_RANGE })
    }

    @Test
    fun remindersAreSpacedAndCappedPerBlock() {
        val events = run(Workout("w", listOf(block(1200))), 600) { s -> if (s > 20) 150.0 else 210.0 }
        val low = events.filter { it.second.type == MotivationType.WENT_OUT_OF_RANGE_LOW }
        assertEquals(MotivationConfig().maxLowPerBlock, low.size)
        for ((a, b) in low.zipWithNext()) assertTrue(b.first - a.first >= 30, "gap ${b.first - a.first}")
    }

    @Test
    fun lowPriorityMessagesRespectTheMinimumInterval() {
        // an excursion right after the halfway message: the LOW message waits until 20 s have passed
        val config = MotivationConfig(minIntervalMs = 60_000, blockGraceMs = 1_000, outOfRangeSustainMs = 1_000)
        val events = run(Workout("w", listOf(block(300))), 100, config) { s -> if (s > 148) 150.0 else if (s in 40..100) 150.0 else 210.0 }
        val spoken = events.map { it.first }
        for ((a, b) in events.zipWithNext()) {
            if (b.second.priority == MotivationPriority.LOW) assertTrue(b.first - a.first >= 60, "gap between ${a.second.type} and ${b.second.type}: ${b.first - a.first}")
        }
        assertTrue(spoken.isNotEmpty())
    }

    @Test
    fun criticalEventsAreNeverHeldBack() {
        val config = MotivationConfig(minIntervalMs = 600_000)
        val events = run(Workout("w", listOf(block(30, target = null), block(30, target = null))), 31, config)
        assertEquals(2, events.count { it.second.type == MotivationType.BLOCK_START })
    }

    @Test
    fun variantNeverRepeatsBackToBack() {
        val engine = MotivationEngine(MotivationConfig(variants = mapOf(MotivationType.BLOCK_START to 3)))
        val work = Workout("w", List(40) { block(30, target = null) })
        val sim = WorkoutEngine(work, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        sim.start(0)
        val keys = ArrayList<String>()
        for (s in 1..40 * 30) {
            val st = sim.onSample(WorkoutSample(s * 1000L, powerW = 200.0, strokeCount = s))
            engine.onState(st, s * 1000L).filter { it.type == MotivationType.BLOCK_START }.forEach { keys.add(it.key) }
        }
        assertTrue(keys.size >= 30)
        for ((a, b) in keys.zipWithNext()) assertTrue(a != b, "repeated $a")
        assertTrue(keys.all { it.startsWith("block_start_") })
    }

    @Test
    fun nothingWhileWaitingOrPaused() {
        val workout = Workout("w", listOf(block(300)))
        val engine = WorkoutEngine(workout)
        val motivation = MotivationEngine()
        // waiting: no strokes yet
        val waiting = engine.onSample(WorkoutSample(0, powerW = 0.0, strokeCount = 0))
        assertTrue(motivation.onState(waiting, 0).isEmpty())
        val running = engine.onSample(WorkoutSample(1000, powerW = 200.0, strokeCount = 1))
        assertEquals(MotivationType.BLOCK_START, motivation.onState(running, 1000).single().type)
        // pause
        val paused = engine.tick(20_000)
        assertTrue(motivation.onState(paused, 20_000).isEmpty())
    }
}

class RestIsQuietTest {
    private fun run(workout: Workout, seconds: Int, power: (Int) -> Double): List<Pair<Int, MotivationEvent>> {
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val motivation = MotivationEngine()
        val events = ArrayList<Pair<Int, MotivationEvent>>()
        engine.start(0)
        for (s in 1..seconds) {
            val state = engine.onSample(WorkoutSample(s * 1000L, powerW = power(s), strokeCount = s))
            motivation.onState(state, s * 1000L).forEach { events.add(s to it) }
        }
        return events
    }

    @Test
    fun restOnlyHasStartPreviewAndCountdown() {
        val w = Workout("w", listOf(
            Block("Werk", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(200, 220)),
            Block("Rust", BlockKind.REST, BlockDuration.Time(90), Target.Power(100, 120)),
            Block("Werk", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(200, 220)),
        ))
        // way out of range for the whole rest (high power), which would trigger range feedback in a work block
        val events = run(w, 151) { s -> if (s in 61..150) 300.0 else 210.0 }
        val inRest = events.filter { it.first in 61..150 }.map { it.second.type }
        assertEquals(setOf(MotivationType.BLOCK_START, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.COUNTDOWN), inRest.toSet())
        assertEquals(1, inRest.count { it == MotivationType.BLOCK_START })
        assertEquals(1, inRest.count { it == MotivationType.NEXT_BLOCK_PREVIEW })
        assertEquals(3, inRest.count { it == MotivationType.COUNTDOWN })
    }

    @Test
    fun workBlocksAreUnchanged() {
        val w = Workout("w", listOf(Block("Werk", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(200, 220))))
        val types = run(w, 61) { 210.0 }.map { it.second.type }
        assertTrue(MotivationType.HALFWAY in types)
        assertTrue(MotivationType.LAST_10_SECONDS in types)
    }
}
