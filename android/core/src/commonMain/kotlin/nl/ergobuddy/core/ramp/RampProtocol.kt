package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Workout

/** Names and the fixed parts of the ramp test. Block names are canonical content, like the library workouts (see `ContentNames`). */
object RampProtocol {
    const val WORKOUT_ID = "ramp-test"
    const val NAME = "FTP-test (ramp)"

    /** The word a step of the ramp is stored with: `Stap 3 · 150 W`. */
    const val STEP_WORD = "Stap"

    private fun warm(name: String, sec: Int) = Block(name, BlockKind.WARMUP, BlockDuration.Time(sec))

    private val pickups = listOf(warm("Versnelling 1", 15), warm("Versnelling 2", 15))

    /** The block names of the two pickups in the warm-up. */
    val pickupNames: Set<String> = pickups.map { it.name }.toSet()

    /** 10 minutes without watt targets: 0-5 easy, 5-8 steady ("you can still talk", Peasy is measured in 6:00-8:00), 8-10 two pickups of 15 s, then easy. */
    val warmupBlocks: List<Block> = listOf(
        warm("Rustig inroeien", 300),
        warm("Gelijkmatig, je kunt nog praten", 180),
        warm("Rustig", 40),
        pickups[0],
        warm("Rustig", 40),
        pickups[1],
        warm("Rustig", 10),
    )

    val warmup: Workout = Workout("Opwarmen", warmupBlocks)

    val cooldownBlock = Block("Cooldown", BlockKind.COOLDOWN, BlockDuration.Time(RampTestConfig.COOLDOWN_SEC))

    val cooldown: Workout = Workout("Cooldown", listOf(cooldownBlock))

    fun stepName(step: Int, watts: Int) = "$STEP_WORD $step · $watts W"

    /** Reads the step scheme of an earlier ramp test from its stored blocks (names `Stap n · W W`, targets `W W`, durations): null when there are fewer than two steps. */
    fun schemeFromBlocks(blocks: List<StoredStep>): StepScheme? {
        val steps = blocks.filter { it.name.startsWith("$STEP_WORD ") }.sortedBy { it.index }
        if (steps.size < 2) return null
        val a = steps[0].watts ?: return null
        val b = steps[1].watts ?: return null
        val step = b - a
        val sec = steps[0].durationSec
        return if (step > 0 && sec > 0) StepScheme(step, sec) else null
    }
}

/** What [RampProtocol.schemeFromBlocks] needs of a stored block. */
data class StoredStep(val index: Int, val name: String, val durationSec: Int, val watts: Int?)
