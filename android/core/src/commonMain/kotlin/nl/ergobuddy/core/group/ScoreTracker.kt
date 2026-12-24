package nl.ergobuddy.core.group

/** How the rower is doing right now, as the phone itself sees it. */
enum class RowingStatus {
    IN_TARGET,
    OFF_TARGET,
    /** The rower is connected but not rowing: counts as not in the target. */
    STANDSTILL,
    /** No data from the ergometer (or heart rate band for a heart rate target): counts against the 80 % rule. */
    NO_DATA,
}

/**
 * Measures the own score per scored block against the shared schedule. Feed it often (every sample and tick); a status holds until the next call, for
 * at most 3 seconds. It only needs to know whether the rower is in the target, never how hard they row.
 */
class ScoreTracker(private val workout: GroupWorkout) {
    private class Block {
        var elapsedMs = 0L
        var usableMs = 0L
        var inTargetMs = 0L
    }

    private val blocks = HashMap<Int, Block>()
    private var lastMs: Long? = null
    private var lastStatus = RowingStatus.NO_DATA

    /** [positionMs] = shared time since the scheduled start (negative before it). */
    fun observe(positionMs: Long, status: RowingStatus) {
        val from = lastMs
        if (from != null && positionMs < from) return // the clock jumped back: wait until it catches up
        if (from != null) credit(from, positionMs)
        lastMs = positionMs
        lastStatus = status
    }

    private fun credit(from: Long, to: Long) {
        var t = maxOf(from, 0)
        val heldUntil = from + GroupConfig.MAX_HOLD_MS
        while (t < to) {
            val i = workout.blockAt(t) ?: return
            val end = minOf(to, workout.startOf(i + 1))
            if (workout.blocks[i].scored) {
                val block = blocks.getOrPut(i) { Block() }
                block.elapsedMs += end - t
                val data = if (lastStatus == RowingStatus.NO_DATA) 0 else maxOf(0, minOf(end, heldUntil) - t)
                block.usableMs += data
                if (lastStatus == RowingStatus.IN_TARGET) block.inTargetMs += data
            }
            t = end
        }
    }

    /**
     * The score of a block so far; null before anything of it was measured. [endPositionMs] = where the group workout ends, earlier than the workout
     * when the starter ended it.
     */
    fun score(blockIndex: Int, seq: Long, endPositionMs: Long = workout.totalMs): GroupMessage.Score? {
        val b = blocks[blockIndex] ?: return null
        val final = (lastMs ?: 0) >= minOf(workout.startOf(blockIndex + 1), endPositionMs)
        return GroupMessage.Score(seq, blockIndex, b.elapsedMs, b.usableMs, b.inTargetMs, final)
    }

    val measuredBlocks: List<Int> get() = blocks.keys.sorted()
}
