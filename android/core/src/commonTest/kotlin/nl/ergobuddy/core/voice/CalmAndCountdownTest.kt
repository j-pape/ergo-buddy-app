package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationConfig
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Whole workouts on a clock: the exact moments of the countdown, and what is said in a rest. */
class CalmAndCountdownTest {
    private class Said(val atMs: Long, val event: MotivationEvent, val state: WorkoutState, val text: String?)

    /** The workout on the clock alone, as a group rows it, looked at four times a second like the screen does. */
    private fun play(workout: Workout, seed: Int = 1): List<Said> {
        val engine = WorkoutEngine(workout, EngineConfig(paced = true))
        val motivation = MotivationEngine(MotivationConfig(), Random(seed))
        val out = ArrayList<Said>()
        engine.start(0)
        var now = 0L
        while (true) {
            now += 250
            // steady rowing, so that a distance block comes to its end too
            val state = engine.onSample(WorkoutSample(now, powerW = 200.0, strokeCount = (now / 1000).toInt()))
            for (event in motivation.onState(state, now)) out += Said(now, event, state, VoiceTemplates.of(Language.DUTCH).compose(event, state, workout.blocks)?.text)
            if (state.status == RunStatus.FINISHED) return out
        }
    }

    /** Every countdown word with its second from the start of the workout. */
    private fun countdown(workout: Workout): List<Pair<Long, Int>> =
        play(workout).filter { it.event.type == MotivationType.COUNTDOWN }.map { it.atMs / 1000 to it.event.params.getValue("seconds") }

    private fun block(seconds: Int, kind: BlockKind, short: Boolean = false, name: String = if (kind == BlockKind.REST) "Rust" else "Werk") =
        Block(name, kind, BlockDuration.Time(seconds), if (kind == BlockKind.REST) null else Target.Power(200, 220), shortCues = short)

    private fun series(work: Int, rest: Int, times: Int): Workout = Workout(
        "$work/$rest",
        (1..times).flatMap { i ->
            listOfNotNull(block(work, BlockKind.INTERVAL, short = true), block(rest, BlockKind.REST, short = true).takeIf { i < times })
        },
    )

    /** "twee, een" before the block that ends at second [end], or "drie, twee, een". */
    private fun two(end: Long) = listOf(end - 2 to 2, end - 1 to 1)
    private fun three(end: Long) = listOf(end - 3 to 3) + two(end)

    @Test
    fun aTabataCountsDownBeforeEveryChange() {
        // 20 work, 10 rest, three times; the last block had no countdown and gets none
        assertEquals(two(20) + two(30) + two(50) + two(60), countdown(series(20, 10, 3)))
    }

    @Test
    fun thirtyThirtyAndFortyTwenty() {
        // a rest of 20 s or more keeps "drie, twee, een"
        assertEquals(two(30) + three(60), countdown(series(30, 30, 2)), "the last effort had no countdown and gets none")
        assertEquals(two(40) + three(60), countdown(series(40, 20, 2)))
    }

    @Test
    fun aNormalWorkoutKeepsThreeTwoOne() {
        val workout = Workout(
            "w",
            listOf(block(300, BlockKind.WARMUP), block(240, BlockKind.INTERVAL), block(120, BlockKind.REST), block(240, BlockKind.INTERVAL), block(180, BlockKind.COOLDOWN)),
        )
        assertEquals(three(300) + three(540) + three(660) + three(900) + three(1080), countdown(workout))
    }

    @Test
    fun veryShortBlocksAndDistancesAreLeftAlone() {
        val short = Workout("w", listOf(block(4, BlockKind.INTERVAL), block(5, BlockKind.REST), block(15, BlockKind.INTERVAL), block(30, BlockKind.INTERVAL)))
        assertEquals(two(9) + two(24) + three(54), countdown(short), "nothing for 4 s, two words from 5 s, three for the longer last one")
        // a short last block has no countdown, as before
        assertEquals(emptyList(), countdown(Workout("w", listOf(block(10, BlockKind.INTERVAL)))))
        val distance = Block("500 meter", BlockKind.INTERVAL, BlockDuration.Distance(500), Target.Power(200, 220))
        val words = play(Workout("w", listOf(distance, block(30, BlockKind.INTERVAL)))).filter { it.event.type == MotivationType.COUNTDOWN }
        assertEquals(listOf(1, 1, 1), words.map { it.event.blockIndex }, "a distance block does not count down")
    }

    @Test
    fun theStartLineOfAShortBlockLeavesTheTargetToTheScreen() {
        val short = play(Workout("w", listOf(block(10, BlockKind.INTERVAL), block(60, BlockKind.INTERVAL))))
        val starts = short.filter { it.event.type == MotivationType.BLOCK_START }.map { it.text!! }
        assertTrue("tussen" !in starts[0], starts[0])
        assertTrue("tussen" in starts[1], starts[1])
    }

    @Test
    fun nothingCheeringIsSaidInARestWarmingUpOrCoolDownOfAnyLibraryWorkout() {
        val cheering = listOf("Je kunt het", "Daar gaan we", "Houd vol", "Hou vol", "geef alles")
        val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones())
        val extra = Workout("w", listOf(block(120, BlockKind.WARMUP), block(90, BlockKind.REST), Block("Rust", BlockKind.REST, BlockDuration.Distance(1000)), block(90, BlockKind.COOLDOWN)))
        var checked = 0
        for (workout in WorkoutLibrary.all.filterNot { it.openEnded }.map { it.resolve(context) } + extra) {
            for (seed in 1..6) {
                for (said in play(workout, seed)) {
                    val kind = workout.blocks[said.event.blockIndex].kind
                    val text = said.text ?: continue
                    if (said.event.type == MotivationType.WORKOUT_DONE || kind !in listOf(BlockKind.REST, BlockKind.WARMUP, BlockKind.COOLDOWN)) continue
                    checked++
                    assertTrue(cheering.none { it in text }, "${workout.name}, $kind, ${said.event.key}: $text")
                    if (kind == BlockKind.REST) {
                        assertTrue(said.event.type in listOf(MotivationType.BLOCK_START, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.COUNTDOWN), "${said.event.type}: $text")
                    }
                }
            }
        }
        assertTrue(checked > 500)
    }
}
