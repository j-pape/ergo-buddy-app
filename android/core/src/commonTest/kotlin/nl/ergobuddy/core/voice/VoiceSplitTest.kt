package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The coach names power targets and corrections in the unit the rower reads (watts or split), with the same numbers as the screen. */
class VoiceSplitTest {
    private val required = VoiceTemplates.of(Language.DUTCH).requiredClips()
    private val recorded = ClipLibrary { it in required }

    private fun event(type: MotivationType, variant: Int, block: Int, params: Map<String, Int> = emptyMap()) =
        MotivationEvent(type, "${type.name.lowercase()}_$variant", MotivationPriority.NORMAL, block, params)

    private val powerWorkout = Workout("t", listOf(Block("Interval", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Power(200, 230))))

    private fun stateAtPower(power: Double): nl.ergobuddy.core.workout.WorkoutState {
        val engine = WorkoutEngine(powerWorkout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..60) last = engine.onSample(WorkoutSample(t * 1000L, power, 22.0, 140.0, strokeCount = t))
        return last
    }

    @Test
    fun aPowerBlockIsAnnouncedAsASplitWhenTheRowerReadsSplits() {
        val state = stateAtPower(215.0)
        val ev = event(MotivationType.BLOCK_START, 0, 0)
        val watts = VoiceTemplates.of(Language.DUTCH).compose(ev, state, powerWorkout.blocks)!!.text
        val split = VoiceTemplates.of(Language.DUTCH).compose(ev, state, powerWorkout.blocks, display = PowerDisplay.SPLIT)!!.text
        assertTrue("watt" in watts, watts)
        assertTrue("split" in split && "watt" !in split, split)
        // 2:01 to 1:55, fast end first like the recorded phrase for a split target
        assertTrue("één vijfenvijftig" in split && "twee nul één" in split, split)
        assertEquals(watts, VoiceTemplates.of(Language.DUTCH).compose(ev, state, powerWorkout.blocks, display = PowerDisplay.WATT)!!.text, "watts are what they were")
    }

    @Test
    fun aCorrectionIsInSecondsWhenTheRowerReadsSplits() {
        val low = stateAtPower(180.0)
        val ev = event(MotivationType.WENT_OUT_OF_RANGE_LOW, 0, 0)
        val watts = VoiceTemplates.of(Language.DUTCH).compose(ev, low, powerWorkout.blocks)!!.text
        val split = VoiceTemplates.of(Language.DUTCH).compose(ev, low, powerWorkout.blocks, display = PowerDisplay.SPLIT)!!.text
        assertTrue("watt onder de zone" in watts, watts)
        assertTrue("te langzaam" in split && "watt" !in split, split)
        val high = stateAtPower(260.0)
        val hi = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.WENT_OUT_OF_RANGE_HIGH, 0, 0), high, powerWorkout.blocks, display = PowerDisplay.SPLIT)!!.text
        assertTrue("te snel" in hi, hi)
    }

    @Test
    fun aSplitTargetIsSaidInWattsWhenTheRowerReadsWatts() {
        val blocks = listOf(Block("Interval", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Split(110, 118)))
        val state = WorkoutEngine(Workout("s", blocks)).start(0)
        val ev = event(MotivationType.BLOCK_START, 0, 0)
        val asMade = VoiceTemplates.of(Language.DUTCH).compose(ev, state, blocks)!!.text
        val inWatts = VoiceTemplates.of(Language.DUTCH).compose(ev, state, blocks, display = PowerDisplay.WATT)!!.text
        assertTrue("split" in asMade && "watt" !in asMade)
        assertTrue("watt" in inWatts && "split" !in inWatts, inWatts)
        assertEquals(asMade, VoiceTemplates.of(Language.DUTCH).compose(ev, state, blocks, display = PowerDisplay.SPLIT)!!.text)
    }

    @Test
    fun heartRateAndStrokeRateLinesDoNotChange() {
        val blocks = listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(600), Target.HeartRate(140, 150)))
        val state = WorkoutEngine(Workout("h", blocks)).start(0)
        val ev = event(MotivationType.BLOCK_START, 0, 0)
        assertEquals(VoiceTemplates.of(Language.DUTCH).compose(ev, state, blocks)!!.text, VoiceTemplates.of(Language.DUTCH).compose(ev, state, blocks, display = PowerDisplay.SPLIT)!!.text)
    }

    /** What a rower alone hears for block [i]: its start line and the preview of it, in every variant (in a group the targets are not said at all). */
    private fun soloLines(blocks: List<Block>, i: Int, display: PowerDisplay?): List<nl.ergobuddy.core.voice.Utterance> {
        val state = WorkoutEngine(Workout("", blocks)).start(0)
        val start = (0..3).mapNotNull { VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, it, i), state, blocks, display = display) }
        val preview = if (i > 0) (0..3).mapNotNull { VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.NEXT_BLOCK_PREVIEW, it, i - 1, mapOf("next_block" to i)), state, blocks, display = display) } else emptyList()
        return start + preview
    }

    private fun missingPieces(display: PowerDisplay?): Pair<Int, Set<String>> {
        val missing = LinkedHashSet<String>()
        var lines = 0
        for (ftp in listOf(120, 150, 180, 200, 230, 260, 300, 350)) {
            val ctx = ResolveContext(EffectiveFtp(ftp, false), HeartRateZones(190))
            for (template in WorkoutLibrary.all.filterNot { it.openEnded }) {
                val blocks = template.resolve(ctx).blocks
                for (i in blocks.indices) for (u in soloLines(blocks, i, display)) {
                    lines++
                    if (u.clipsIn(recorded) == null) u.segs.filter { it.id == null || it.id !in required }.forEach { missing += "${it.id ?: "(no clip id)"} \"${it.text}\"" }
                }
            }
        }
        return lines to missing
    }

    /**
     * Every line for every target of the library, read as split and as watts, is made of recorded clips only (otherwise the whole sentence falls back
     * to the device voice). What is missing and was not missing as the library is made (long Tabata names, a number above 400 at a high FTP) is new:
     * that list has to stay empty.
     */
    @Test
    fun theLinesOfTheLibraryInTheOtherUnitAreMadeOfRecordedClips() {
        val (asMadeLines, asMade) = missingPieces(null)
        assertTrue(asMadeLines > 1000, "enough lines were checked ($asMadeLines)")
        for (display in PowerDisplay.entries) {
            val (_, missing) = missingPieces(display)
            assertEquals(emptySet<String>(), missing - asMade, "pieces without a recording that only $display needs")
        }
    }

    @Test
    fun deviationsInSplitAreMadeOfRecordedClips() {
        val missing = LinkedHashSet<String>()
        for (power in listOf(120.0, 160.0, 185.0, 195.0, 238.0, 250.0, 280.0, 340.0)) {
            val state = stateAtPower(power)
            for (type in listOf(MotivationType.WENT_OUT_OF_RANGE_LOW, MotivationType.WENT_OUT_OF_RANGE_HIGH)) for (v in 0..2) {
                val u = VoiceTemplates.of(Language.DUTCH).compose(event(type, v, 0), state, powerWorkout.blocks, display = PowerDisplay.SPLIT) ?: continue
                if (u.clipsIn(recorded) == null) u.segs.filter { it.id == null || it.id !in required }.forEach { missing += "${it.id} \"${it.text}\"" }
            }
        }
        assertEquals(emptySet<String>(), missing)
        assertNotEquals(0, required.size)
    }
}
