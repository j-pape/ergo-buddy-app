package nl.ergobuddy.core.workout

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DistanceBlockTest {
    private val speed200 = RowingPhysics.speedFromPower(200.0) // about 4.15 m/s

    private fun distance(meters: Int, watts: Int = 200) =
        Block("Interval 1", BlockKind.INTERVAL, BlockDuration.Distance(meters), Target.Power(watts - 10, watts + 10), 24..26)

    private val cooldown = Block("Cooldown", BlockKind.COOLDOWN, BlockDuration.Time(60))

    private fun sample(t: Long, stroke: Int, power: Double? = 200.0, machineMetres: Double? = null) =
        WorkoutSample(t, power, 24.0, 150.0, machineMetres, stroke)

    /** A steady 200 W with a sample every [everyMs], until [untilMs]. */
    private fun WorkoutEngine.row(fromMs: Long, untilMs: Long, everyMs: Long = 1000, firstStroke: Int = 1): WorkoutState {
        var state = tick(fromMs)
        var t = fromMs
        var stroke = firstStroke
        while (t <= untilMs) {
            state = onSample(sample(t, stroke++))
            t += everyMs
        }
        return state
    }

    private fun engine(vararg blocks: Block) = WorkoutEngine(Workout("test", blocks.toList()), EngineConfig(waitForFirstStroke = false))

    @Test
    fun theBlockEndsAtTheDistanceFromTheWatts() {
        val engine = engine(distance(500), cooldown)
        engine.start(0)
        engine.onSample(sample(0, 0))
        val seconds = 500 / speed200 // about 120.6 s
        val before = engine.row(1000, (seconds * 1000).toLong() - 1000, firstStroke = 1)
        assertEquals(0, before.blockIndex)
        assertEquals(500, before.blockTargetM)
        val after = engine.row((seconds * 1000).toLong(), (seconds * 1000).toLong() + 1000, firstStroke = 500)
        assertEquals(1, after.blockIndex)
        val result = after.blockResults[0]
        assertTrue(abs(result.distanceM - 500.0) < 0.01, "${result.distanceM}")
        assertTrue(abs(result.elapsedMs - seconds * 1000) <= 1, "${result.elapsedMs}")
        assertNull(after.blockTargetM)
    }

    @Test
    fun theMachineDistanceIsNeverUsed() {
        val engine = engine(distance(500), cooldown)
        engine.start(0)
        var state = engine.onSample(sample(0, 0, machineMetres = 0.0))
        for (t in 1..10) state = engine.onSample(sample(t * 1000L, t, machineMetres = t * 100.0))
        assertEquals(10 * speed200, state.live.distanceM!!, 0.001)
        assertEquals(500 - (10 * speed200).toInt(), state.blockRemainingM)
    }

    @Test
    fun countsMetresAndEstimatesTheTimeLeft() {
        val engine = engine(distance(1000), cooldown)
        val start = engine.start(0)
        val estimate = (1000 / speed200 * 1000).toLong()
        assertTrue(start.totalEstimated)
        assertTrue(abs(start.blockRemainingMs - estimate) < 1000, "${start.blockRemainingMs}")
        engine.onSample(sample(0, 0))
        val half = engine.row(1000, 120_000)
        assertEquals((120 * speed200).toInt(), 1000 - half.blockRemainingM!!, "metres rowed")
        assertEquals(half.blockRemainingMs + 60_000, half.totalRemainingMs)
        assertEquals(half.totalElapsedMs + half.totalRemainingMs, half.totalDurationMs)
        assertEquals((120 * speed200 / 1000).toFloat(), half.blockFraction, 0.001f)
    }

    @Test
    fun harderRowingShortensTheEstimate() {
        val engine = engine(distance(2000))
        engine.start(0)
        var state = engine.onSample(sample(0, 0, 300.0))
        for (t in 1..60) state = engine.onSample(sample(t * 1000L, t, 300.0))
        assertTrue(state.totalDurationMs < 2000 / speed200 * 1000)
    }

    @Test
    fun aPacketGapHoldsTheLastPowerForAtMostFiveSeconds() {
        val engine = engine(distance(1000))
        engine.start(0)
        engine.onSample(sample(0, 0))
        engine.onSample(sample(1000, 1))
        // 3 seconds without packets: still rowing
        val gap = engine.onSample(sample(4000, 3))
        assertEquals(4 * speed200, gap.live.distanceM!!, 0.001)
        // 20 seconds without packets: the clock pauses after 5 and no more metres are counted
        val long = engine.onSample(sample(24_000, 4))
        assertEquals(9 * speed200, long.live.distanceM!!, 0.01)
    }

    @Test
    fun staleValuesAndAutoPauseAddNoMetres() {
        val engine = engine(distance(1000), cooldown)
        engine.start(0)
        for (t in 0..10) engine.onSample(sample(t * 1000L, t))
        // the machine keeps repeating the power while the stroke counter stands still
        var state = engine.tick(10_000)
        for (t in 11..40) state = engine.onSample(sample(t * 1000L, 10))
        assertEquals(RunStatus.PAUSED, state.status)
        assertEquals(15 * speed200, state.live.distanceM!!, 0.01)
        // and it goes on where it was after the next stroke
        state = engine.onSample(sample(41_000, 11))
        state = engine.onSample(sample(42_000, 12))
        assertEquals(RunStatus.RUNNING, state.status)
        assertEquals(16 * speed200, state.live.distanceM!!, 0.01)
    }

    @Test
    fun aTickFinishesTheLastDistanceBlockAtTheExactMoment() {
        val engine = engine(distance(100))
        engine.start(0)
        for (t in 0..23) engine.onSample(sample(t * 1000L, t))
        val state = engine.tick(30_000)
        assertTrue(state.isFinished)
        assertEquals(0, state.blockRemainingM)
        assertTrue(abs(state.totalElapsedMs - 100 / speed200 * 1000) <= 1)
    }

    @Test
    fun theSessionStoresTheWattDistanceAndTheTimeOfADistanceBlock() {
        val workout = Workout("500 m", listOf(distance(500), cooldown))
        val engine = WorkoutEngine(workout)
        val recorder = SessionRecorder(workout)
        var state = engine.start(0)
        var t = 0
        while (!state.isFinished) {
            val s = sample(t * 1000L, t, machineMetres = t * 50.0)
            state = engine.onSample(s)
            recorder.onSample(s, state)
            t++
        }
        val record = recorder.build(true, 0, state.totalElapsedMs, state.blockResults)
        assertEquals((500 + 60 * speed200 + 0.5).toInt(), record.distanceM)
        assertEquals((500 / speed200 + 0.5).toInt(), record.blocks[0].durationSec)
        assertEquals(60, record.blocks[1].durationSec)
        assertNull(record.ftpCandidateW)
    }

    @Test
    fun aDistanceTestGivesNoFtp() {
        val workout = Workout("5 km", listOf(Block("Op tijd", BlockKind.TEST, BlockDuration.Distance(5000, 100))))
        val engine = WorkoutEngine(workout)
        val recorder = SessionRecorder(workout)
        var state = engine.start(0)
        var t = 0
        while (!state.isFinished) {
            val s = sample(t * 1000L, t, 80.0) // slower than 18 minutes, the length of an FTP test
            state = engine.onSample(s)
            recorder.onSample(s, state)
            t++
        }
        assertNull(recorder.build(true, 0, state.totalElapsedMs, state.blockResults).ftpCandidateW)
    }

    @Test
    fun theCoachCountsInMetres() {
        val workout = Workout("test", listOf(distance(1000), cooldown))
        val engine = WorkoutEngine(workout)
        val coach = MotivationEngine()
        var state = engine.start(0)
        var t = 0
        val heard = ArrayList<Pair<MotivationEvent, Int?>>()
        val spoken = ArrayList<String>()
        while (state.blockIndex == 0) {
            val s = sample(t * 1000L, t)
            state = engine.onSample(s)
            for (e in coach.onState(state, t * 1000L)) {
                if (state.blockIndex != 0) continue
                heard += e to state.blockRemainingM
                spoken += VoiceTemplates.of(Language.DUTCH).compose(e, state, workout.blocks)!!.text
            }
            t++
        }
        assertEquals(
            listOf(MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.LAST_10_SECONDS),
            heard.map { it.first.type },
        )
        assertTrue(heard[1].second!! in 490..500 && heard[2].second!! in 190..200 && heard[3].second!! in 90..100, "$heard")
        assertTrue(spoken[0].contains("duizend meter"), spoken[0])
        assertEquals("Nog tweehonderd meter, straks Cooldown.", spoken[2])
        assertEquals("Nog honderd meter, geef alles!", spoken[3])
    }
}

