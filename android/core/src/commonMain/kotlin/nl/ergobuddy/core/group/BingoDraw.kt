package nl.ergobuddy.core.group

/** How hard a game of Bingo is; the starter chooses it (solo: the rower). [id] is what the group document says. */
enum class BingoLevel(val id: String) {
    EASY("easy"),
    MEDIUM("medium"),
    HARD("hard"),
    ;

    companion object {
        fun of(id: String): BingoLevel? = entries.firstOrNull { it.id == id }
    }
}

/** What a haul has to be in one round of Bingo: a split per 500 m in whole seconds and a stroke rate that go together. */
data class BingoTarget(val splitSec: Int, val spm: Int)

/**
 * The draw of a game of Bingo. Nothing is sent for it: every phone derives the same five targets from what all of them share, the group and its
 * start. So the values could be worked out before the tombola shows them; that is accepted, the scores come from the phones anyway.
 *
 * No rate is above [MAX_SPM], so that a rowing machine that cannot be rowed fast (a WaterRower) takes part in every round without anybody having
 * to say what they row on. The vectors in contracts/group/fixtures/bingo.json pin the generator and the tables: changing either changes the game
 * between app versions.
 */
object BingoDraw {
    const val ROUNDS = 5
    const val MAX_SPM = 26

    fun table(level: BingoLevel): List<BingoTarget> = when (level) {
        BingoLevel.EASY -> EASY
        BingoLevel.MEDIUM -> MEDIUM
        BingoLevel.HARD -> HARD
    }

    /** The targets of the [ROUNDS] rounds; two rounds after each other never have the same. */
    fun targets(level: BingoLevel, group: String, startSeq: Long, startAtMs: Long): List<BingoTarget> {
        val table = table(level)
        val random = SplitMix64(fnv1a("bingo|$group|$startSeq|$startAtMs"))
        var previous = -1
        return List(ROUNDS) {
            // one less to choose from after the first round: the one just had is stepped over
            var index = random.below(if (previous < 0) table.size else table.size - 1)
            if (previous in 0..index) index++
            previous = index
            table[index]
        }
    }

    private fun pairs(vararg values: Pair<Int, Int>) = values.map { BingoTarget(it.first, it.second) }

    private val EASY = pairs(165 to 18, 160 to 19, 155 to 20, 150 to 20, 145 to 21, 140 to 22)
    private val MEDIUM = pairs(140 to 20, 135 to 21, 132 to 22, 130 to 22, 127 to 23, 125 to 24)
    private val HARD = pairs(125 to 22, 120 to 23, 117 to 24, 115 to 24, 112 to 25, 110 to 26)

    private fun fnv1a(text: String): ULong =
        text.encodeToByteArray().fold(0xcbf29ce484222325uL) { hash, byte -> (hash xor byte.toUByte().toULong()) * 0x100000001b3uL }

    private class SplitMix64(private var state: ULong) {
        fun below(bound: Int): Int {
            state += 0x9e3779b97f4a7c15uL
            var z = state
            z = (z xor (z shr 30)) * 0xbf58476d1ce4e5b9uL
            z = (z xor (z shr 27)) * 0x94d049bb133111ebuL
            return ((z xor (z shr 31)) % bound.toULong()).toInt()
        }
    }
}
