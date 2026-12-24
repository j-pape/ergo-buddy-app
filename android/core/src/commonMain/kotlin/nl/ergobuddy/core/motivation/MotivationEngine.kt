package nl.ergobuddy.core.motivation

import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.WorkoutState
import kotlin.random.Random

enum class MotivationType {
    BLOCK_START,
    HALFWAY,
    /** Preview of the next block, about 30 s before the current one ends (only for blocks of at least one minute). */
    NEXT_BLOCK_PREVIEW,
    LAST_10_SECONDS,
    /** Spoken countdown tick before a block ends; the number (3, 2 or 1) is in the `seconds` param. */
    COUNTDOWN,
    /** Sustained below the range (too easy). */
    WENT_OUT_OF_RANGE_LOW,
    /** Sustained above the range (too hard). */
    WENT_OUT_OF_RANGE_HIGH,
    BACK_IN_RANGE,
    WORKOUT_DONE,
}

/** How much an event may interrupt or override the rate limiting. */
enum class MotivationPriority { LOW, NORMAL, CRITICAL }

/**
 * A moment to say something. [key] identifies the line to speak (type plus variant, e.g. `went_out_of_range_low_2`); the Dutch texts and the speech come in
 * a later phase. [params] carries numbers for the text: `block` (index), `next_block` (index), `seconds`.
 */
data class MotivationEvent(
    val type: MotivationType,
    val key: String,
    val priority: MotivationPriority,
    val blockIndex: Int,
    val params: Map<String, Int> = emptyMap(),
)

data class MotivationConfig(
    /** Minimum time between two spoken messages of priority LOW (feedback on range). NORMAL events use a quarter of it. CRITICAL events are never held back. */
    val minIntervalMs: Long = 20_000,
    /** Below/above the range for this long before we say something. */
    val outOfRangeSustainMs: Long = 5_000,
    /** In range again for this long before we say "back in range" (only after we actually reported leaving). */
    val backInRangeSustainMs: Long = 3_000,
    /** After a block starts, the rower gets this long to find the target before we nag. */
    val blockGraceMs: Long = 10_000,
    /** Remind again after this long when still out of range. */
    val reminderMs: Long = 30_000,
    /** At most this many LOW priority messages per block. */
    val maxLowPerBlock: Int = 4,
    val countdown: Boolean = true,
    /**
     * In a group: the lines about the workout itself (not about the own rowing) come out the same on every phone, whatever each rower did. Their
     * variant follows from the block, and a remark about the own rowing never holds one back.
     */
    val together: Boolean = false,
    /** Number of text variants available per type; the engine never picks the same variant twice in a row for a type. */
    val variants: Map<MotivationType, Int> = MotivationType.entries.associateWith {
        when (it) {
            MotivationType.COUNTDOWN -> 1
            MotivationType.HALFWAY -> 4
            else -> 3
        }
    },
)

/**
 * Turns a stream of [WorkoutState]s into [MotivationEvent]s. Pure: it only reads the states and the time passed in with them ([onState]'s `nowMs`),
 * so it can be tested without speech.
 *
 * Anti-annoyance rules:
 * - Each trigger fires at most once per block (range feedback: once per excursion, then at most a reminder every [MotivationConfig.reminderMs]).
 * - Rate limiting by priority: LOW messages are at least [MotivationConfig.minIntervalMs] apart (and at most [MotivationConfig.maxLowPerBlock] per block),
 *   NORMAL messages a quarter of that, CRITICAL messages (block start, countdown, workout done) are never held back. Held-back events are dropped, not queued (range
 *   feedback is simply evaluated again on the next state while the situation lasts).
 * - Rest blocks are quiet: no halfway, no last-10-seconds and no range feedback (start, preview of the next block and countdown only).
 * - Countdown: "3, 2, 1" before the end of a timed block of 20 s or more (in a fast series only in its rests); every other change from a timed block of
 *   5 s or more gets "2, 1".
 * - Fast interval series ([nl.ergobuddy.core.workout.Block.shortCues]): only the start cue and the countdown.
 * - Distance blocks count in metres: halfway, "200 m to go" instead of the preview, "100 m to go" instead of the last 10 seconds, no countdown
 *   (the events carry a `meters` param then).
 * - No range feedback in the first seconds of a block, in the last 10 seconds of a block, or while paused.
 * - "Back in range" is only said after an out-of-range message was actually emitted for this excursion.
 * - The text variant of a type never repeats back to back (in a group, see [MotivationConfig.together], it follows from the block number).
 */
