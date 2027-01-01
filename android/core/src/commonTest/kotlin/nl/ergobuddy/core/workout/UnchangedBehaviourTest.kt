package nl.ergobuddy.core.workout

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationConfig
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The workouts that existed before distance blocks and stroke rate targets must behave exactly as they did. Each is rowed with a fixed script (with
 * stops, so auto-pause is exercised) and everything discrete is folded into one number: clocks, block changes, target status, time in target,
 * coach events and spoken sentences. The expected numbers were recorded with the engine as it was before the change, and recorded again when the
 * there is a countdown before every change of block and no cheering in a rest, warming-up or cool-down, so that the coach is quiet when there is nothing to push (23 December 2026): that changed what
 * the coach says, not the engine.
 */
class UnchangedBehaviourTest {
    private fun trace(id: String, testBlockAutoPauses: Boolean = false): Int {
        val resolved = WorkoutLibrary.byId(id)!!.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)))
        // the 20-minute test block no longer auto-pauses (decision G2); to show that this is the ONLY difference, the same workout with that
        // block as a normal interval block must give exactly the numbers that were recorded before
        val workout = if (!testBlockAutoPauses) resolved else resolved.copy(blocks = resolved.blocks.map { if (it.kind == BlockKind.TEST) it.copy(kind = BlockKind.INTERVAL) else it })
        // the limit for stale values changed separately (5 s to 6.5 s); pinned here to what it was when the numbers were recorded
        val engine = WorkoutEngine(workout, EngineConfig(staleMs = 5_000))
        // the coach got a fourth halfway line later; with three variants the same ones are picked as when the numbers were recorded
        val coach = MotivationEngine(MotivationConfig(variants = MotivationConfig().variants + (MotivationType.HALFWAY to 3)))
        val out = StringBuilder()
        var t = 0L
        var strokes = 0
        var state = engine.start(0)
        var step = 0
        while (!state.isFinished && step < 20_000) {
            step++
            t += if (step % 7 == 0) 1700L else 1150L
            val stopped = step % 400 in 0..11 // 12 samples without a stroke: stale values and an auto-pause
            if (!stopped) strokes++
            val power = 120.0 + (step / 90 % 5) * 40.0 + step % 3
            val spm = 18.0 + (step / 60 % 8) * 2.0
            val hr = 110.0 + (step / 120 % 6) * 12.0
            state = engine.onSample(WorkoutSample(t, power, spm, hr, distanceM = step * 5.0, strokeCount = strokes))
            out.append(state.status).append(state.blockIndex).append(',').append(state.blockElapsedMs).append(',').append(state.blockRemainingMs)
                .append(',').append(state.totalElapsedMs).append(',').append(state.totalRemainingMs).append(state.target?.status).append(state.spm?.status)
            for (event in coach.onState(state, t)) {
                val text = VoiceTemplates.of(Language.DUTCH).compose(event, state, workout.blocks)?.text
                // one halfway sentence was reworded later
                out.append(event.key).append(text?.replace("Halverwege, goed bezig!", "Halverwege, mooi bezig!"))
            }
            out.append(';')
        }
        for (r in state.blockResults) out.append(r.measuredMs).append('/').append(r.inRangeMs).append(' ')
        return out.toString().hashCode()
    }

    @Test
    fun theOnlyDifferenceIsNoAutoPauseInTheTestBlock() {
        assertEquals(RECORDED_BEFORE_G2, trace("ftp-test-20", testBlockAutoPauses = true), "with the test block treated as a normal block the old numbers come back")
        assertTrue(trace("ftp-test-20") != RECORDED_BEFORE_G2, "and with the decision the clock behaves differently in that block")
    }

    @Test
    fun existingWorkoutsBehaveAsBefore() {
        val actual = expected.keys.associateWith { trace(it) }
        assertEquals(expected, actual)
    }

    private val RECORDED_BEFORE_G2 = -1168466364

    private val expected: Map<String, Int> = mapOf(
        "duurtraining-3x10" to -1262565809, "rustig-duur-30" to -868044382, "duur-45" to -770923251, "lange-duur-60" to -79263088,
        "tempotraining-4x6" to 2060580235, "drempel-3x8" to -220287051, "drempel-2x15" to -1899714445,
        "pyramide-4x4" to -835433909, "interval-6x3" to -1959910153, "over-unders-4x5" to -2117561456, "interval-10x1" to -1019250320,
        "sprint-8x30" to 1743654646, "sprint-10x20" to 436031244, "tabata-roeien" to -196677683,
        "herstelroeien-20" to -1332939168, "losroeien-15" to 1722710734, "ftp-test-20" to -1838034384, // re-recorded for decision G2 (no auto-pause in the test block); see theOnlyDifferenceIsNoAutoPauseInTheTestBlock
    )
}
