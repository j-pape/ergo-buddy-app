package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.group.groupVersion
import nl.ergobuddy.core.motivation.MotivationConfig
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** In a group the phones may lie in one room: every line about the workout has to be the same on each of them, word for word. */
class GroupVoiceTest {
    private val strong = ResolveContext(EffectiveFtp(320, false), HeartRateZones(maxHr = 172, restHr = 48))
    private val beginner = ResolveContext(EffectiveFtp(110, true), HeartRateZones())

    private val shared = setOf(
        MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.LAST_10_SECONDS,
        MotivationType.COUNTDOWN, MotivationType.WORKOUT_DONE,
    )

    /** Rows a whole group workout and returns the shared lines said, with their moment; [watts] and [seed] make one rower unlike the other. */
    private fun heard(workout: Workout, watts: (Long) -> Double, seed: Int): Pair<List<Pair<Long, Utterance>>, Int> {
        val engine = WorkoutEngine(workout, EngineConfig(paced = true))
        val motivation = MotivationEngine(MotivationConfig(together = true), Random(seed))
        val lines = ArrayList<Pair<Long, Utterance>>()
        var own = 0
        var now = 0L
        engine.start(0)
        do {
            now += 500
            val state = engine.onSample(WorkoutSample(now, powerW = watts(now), heartRate = 150.0, spm = 18.0 + seed, strokeCount = (now / 2_000).toInt()))
            for (event in motivation.onState(state, now)) {
                if (event.type !in shared) own++
                else VoiceTemplates.of(Language.DUTCH).compose(event, state, workout.blocks, together = true)?.let { lines += now to it }
            }
        } while (state.status != RunStatus.FINISHED)
        return lines to own
    }

    @Test
    fun twoVeryDifferentRowersHearTheSameLines() {
        var workouts = 0
        var lines = 0
        var remarks = 0
        for (template in WorkoutLibrary.all.filterNot { it.openEnded }) {
            val one = template.resolve(strong).groupVersion() ?: continue
            val other = template.resolve(beginner).groupVersion()!!
            if (one.blocks.any { it.distanceM != null }) continue
            // one far from every target and back again, the other not rowing hard at all: each gets remarks of their own at other moments
            val first = heard(one, { if (it / 45_000 % 2 == 0L) 90.0 else 260.0 }, seed = 1)
            val second = heard(other, { if (it / 70_000 % 2 == 0L) 120.0 else 60.0 }, seed = 7)
            assertEquals(first.first.map { it.first to it.second.text }, second.first.map { it.first to it.second.text }, template.id)
            assertEquals(first.first.map { it.second.clipIds }, second.first.map { it.second.clipIds }, template.id)
            for (index in one.blocks.indices) {
                assertEquals(VoiceTemplates.of(Language.DUTCH).blockLines(one.blocks, index), VoiceTemplates.of(Language.DUTCH).blockLines(other.blocks, index), "${template.id} $index")
            }
            workouts++
            lines += first.first.size
            remarks += first.second + second.second
        }
        assertTrue(workouts > 40 && lines > 500 && remarks > 100, "$workouts workouts, $lines lines, $remarks remarks")
    }

    /** Only the stroke rate is the same for everybody, so only that target is said. */
    @Test
    fun aGroupHearsNoOtherTargetThanTheStrokeRate() {
        val units = listOf("watt", "slagen per minuut", "split")
        var tempo = 0
        for (template in WorkoutLibrary.all.filterNot { it.openEnded }) {
            val workout = template.resolve(strong)
            for (index in workout.blocks.indices) {
                val texts = VoiceTemplates.of(Language.DUTCH).blockLines(workout.blocks, index).map { it.text }
                assertTrue(texts.none { text -> units.any { it in text } }, "${template.id}: $texts")
                if (workout.blocks[index].target is Target.StrokeRate && texts.any { "op tempo" in it }) tempo++
            }
        }
        assertTrue(tempo > 0, "the stroke rate target is still said")
    }
}
