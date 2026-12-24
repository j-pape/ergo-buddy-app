package nl.ergobuddy.core.group

import nl.ergobuddy.core.present.roundHalfUpInt

/** Why someone has a result but no place. */
enum class NoRank {
    /** Less than 80 % of the time with data. */
    NOT_ENOUGH_DATA,
    /** Joined so late in the block that it does not count yet. */
    JUST_JOINED,
    /** Left before it was over. */
    LEFT,
}

/** What the ranking needs to know about someone; all of it is in their messages, so every phone derives the same. */
data class Participant(val id: MemberId, val joinedAtMs: Long, val leftAtMs: Long?)

/** The shared data a ranking is computed from. */
data class RankingData(
    val workout: GroupWorkout,
    val startAtMs: Long,
    val endAtMs: Long,
    val participants: List<Participant>,
    val scores: Map<Pair<MemberId, Int>, GroupMessage.Score>,
)

/**
 * @property inTargetMs time in the own target, out of [usableMs] with data; both 0 without a place
 * @property rank null without a place ([noRank] says why); exactly equal ratios share a place
 */
data class Standing(
    val id: MemberId,
    val rank: Int?,
    val inTargetMs: Long,
    val usableMs: Long,
    val late: Boolean,
    val noRank: NoRank?,
) {
    /** 0..1 of the usable time in the own target. */
    val share: Double get() = if (usableMs > 0) inTargetMs.toDouble() / usableMs else 0.0

    /** What is shown. */
    val percent: Int get() = roundHalfUpInt(share * 100)

    /** Positive when this ratio is higher than [other]'s; whole numbers only, so every phone decides the same. */
    fun compareRatio(other: Standing): Int = (inTargetMs * maxOf(1, other.usableMs)).compareTo(other.inTargetMs * maxOf(1, usableMs))
}

/** The ranking rules as pure functions of [RankingData]. */
object Standings {
    /** Part of block [index] that [p] was there for, taking an early end of the group into account. */
    private fun expectedMs(data: RankingData, p: Participant, index: Int): Long {
        val from = data.startAtMs + data.workout.startOf(index)
        val to = minOf(data.startAtMs + data.workout.startOf(index + 1), data.endAtMs)
        return maxOf(0, to - maxOf(from, p.joinedAtMs))
    }

    /** The result of one scored block. */
    fun block(data: RankingData, index: Int): List<Standing> {
        val blockStart = data.startAtMs + data.workout.startOf(index)
        val blockEnd = minOf(data.startAtMs + data.workout.startOf(index + 1), data.endAtMs)
        val rows = data.participants.mapNotNull { p ->
            val expected = expectedMs(data, p, index)
            val score = data.scores[p.id to index]
            if (expected <= 0 && score == null) return@mapNotNull null
            val usable = score?.usableMs ?: 0
            val noRank = when {
                p.leftAtMs != null && p.leftAtMs < blockEnd -> NoRank.LEFT
                p.joinedAtMs > blockStart + LATE_TOLERANCE_MS && expected < GroupConfig.MIN_LATE_MS -> NoRank.JUST_JOINED
                usable < GroupConfig.MIN_USABLE_FRACTION * expected || usable == 0L -> NoRank.NOT_ENOUGH_DATA
                else -> null
            }
            Standing(p.id, null, score?.inTargetMs ?: 0, usable, late(data, p), noRank)
        }
        return ranked(rows)
    }

    /** The standing over all scored blocks up to and including [upTo], weighted by time. */
    fun overall(data: RankingData, upTo: Int = data.workout.blocks.lastIndex): List<Standing> {
        val indices = (0..upTo).filter {
            data.workout.blocks[it].scored && data.startAtMs + data.workout.startOf(it) < data.endAtMs
        }
        if (indices.isEmpty()) return emptyList()
        val through = minOf(data.startAtMs + data.workout.startOf(upTo + 1), data.endAtMs)
        val rows = data.participants.mapNotNull { p ->
            var expected = 0L
            var usable = 0L
            var inTarget = 0L
            for (i in indices) {
                expected += expectedMs(data, p, i)
                val score = data.scores[p.id to i] ?: continue
                usable += score.usableMs
                inTarget += score.inTargetMs
            }
            if (expected <= 0 && usable == 0L) return@mapNotNull null
            val noRank = when {
                p.leftAtMs != null && p.leftAtMs < through -> NoRank.LEFT
                late(data, p) && expected < GroupConfig.MIN_LATE_MS -> NoRank.JUST_JOINED
                usable < GroupConfig.MIN_USABLE_FRACTION * expected || usable == 0L -> NoRank.NOT_ENOUGH_DATA
                else -> null
            }
            Standing(p.id, null, inTarget, usable, late(data, p), noRank)
        }
        return ranked(rows)
    }

    /** Places by the exact share in the target (so also by percent); the id only fixes the order within a shared place. Rows without a place come last. */
    fun ranked(rows: List<Standing>): List<Standing> {
        val (placed, rest) = rows.partition { it.noRank == null }
        val sorted = placed.sortedWith(Comparator<Standing> { a, b -> b.compareRatio(a) }.thenBy { it.id.value })
        var rank = 0
        val numbered = sorted.mapIndexed { i, row ->
            val previous = sorted.getOrNull(i - 1)
            if (previous == null || previous.compareRatio(row) != 0) rank = i + 1
            row.copy(rank = rank)
        }
        // without a place there is no number either: it would depend on how much of the data happened to arrive
        return numbered + rest.sortedBy { it.id.value }.map { it.copy(rank = null, inTargetMs = 0, usableMs = 0) }
    }

    fun late(data: RankingData, p: Participant): Boolean = p.joinedAtMs > data.startAtMs + LATE_TOLERANCE_MS

    /** Arriving within this long after a start is not "late". */
    const val LATE_TOLERANCE_MS = 2_000L
}
