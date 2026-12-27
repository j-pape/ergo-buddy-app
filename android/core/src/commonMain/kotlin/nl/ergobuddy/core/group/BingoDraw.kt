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
 * a game and two rounds after each other are at least [MIN_STEP_S] apart. No rate is above [MAX_SPM], so that a rowing machine that cannot be rowed
 * fast (a WaterRower) takes part in every round without anybody having to say what they row on. The vectors in contracts/group/fixtures/bingo.json
 * pin the generator and the ranges: changing either changes the game between app versions.
 */
object BingoDraw {
    const val ROUNDS = 5
    const val MIN_SPM = 18
    const val MAX_SPM = 26
    const val MIN_STEP_S = 3

    /** The splits per 500 m, in whole seconds, a level draws from. */
    fun splits(level: BingoLevel): IntRange = when (level) {
        BingoLevel.EASY -> 140..165
        BingoLevel.MEDIUM -> 125..145
        BingoLevel.HARD -> 110..128
    }

    /**
     * The rates that go with [split]: the natural one, which rises evenly from the slowest to the fastest split of the level, and one below and above
     * it, within [MIN_SPM] and [MAX_SPM].
     */
    fun rates(level: BingoLevel, split: Int): List<Int> {
        val splits = splits(level)
        val (slow, fast) = when (level) {
            BingoLevel.EASY -> 19 to 21
            BingoLevel.MEDIUM -> 21 to 24
            BingoLevel.HARD -> 22 to 25
        }
        val span = splits.last - splits.first
        val natural = slow + ((splits.last - split) * (fast - slow) * 2 + span) / (2 * span)
        return (natural - 1..natural + 1).filter { it in MIN_SPM..MAX_SPM }
    }

    /** The stroke rates a level can draw: from the lowest rate of its slowest split to the highest rate of its fastest, for the start page's "tempo 18–22". */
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
