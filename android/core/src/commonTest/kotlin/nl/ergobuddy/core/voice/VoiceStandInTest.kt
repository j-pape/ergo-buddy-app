package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateStandIn
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.TargetSpec
import kotlin.test.Test
import kotlin.test.assertTrue

/** A heart rate block held against the power that stands in for it is announced and corrected as a power block, using the recorded lines. */
class VoiceStandInTest {
    private val rest = Block("Rust", BlockKind.REST, BlockDuration.Time(60), Target.Power(60, 90))
    private val hr = Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(300), Target.HeartRate(130, 148), heartRateStandIn = HeartRateStandIn.power(TargetSpec.HeartRateZone(3), 200))
    private val workout = Workout("t", listOf(rest, hr))
    private val clips = ClipLibrary { it in VoiceTemplates.of(Language.DUTCH).requiredClips() }

    private fun event(type: MotivationType, block: Int, params: Map<String, Int> = emptyMap()) =
        MotivationEvent(type, "${type.name.lowercase()}_0", MotivationPriority.NORMAL, block, params)

    private fun state(seconds: Int, heartRate: Double?) = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000)).let { e ->
        e.start(0)
        var last = e.tick(0)
        for (t in 1..seconds) last = e.onSample(WorkoutSample(t * 1000L, 160.0, 22.0, heartRate, strokeCount = t))
        last
    }

    @Test fun theAnnouncementBeforeTheBlockOnlyNamesItAndTheStartSaysThePowerWhenThereIsNoHeartRate() {
        // the line ahead of a block says its name, not its target: nothing there depends on whether there is a heart rate
        val preview = event(MotivationType.NEXT_BLOCK_PREVIEW, 0, mapOf("next_block" to 1))
        for (hr in listOf(null, 140.0)) {
            val line = VoiceTemplates.of(Language.DUTCH).compose(preview, state(45, hr), workout.blocks)!!
            assertTrue("hartslag" !in line.text && "watt" !in line.text, line.text)
            assertTrue(line.clipsIn(clips) != null, "recorded lines only: ${line.segs}")
        }
        // the start of the block, at the moment it starts, uses what the state is then: power without heart rate
        for (display in listOf(PowerDisplay.WATT, PowerDisplay.SPLIT)) {
            val start = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 1), state(61, null), workout.blocks, display = display)!!
            assertTrue("hartslag" !in start.text, start.text)
            assertTrue(if (display == PowerDisplay.WATT) "watt" in start.text else "split" in start.text, start.text)
            assertTrue(start.clipsIn(clips) != null, "the recorded lines are enough for FTP 200: ${start.segs}")
        }
    }

    @Test fun theStartAndTheCorrectionsOfTheBlockAreAboutPower() {
        // in the block, no heart rate: the stand-in is 150 to 175 W
        val s = state(60 + 40, null)
        val start = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 1), s, workout.blocks, display = PowerDisplay.WATT)!!.text
        assertTrue("hartslag" !in start && "watt" in start, start)
        val low = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.WENT_OUT_OF_RANGE_LOW, 1), s, workout.blocks, display = PowerDisplay.WATT)
        if (low != null) assertTrue("slag" !in low.text && "watt onder de zone" in low.text, low.text)
        // with heart rate it is what it was
        val withHr = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 1), state(60 + 40, 140.0), workout.blocks)!!.text
        assertTrue("hartslag" in withHr, withHr)
    }
}
