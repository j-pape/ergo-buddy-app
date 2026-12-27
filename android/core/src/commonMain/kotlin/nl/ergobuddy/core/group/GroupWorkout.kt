package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Workout

/**
 * A block as a group needs it: no targets, they stay on each phone. [durationMs] null = a distance block. [hasTarget] = the block has a target of the
 * own kind; only work blocks with a target are scored.
 */
data class GroupBlock(val kind: BlockKind, val durationMs: Long?, val hasTarget: Boolean) {
    val scored: Boolean get() = hasTarget && (kind == BlockKind.INTERVAL || kind == BlockKind.FREE)
}

/**
 * The group version of a solo workout: without the warm-up and cool-down blocks, and without a rest that would
 * then be first or last. Everybody warms up beforehand; the group starts together with the first real block and is done after the last one. Rest
 * between blocks stays. The solo workout itself is not changed. Null when nothing is left.
 *
 * Everything in a group uses this version: the schedule, the workout each phone runs, total time, block numbers, timeline, lobby and result.
 */
fun Workout.groupVersion(): Workout? {
    val kept = blocks
        .filter { it.kind != BlockKind.WARMUP && it.kind != BlockKind.COOLDOWN }
        .dropWhile { it.kind == BlockKind.REST }
        .dropLastWhile { it.kind == BlockKind.REST }
    return if (kept.isEmpty()) null else copy(blocks = kept)
}

/** Why a workout cannot be done as a group. */
enum class GroupRefusal {
    /** Everyone would be ready at another moment. */
    DISTANCE_BLOCKS,
    /** A test: nothing to score against a target, and something to do alone. */
    TEST_WORKOUT,
    /** The length is not fixed, so there is no shared schedule. */
    OPEN_ENDED,
    /** Nothing is left: there is none, or it was only warm-up, cool-down and rest. */
    EMPTY,
    TOO_LONG,
}

/** The workout of a group. Every phone resolves its own targets; only the shape is shared. */
data class GroupWorkout(
    val blocks: List<GroupBlock>,
    val openEnded: Boolean = false,
    /** For a [Game]: which one, since games can have the same schedule. Null for a workout. */
    val game: String? = null,
) {
    val refusal: GroupRefusal?
        get() = when {
            // a time trial over a distance is refused for the distance; the other tests (both FTP tests) as tests
            blocks.any { it.kind == BlockKind.TEST } && blocks.all { it.durationMs != null } -> GroupRefusal.TEST_WORKOUT
            openEnded -> GroupRefusal.OPEN_ENDED
            blocks.isEmpty() -> GroupRefusal.EMPTY
            blocks.any { it.durationMs == null } -> GroupRefusal.DISTANCE_BLOCKS
            blocks.size > GroupConfig.MAX_BLOCKS || blocks.sumOf { it.durationMs!! } > MAX_TOTAL_MS -> GroupRefusal.TOO_LONG
            else -> null
        }

    /** All moments (relative to the start) at which something changes: the start, every block change and the end. */
    val boundaries: List<Long> by lazy { blocks.runningFold(0L) { at, b -> at + (b.durationMs ?: 0) } }

    /** Start of block [index] relative to the start of the workout; `blocks.size` gives the end. */
    fun startOf(index: Int): Long = boundaries[index]

    val totalMs: Long get() = startOf(blocks.size)

    /** For the lobby ("warm eerst zelf op"): the group starts straight away with the first block, without a warm-up together. */
    val warmUpFirst: Boolean get() = blocks.firstOrNull()?.kind != BlockKind.WARMUP

    fun lengthOf(index: Int): Long = blocks[index].durationMs ?: 0

    /** The block at [positionMs] since the start; null before the start and from the end on. */
    fun blockAt(positionMs: Long): Int? {
        if (positionMs < 0) return null
        for (i in blocks.indices) if (positionMs < boundaries[i + 1]) return i
        return null
    }

    /** Tells phones apart that have different versions of a workout. Fits in 32 bits (FNV-1a). */
    val fingerprint: Long
        get() {
            var h = 0x811C9DC5L
            if (game != null) return game.encodeToByteArray().fold(h) { hash, b -> ((hash xor b.toLong()) * 0x01000193L) and 0xFFFFFFFFL }
            for (b in blocks) {
                // whether it is scored, not whether it has a target: the light target a phone gives a rest must not matter
                for (v in longArrayOf(b.kind.ordinal.toLong(), b.durationMs ?: -1, if (b.scored) 1 else 0)) {
                    h = ((h xor v) * 0x01000193L) and 0xFFFFFFFFL
                }
            }
            return h
        }

    companion object {
        const val MAX_TOTAL_MS = 4L * 60 * 60 * 1000

        /**
         * The shape of the group version ([groupVersion]) of a solo workout. A distance block gets no duration (its `durationSec` there is only an
         * estimate), so the workout is refused. [openEnded] comes from the library template.
         */
        fun of(workout: Workout, openEnded: Boolean = false): GroupWorkout = GroupWorkout(
            workout.groupVersion()?.blocks.orEmpty()
                .map { GroupBlock(it.kind, if (it.distanceM != null) null else it.durationSec * 1000L, it.target != null) },
            openEnded,
        )
    }
}
