package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.Deviation
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.ramp.RampCue
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeps tools/voice/trial.en.json in step with the English coach: the twenty trial lines that the owner listens to before the whole set is recorded
 * (tools/voice/trial.mjs), each as the clips the app would join for it. A sentence is a list of clip ids; their texts are in phrases.en.json.
 * Regenerate with: `gradle :core:jvmTest --tests '*TrialLinesTest*' -PexportPhrases=true`.
 */
class TrialLinesTest {
    private val v = VoiceTemplates.of(Language.ENGLISH)
    private val pack = VoicePack.of(Language.ENGLISH)

    private fun say(type: MotivationType, variant: Int, blocks: List<Block>, index: Int = 0, workoutId: String? = null, params: Map<String, Int> = emptyMap()): Utterance =
        v.compose(
            MotivationEvent(type, "x_$variant", MotivationPriority.NORMAL, index, params), WorkoutEngine(Workout("", blocks)).start(0), blocks, workoutId = workoutId,
        )!!

    private fun block(name: String, seconds: Int, target: Target? = null, kind: BlockKind = BlockKind.INTERVAL) = Block(name, kind, BlockDuration.Time(seconds), target)

    private fun off(lead: String, metric: TargetMetric, kind: DeviationKind, amount: Int) =
        Utterance(pack.sentences(listOf(pack.fixed(lead)) + pack.deviation(metric, Deviation(kind, amount))))

    /** In the order of the list of trial lines; a line of several sentences is heard with a pause between them. */
    private fun lines(): List<List<Utterance>> {
        val id = WorkoutLibrary.drempel3x8.id
        val rest = block("Rust", 60, kind = BlockKind.REST)
        val work = listOf(block("Drempel", 240), rest)
        val start = MotivationType.BLOCK_START
        val twelfth = List(11) { rest } + Block("Versnelling 1", BlockKind.INTERVAL, BlockDuration.Time(30), Target.StrokeRate(28, 28))
        return listOf(
            listOf(say(start, 2, listOf(rest, rest, block("Drempel", 240, Target.Power(210, 230))), 2, id)),
            listOf(say(start, 1, listOf(block("Duur", 1200, Target.HeartRate(130, 140))), 0, id)),
            listOf(say(start, 0, listOf(rest, block("Tempo", 360, Target.Split(110, 124))), 1, id)),
            listOf(say(start, 0, twelfth, 11, id)),
            listOf(say(MotivationType.HALFWAY, 0, work)),
            listOf(say(MotivationType.NEXT_BLOCK_PREVIEW, 0, work, workoutId = id, params = mapOf("next_block" to 1))),
            listOf(say(MotivationType.NEXT_BLOCK_PREVIEW, 2, listOf(block("Drempel", 240), block("Los", 60)), workoutId = WorkoutLibrary.losroeien15.id, params = mapOf("next_block" to 1))),
            listOf(say(MotivationType.LAST_10_SECONDS, 0, work)),
            (3 downTo 1).map(v::countdown),
            listOf(off("Push a little harder, you're", TargetMetric.POWER, DeviationKind.BELOW, 1)),
            listOf(off("Back it off a little, you're", TargetMetric.HEART_RATE, DeviationKind.ABOVE, 12)),
            listOf(off("Nudge the rate up, you're", TargetMetric.STROKE_RATE, DeviationKind.BELOW, 2)),
            listOf(off("Steady now, you're", TargetMetric.POWER, DeviationKind.ABOVE, 37)),
            listOf(say(MotivationType.BACK_IN_RANGE, 0, work)),
            listOf(v.composeRamp(RampCue.StepStart(7, 150, true))!!),
            listOf(v.composeRamp(RampCue.RampEnded(RampEndReason.LINK_LOST))!!),
            listOf(
                v.command(CommandCue.Order(CommandWord.FASTER, true))!!, v.command(CommandCue.Order(CommandWord.FASTER, false))!!,
                v.command(CommandCue.Order(CommandWord.SOFTER, true))!!, v.command(CommandCue.Fooled)!!,
            ),
            listOf(ClimbPeak.VAALSERBERG, ClimbPeak.MONT_VENTOUX, ClimbPeak.MONT_BLANC, ClimbPeak.TEIDE, ClimbPeak.DENALI).map { v.climb(ClimbCue.Top(it)) },
            listOf(v.command(CommandCue.Held(21))!!),
            listOf(say(MotivationType.WORKOUT_DONE, 1, work)),
        )
    }

    @Test
    fun trialFileMatchesTheCoach() {
        val lines = lines()
        assertEquals(20, lines.size)
        val recorded = v.requiredClips()
        assertTrue(lines.flatten().all { u -> u.clipIds!!.all { it in recorded } })
        val expected = "{\n \"lines\": [\n" +
            lines.joinToString(",\n") { sentences -> "  [" + sentences.joinToString(", ") { u -> u.clipIds!!.joinToString(", ", "[", "]") { "\"$it\"" } } + "]" } +
            "\n ]\n}\n"
        val file = listOf("../../tools/voice", "/tools/voice").map { File(it) }.first { it.isDirectory }.resolve("trial.en.json")
        if (System.getProperty("ergobuddy.exportPhrases") == "true") file.writeText(expected)
        assertEquals(expected, file.readText(), "trial.en.json is out of date: regenerate with -PexportPhrases=true")
    }
}