class MotivationEngine(
    private val config: MotivationConfig = MotivationConfig(),
    private val random: Random = Random(1),
) {
    private var blockIndex = -1
    private var startedBlock = false
    private var halfway = false
    private var preview = false
    private var last10 = false
    private val countdownSent = HashSet<Int>()
    private var done = false

    private var lastEmittedMs: Long? = null
    private var lowInBlock = 0
    private val lastVariant = HashMap<MotivationType, Int>()

    private var outStatus: TargetStatus? = null
    private var outSinceMs = 0L
    private var outReported = false
    private var lastReportMs = 0L
    private var inSinceMs: Long? = null

    /** Feed every new state; returns the events to speak now (usually none). */
    fun onState(state: WorkoutState, nowMs: Long): List<MotivationEvent> {
        val out = ArrayList<MotivationEvent>()
        if (done) return out
        if (state.status == RunStatus.WAITING) return out

        if (state.blockIndex != blockIndex) resetBlock(state.blockIndex)

        if (state.status == RunStatus.FINISHED) {
            done = true
            emit(out, MotivationType.WORKOUT_DONE, MotivationPriority.CRITICAL, state, nowMs)
            return out
        }
        if (state.status == RunStatus.PAUSED) {
            // the excursion clock does not run while paused
            outStatus = null
            inSinceMs = null
            return out
        }

        if (!startedBlock) {
            startedBlock = true
            val params = HashMap<String, Int>()
            params["block"] = state.blockIndex
            emit(out, MotivationType.BLOCK_START, MotivationPriority.CRITICAL, state, nowMs, params)
        }

        val rest = state.block.kind == BlockKind.REST
        val short = state.block.shortCues
        val meters = state.blockTargetM
        if (meters != null) distanceCues(out, state, nowMs, meters) else timeCues(out, state, nowMs, rest, short)

        if (!rest && !short) rangeFeedback(out, state, nowMs)
        return out
    }

    private fun timeCues(out: MutableList<MotivationEvent>, state: WorkoutState, nowMs: Long, rest: Boolean, short: Boolean) {
        val durationMs = state.blockElapsedMs + state.blockRemainingMs
        val remaining = state.blockRemainingMs
        // Rest is for recovering, not for cheering: only the start (with its length), a look at what comes next and the countdown are said.
        if (!rest && !short && !halfway && durationMs >= 30_000 && state.blockElapsedMs >= durationMs / 2 && remaining > 15_000) {
            halfway = true
            emit(out, MotivationType.HALFWAY, MotivationPriority.NORMAL, state, nowMs)
        }
        if (!short && !preview && state.nextBlock != null && durationMs >= (if (rest) 40_000 else 60_000) && remaining <= 30_000 && remaining > 10_000) {
            preview = true
            emit(out, MotivationType.NEXT_BLOCK_PREVIEW, MotivationPriority.NORMAL, state, nowMs, mapOf("next_block" to state.blockIndex + 1))
        }
        if (!rest && !short && !last10 && durationMs >= 20_000 && remaining <= 10_000) {
            last10 = true
            emit(out, MotivationType.LAST_10_SECONDS, MotivationPriority.NORMAL, state, nowMs)
        }
        if (config.countdown) {
            // "drie, twee, een" before the end of a longer block; every other change of block still gets "twee, een"
            val from = when {
                durationMs >= 20_000 && (!short || rest) -> 3
                state.nextBlock != null && durationMs >= SHORT_COUNTDOWN_MIN_MS -> 2
                else -> 0
            }
            val secs = state.blockRemainingSecCeil
            if (secs in 1..from && countdownSent.add(secs)) {
                emit(out, MotivationType.COUNTDOWN, MotivationPriority.CRITICAL, state, nowMs, mapOf("seconds" to secs))
            }
        }
    }

    private fun distanceCues(out: MutableList<MotivationEvent>, state: WorkoutState, nowMs: Long, meters: Int) {
        val left = state.blockRemainingM ?: return
        if (!halfway && meters >= HALFWAY_MIN_M && left <= meters / 2 && left > 0) {
            halfway = true
            emit(out, MotivationType.HALFWAY, MotivationPriority.NORMAL, state, nowMs)
        }
        if (meters < ALMOST_MIN_M) return
        if (!preview && state.nextBlock != null && left <= PREVIEW_M && left > LAST_M) {
            preview = true
            emit(out, MotivationType.NEXT_BLOCK_PREVIEW, MotivationPriority.NORMAL, state, nowMs, mapOf("next_block" to state.blockIndex + 1, "meters" to PREVIEW_M))
        }
        if (!last10 && left <= LAST_M && left > 0) {
            last10 = true
            emit(out, MotivationType.LAST_10_SECONDS, MotivationPriority.NORMAL, state, nowMs, mapOf("meters" to LAST_M))
        }
    }

    private companion object {
        /** What is said at a moment and about a thing that is the same for everybody in a group. */
        val ABOUT_THE_WORKOUT = setOf(
            MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.LAST_10_SECONDS,
            MotivationType.COUNTDOWN, MotivationType.WORKOUT_DONE,
        )

        /** Shorter blocks get no countdown: it would cut off their own start line. */
        const val SHORT_COUNTDOWN_MIN_MS = 5_000
        const val HALFWAY_MIN_M = 250
        const val ALMOST_MIN_M = 500
        const val PREVIEW_M = 200
        const val LAST_M = 100
    }

    private fun resetBlock(index: Int) {
        blockIndex = index
        startedBlock = false
        halfway = false
        preview = false
        last10 = false
        countdownSent.clear()
        lowInBlock = 0
        outStatus = null
        outReported = false
        inSinceMs = null
    }

    private fun rangeFeedback(out: MutableList<MotivationEvent>, state: WorkoutState, nowMs: Long) {
        val target = state.target ?: return
        val status = target.status
        val inGrace = state.blockElapsedMs < config.blockGraceMs || state.blockRemainingMs <= 10_000
        if (status == TargetStatus.NO_DATA || inGrace) {
            // do not let a grace period or missing data count as an excursion
            outStatus = null
            inSinceMs = null
            return
        }
        if (status == TargetStatus.IN_RANGE) {
            outStatus = null
            val since = inSinceMs ?: nowMs.also { inSinceMs = it }
            if (outReported && nowMs - since >= config.backInRangeSustainMs) {
                outReported = false
                emit(out, MotivationType.BACK_IN_RANGE, MotivationPriority.LOW, state, nowMs)
            }
            return
        }
        inSinceMs = null
        if (outStatus != status) {
            outStatus = status
            outSinceMs = nowMs
            return
        }
        val sustained = nowMs - outSinceMs >= config.outOfRangeSustainMs
        val due = !outReported || nowMs - lastReportMs >= config.reminderMs
        if (sustained && due) {
            val type = if (status == TargetStatus.TOO_LOW) MotivationType.WENT_OUT_OF_RANGE_LOW else MotivationType.WENT_OUT_OF_RANGE_HIGH
            if (emit(out, type, MotivationPriority.LOW, state, nowMs)) {
                outReported = true
                lastReportMs = nowMs
            }
        }
    }

    /** Applies the rate limiting and, if allowed, adds the event. Returns whether it was emitted. */
    private fun emit(
        out: MutableList<MotivationEvent>,
        type: MotivationType,
        priority: MotivationPriority,
        state: WorkoutState,
        nowMs: Long,
        params: Map<String, Int> = emptyMap(),
    ): Boolean {
        val shared = config.together && type in ABOUT_THE_WORKOUT
        val last = lastEmittedMs
        if (last != null && !shared) {
            val gap = when (priority) {
                MotivationPriority.CRITICAL -> 0L
                MotivationPriority.NORMAL -> config.minIntervalMs / 4
                MotivationPriority.LOW -> config.minIntervalMs
            }
            if (nowMs - last < gap) return false
        }
        if (priority == MotivationPriority.LOW) {
            if (lowInBlock >= config.maxLowPerBlock) return false
            lowInBlock++
        }
        lastEmittedMs = nowMs
        val variant = if (shared) state.blockIndex % (config.variants[type] ?: 1) else pickVariant(type)
        out.add(MotivationEvent(type, "${type.name.lowercase()}_$variant", priority, state.blockIndex, params))
        return true
    }

    private fun pickVariant(type: MotivationType): Int {
        val n = config.variants[type] ?: 1
        if (n <= 1) return 0
        val prev = lastVariant[type]
        var v = random.nextInt(n)
        if (v == prev) v = (v + 1 + random.nextInt(n - 1)) % n
        lastVariant[type] = v
        return v
    }
}
