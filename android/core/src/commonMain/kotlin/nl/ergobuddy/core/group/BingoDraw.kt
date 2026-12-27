package nl.ergobuddy.core.group

import kotlin.math.abs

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

/** What a stroke has to be in one round of Bingo: a split per 500 m in whole seconds and a stroke rate that go together. */
data class BingoTarget(val splitSec: Int, val spm: Int)

/**
 * The draw of a game of Bingo. Nothing is sent for it: every phone derives the same five targets from what all of them share, the group and its
 * start (alone: any seed of the rower's own). So the values could be worked out before the tombola shows them; that is accepted, the scores come
 * from the phones anyway.
 *
 * The split is drawn first, any whole second of the level, then one of the stroke rates that go naturally with that split. No split comes up twice in
 * a game and two rounds after each other are at least [MIN_STEP_S] apart. The rate is between [MIN_SPM] and [MAX_SPM] at every level (the owner chose
 * 20 to 30; a machine that cannot be rowed that fast simply does not reach the top of the fast levels). The rate follows the split: the slowest split of a
 * level goes with 20, the fastest with 30, so that the work per stroke stays about the same within a level (about 240, 350 and 510 J) and no fast split
 * comes with a low rate. The vectors in contracts/group/fixtures/bingo.json pin the generator and the ranges: changing either changes the game between
 * app versions, which is why the game's identity says `bingo:2`.
 */
object BingoDraw {
    const val ROUNDS = 5
    const val MIN_SPM = 20
    const val MAX_SPM = 30
    const val MIN_STEP_S = 3

    /** The splits per 500 m, in whole seconds, a level draws from. */
    fun splits(level: BingoLevel): IntRange = when (level) {
        BingoLevel.EASY -> 140..165
        BingoLevel.MEDIUM -> 125..145
        BingoLevel.HARD -> 110..128
    }

    /**
     * The rates that go with [split]: the natural one, which rises evenly from [MIN_SPM] at the slowest split of the level to [MAX_SPM] at the fastest
     * (rounded half up), and one below and one above it, kept within [MIN_SPM] and [MAX_SPM].
     */
    fun rates(level: BingoLevel, split: Int): List<Int> {
        val splits = splits(level)
        // the same at every level: 20 at the slowest split, 30 at the fastest, evenly in between
        val slow = MIN_SPM
        val fast = MAX_SPM
        val span = splits.last - splits.first
        val natural = slow + ((splits.last - split) * (fast - slow) * 2 + span) / (2 * span)
        return (natural - 1..natural + 1).filter { it in MIN_SPM..MAX_SPM }
    }

    /** The stroke rates a level can draw: from the lowest rate of its slowest split to the highest rate of its fastest, for the start page's "tempo 20–30". */
    fun rateRange(level: BingoLevel): IntRange {
        val all = splits(level).flatMap { rates(level, it) }
        return all.min()..all.max()
    }

    /** The targets of the [ROUNDS] rounds. */
    fun targets(level: BingoLevel, group: String, startSeq: Long, startAtMs: Long): List<BingoTarget> {
        val random = SplitMix64(fnv1a("bingo|$group|$startSeq|$startAtMs"))
        val drawn = ArrayList<BingoTarget>(ROUNDS)
        repeat(ROUNDS) {
            val previous = drawn.lastOrNull()?.splitSec
            val open = splits(level).filter { split ->
                drawn.none { it.splitSec == split } && (previous == null || abs(split - previous) >= MIN_STEP_S)
            }
            val split = open[random.below(open.size)]
            val rates = rates(level, split)
            drawn += BingoTarget(split, rates[random.below(rates.size)])
        }
        return drawn
    }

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