class StrokeRateTargetTest {
    private val workout = Workout(
        "test",
        listOf(Block("Tempo", BlockKind.INTERVAL, BlockDuration.Time(300), Target.StrokeRate(17, 19))),
    )

    private fun engine() = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false))

    private var t = 0L
    private var stroke = 0

    private fun WorkoutEngine.row(spm: Double, seconds: Int): WorkoutState {
        var state = tick(t)
        repeat(seconds) {
            t += 1000
            state = onSample(WorkoutSample(t, 180.0, spm, strokeCount = ++stroke))
        }
        return state
    }

    @Test
    fun tooFewStrokesIsTooLowAndTooManyIsTooHigh() {
        val engine = engine()
        engine.start(0)
        assertEquals(TargetStatus.TOO_LOW, engine.row(15.0, 10).target!!.status)
        assertEquals(-2.0, engine.row(15.0, 1).target!!.deviation, 0.001)
        assertEquals(TargetStatus.IN_RANGE, engine.row(18.0, 10).target!!.status)
        val high = engine.row(22.0, 10).target!!
        assertEquals(TargetStatus.TOO_HIGH, high.status)
        assertEquals(3.0, high.deviation, 0.001)
    }

    @Test
    fun theMarginIsOneStrokeWithASmallHysteresis() {
        val engine = engine()
        engine.start(0)
        assertEquals(TargetStatus.IN_RANGE, engine.row(19.0, 10).target!!.status)
        assertEquals(TargetStatus.IN_RANGE, engine.row(19.5, 10).target!!.status)
        assertEquals(TargetStatus.TOO_HIGH, engine.row(20.0, 10).target!!.status)
    }

    @Test
    fun powerIsFreeAndTimeInTargetFollowsTheStrokeRate() {
        val engine = engine()
        engine.start(0)
        engine.row(18.0, 30)
        val state = engine.row(25.0, 30)
        val fraction = state.blockResults[0].fractionInRange!!
        assertTrue(fraction in 0.45..0.6, "$fraction")
    }

    @Test
    fun theCoachSpeaksAboutTheStrokeRate() {
        val engine = engine()
        val coach = MotivationEngine()
        var state = engine.start(0)
        val spoken = ArrayList<String>()
        for (second in 1..40) {
            state = engine.onSample(WorkoutSample(second * 1000L, 180.0, 15.0, strokeCount = second))
            for (e in coach.onState(state, second * 1000L)) spoken += assertNotNull(VoiceTemplates.of(Language.DUTCH).compose(e, state, workout.blocks)).text
        }
        assertEquals("Blok één, Tempo. vijf minuten op tempo achttien.", spoken.first().replace("Daar gaan we: Tempo.", "Blok één, Tempo.").removeSuffix(" Je kunt het!"))
        assertTrue(spoken.any { it.endsWith("twee slagen onder je tempo.") }, "$spoken")
    }
}
