package nl.ergobuddy.core.group

/** A spoken number of the 3-2-1 before the start, a block change or the end. */
enum class CountWord(val beforeMs: Long) { THREE(3_000), TWO(2_000), ONE(1_000) }

/** "Start playing [word] at [playAtLocalMs] on the own monotonic clock": the audio delay of this device is already subtracted. */
data class PlannedCue(val word: CountWord, val boundaryIndex: Int, val playAtLocalMs: Long)

/**
 * Plans the countdown ahead of time, so that the audio system can start it at an exact moment instead of on a ticking timer.
 */
class CountdownPlanner(private val workout: GroupWorkout) {
    private val planned = HashSet<Pair<Long, CountWord>>()

    /** The cues that must be handed to the audio system now; each is returned once. */
    fun due(localMs: Long, clock: SharedClock, startAtMs: Long, audioDelayMs: Long, endAtMs: Long = Long.MAX_VALUE): List<PlannedCue> {
        val result = ArrayList<PlannedCue>()
        var previous: Long? = null
        workout.boundaries.forEachIndexed { index, boundary ->
            val at = startAtMs + boundary
            for (word in CountWord.entries) {
                // a block shorter than the countdown gets only the numbers that fit in it
                val before = previous
                if (before != null && boundary - word.beforeMs < before) continue
                if (at > endAtMs) continue
                val play = clock.localAt(at - word.beforeMs) - audioDelayMs
                val ahead = play - localMs
                if (ahead <= GroupConfig.CUE_HORIZON_MS && ahead >= -GroupConfig.CUE_MAX_LATE_MS && planned.add(at to word)) {
                    result += PlannedCue(word, index, play)
                }
            }
            previous = boundary
        }
        return result
    }
}
