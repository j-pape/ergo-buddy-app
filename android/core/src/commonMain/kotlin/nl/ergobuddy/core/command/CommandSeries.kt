package nl.ergobuddy.core.command

/** The eight orders of Commando, in the numbers of the design. The coach says exactly these words. */
enum class CommandOrder(val number: Int, val onlyWithCommand: Boolean = false) {
    FASTER(1), SLOWER(2), STRONGER(3), SOFTER(4), FASTER_AND_STRONGER(5), FULL_POWER(6), STOP(7, onlyWithCommand = true), HOLD(8, onlyWithCommand = true),
}

/** Where the engine gets its calls: the series of a game, or a fixed list in a test. */
interface CommandSeriesSource {
    /** The call [index] (from 1). */
    fun call(index: Int): CommandCall

    /** How many strokes are rowed on as normal before call [index] may be given. */
    fun restStrokes(index: Int): Int
}

/** One call of the series: its place (from 1), the order, and whether it comes with "Commando" (then it has to be done; without it, it must not be). */
data class CommandCall(val index: Int, val order: CommandOrder, val withCommand: Boolean)

/**
 * The series of orders of a game: the same on every phone of a group (and for a rower alone, from any seed), derived from [seed] with a fixed generator,
 * so the same seed gives the same series in every app version that plays it. Nothing personal is in it.
 *
 * - The share of calls without "Commando" rises from 5 % at the first call to 50 % at the [RAMP_CALLS]th (the fifteenth), and stays there. Never more than two
 *   without "Commando" in a row; the chance that is drawn is raised for that, so that the share that is really met follows the wanted one.
 * - "Stop" and "Houd vast" only come with commando.
 * - From the [COMBINED_FROM]th call "Sneller en krachtiger" is more likely (the only combined order); no other combination exists.
 * - The same order never comes twice in a row.
 */
class CommandSeries(private val seed: Long) : CommandSeriesSource {
    private val calls = ArrayList<CommandCall>()
    private val random = SplitMix(seed)
    private val rests = ArrayList<Int>()

    /** The call [index] (from 1). */
    override fun call(index: Int): CommandCall {
        require(index >= 1) { "calls start at 1" }
        while (calls.size < index) next()
        return calls[index - 1]
    }

    /** How many strokes are rowed on as normal before call [index] may be given: 3 to 5, so that the normal level is right again. */
    override fun restStrokes(index: Int): Int {
        call(index)
        return rests[index - 1]
    }

    private fun next() {
        val index = calls.size + 1
        // the same number of draws for every call: the chance is always drawn, and only then the rule of at most two in a row is applied
        val twoWithout = calls.size >= 2 && !calls[calls.size - 1].withCommand && !calls[calls.size - 2].withCommand
        val without = random.unit() < drawnChance(shareWithoutCommand(index)) && !twoWithout
        val previous = calls.lastOrNull()?.order
        val options = CommandOrder.entries.filter { it != previous && (!without || !it.onlyWithCommand) }
        val weights = options.map { weight(it, index) }
        var pick = random.unit() * weights.sum()
        var chosen = options.last()
        for ((i, o) in options.withIndex()) {
            pick -= weights[i]
            if (pick < 0) { chosen = o; break }
        }
        calls += CommandCall(index, chosen, !without)
        rests += MIN_REST + random.below(MAX_REST - MIN_REST + 1)
    }

    private fun weight(order: CommandOrder, index: Int): Double = when {
        order == CommandOrder.FASTER_AND_STRONGER && index >= COMBINED_FROM -> 2.5
        order.onlyWithCommand -> 0.7
        else -> 1.0
    }

    companion object {
        const val RAMP_CALLS = 15
        const val COMBINED_FROM = 15
        const val MIN_REST = 3
        const val MAX_REST = 5

        /** The share of calls without commando that is wanted at call [index]: 5 % rising evenly to 50 % at the [RAMP_CALLS]th call, then flat. */
        fun shareWithoutCommand(index: Int): Double = 0.05 + 0.45 * (index - 1).coerceIn(0, RAMP_CALLS - 1) / (RAMP_CALLS - 1)

        /**
         * The chance to draw for a call so that, with at most two without commando in a row, the share that is really met in the long run is [wanted]:
         * the share met is (p + p^2) / (1 + p + p^2), so p = (sqrt(1 + 4 t / (1 - t)) - 1) / 2. For 50 % that is 0.618, for 5 % about 0.05.
         */
        fun drawnChance(wanted: Double): Double {
            val t = wanted.coerceIn(0.0, 0.95)
            return (kotlin.math.sqrt(1.0 + 4.0 * t / (1.0 - t)) - 1.0) / 2.0
        }

        /** Strokes to react in, after the one stroke to think: 4 for the first two calls, 3 for the third to fifth, 2 from the sixth; "Houd vast" always 4. */
        fun windowStrokes(index: Int, order: CommandOrder): Int = when {
            order == CommandOrder.HOLD -> 4
            index <= 2 -> 4
            index <= 5 -> 3
            else -> 2
        }
    }
}

/** A small deterministic generator (SplitMix64), the same everywhere. */
internal class SplitMix(seed: Long) {
    private var state: ULong = seed.toULong() xor 0x6a09e667f3bcc909uL

    private fun nextLong(): ULong {
        state += 0x9e3779b97f4a7c15uL
        var z = state
        z = (z xor (z shr 30)) * 0xbf58476d1ce4e5b9uL
        z = (z xor (z shr 27)) * 0x94d049bb133111ebuL
        return z xor (z shr 31)
    }

    /** A number in [0, 1). */
    fun unit(): Double = (nextLong() shr 11).toDouble() / (1L shl 53).toDouble()

    fun below(bound: Int): Int = (nextLong() % bound.toULong()).toInt()
}
