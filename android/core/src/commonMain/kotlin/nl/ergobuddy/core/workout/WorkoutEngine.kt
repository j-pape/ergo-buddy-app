package nl.ergobuddy.core.workout

import nl.ergobuddy.core.profile.Pace

/** Tunable behaviour of the [WorkoutEngine]. */
data class EngineConfig(
    /** Window of the rolling average used for all status decisions. Short enough to react, long enough to hide stroke-to-stroke noise. */
    val smoothingMs: Long = 4_000,
    /** No activity for this long auto-pauses the clocks. */
    val autoPauseMs: Long = 5_000,
    /** Stay IN_RANGE until the value is this far beyond a bound (hysteresis), per metric. */
    val powerHysteresisW: Double = 3.0,
    val heartRateHysteresisBpm: Double = 2.0,
    val splitHysteresisSec: Double = 1.0,
    val spmHysteresis: Double = 1.0,
    /** For a stroke rate main target (margin of 1 around the target); smaller than [spmHysteresis], which only colours the small SPM tile. */
    val strokeRateTargetHysteresis: Double = 0.5,
    /** Do not start the clock before the first stroke. */
    val waitForFirstStroke: Boolean = true,
    val zones: HeartRateZones = HeartRateZones(),
    /** No stroke for this long: the power and stroke rate the machine keeps repeating are "no data" (see [StrokeFreshness]). */
    val staleMs: Long = StrokeFreshness.DEFAULT_STALE_MS,
    /** A block that has another hold than [staleMs] (a race has a shorter one for hard legs); asked when the block begins. */
    val staleMsFor: ((Block) -> Long)? = null,
    /**
     * The clock is set from outside (a group workout): it runs from the start whatever this rower does, no waiting for a first stroke and no pause,
     * so that every phone is in the same block at the same moment.
     */
    val paced: Boolean = false,
    /**
     * A heart rate block gets a power range from the user's FTP (the block's [Block.heartRateStandIn]) when there is no heart rate, so that there is
     * something to aim at. Decided on real data per block, see [WorkoutEngine]. Off only where that would be wrong.
     */
    val heartRateStandIn: Boolean = true,
)

/**
 * Live workout engine: pure and deterministic. It has no clock of its own; the caller passes the time with every [onSample] and [tick] (so tests and
 * time-accelerated demos just pass other timestamps).
 *
 * Design decisions:
 * - **Timeline.** Elapsed time only advances while [RunStatus.RUNNING]. Blocks are walked in order: a time block ends after exactly its duration, a
 *   distance block at the moment its metres are reached, no matter how often (or rarely) the engine is called.
 * - **Distance.** Computed from watts by a [DistanceMeter] (never the machine's distance), so it is the same on every device and matches the split.
 * - **Smoothing.** Status decisions use the mean of the samples that fall within the last [EngineConfig.smoothingMs] (default 4 s; the WaterRower reports
 *   at about 0.85 Hz, so that is 3 to 4 values). The split is not smoothed itself: it is derived from the smoothed power
 *   (Concept2 formula), the same for every device. Missing values are ignored; no value in the window = [TargetStatus.NO_DATA].
 * - **Hysteresis.** Entering the range happens exactly at the bound, leaving it requires the smoothed value to be more than the metric's hysteresis
 *   beyond the bound. A value hovering at the edge therefore does not flicker, while a real deviation is reported within a few seconds.
 * - **Rest blocks.** In a [BlockKind.REST] block the clock never auto-pauses: the rest counts down whatever the rower does. When the rest ends, the
 *   auto-pause grace period starts at that moment (not at the last stroke during the rest).
 * - **Auto-pause.** Activity = the stroke counter increases (or, for devices without a counter, power above 0). After
 *   [EngineConfig.autoPauseMs] without activity the clocks stop at exactly that moment (so the idle time counts, never more), and they resume with
 *   the next stroke. With [EngineConfig.waitForFirstStroke] the clock only starts at the first stroke.
 * - **Time on target.** Per block the engine measures how long the target was in range; the status at the previous sample is held until the next one.
 */
class WorkoutEngine(
    val workout: Workout,
    private val config: EngineConfig = EngineConfig(),
) {
    /** Planned (time blocks) or estimated (distance blocks) length of each block. */
    private val plannedMs = LongArray(workout.blocks.size) { workout.blocks[it].durationSec * 1000L }

    private var blockIndex = 0
    private var blockElapsedMs = 0L
    private var blockMetres = 0.0

    private var status = RunStatus.WAITING
    private var elapsedMs = 0L
    private var lastAdvanceMs = 0L
    private var lastActivityMs = Long.MIN_VALUE
    private var lastStrokeCount: Int? = null
    private var lastTimeMs = Long.MIN_VALUE
    private var started = false

    private val power = Window()
    private val fresh = StrokeFreshness(config.staleMs)
    private val spm = Window()
    private val hr = Window()
    private val meter = DistanceMeter(config.staleMs)

    init {
        applyStale(workout.blocks.first())
    }

    private fun applyStale(block: Block) {
        val ms = config.staleMsFor?.invoke(block) ?: return
        fresh.staleMs = ms
        meter.holdMs = ms
    }

    private var targetStatus = TargetStatus.NO_DATA
    private var spmStatus = TargetStatus.NO_DATA
    private var statusBlock = -1

    private val measuredMs = LongArray(workout.blocks.size)
    private val inRangeMs = LongArray(workout.blocks.size)
    private val spentMs = LongArray(workout.blocks.size)
    private val metres = DoubleArray(workout.blocks.size)
    private val missedMs = LongArray(workout.blocks.size)
    private var missing = false

    // ---- the power that stands in for a heart rate target
    private enum class Source { PLANNED, STAND_IN_EARLY, STAND_IN_LOCKED }

    private var source = Source.PLANNED
    private var lastHrAt = Long.MIN_VALUE
    private var hrStreakSince = Long.MIN_VALUE
    private val underStandInMs = LongArray(workout.blocks.size)

    /** Starts the engine at [nowMs]. Without [EngineConfig.waitForFirstStroke] the clock runs immediately. */
    fun start(nowMs: Long): WorkoutState {
        if (!started) {
            started = true
            lastTimeMs = nowMs
            lastAdvanceMs = nowMs
            lastActivityMs = nowMs
            if (config.paced || !config.waitForFirstStroke) status = RunStatus.RUNNING
        }
        return state()
    }

    /**
     * Starts a paced workout that began [goneMs] ago without this phone: the clock and the blocks are where they are now, but what went by counts
     * for nothing, neither as time on a block nor as time off target. [BlockResult.missedMs] says how much of each block that was.
     */
    fun startLate(goneMs: Long): WorkoutState {
        check(config.paced) { "only a paced workout goes on without its rower" }
        if (!started) {
            start(0)
            missing = true
            advanceTo(goneMs)
            missing = false
            lastTimeMs = goneMs
            lastActivityMs = goneMs
        }
        return state()
    }

    /** Feeds one sample and returns the new state. Samples must come in time order. */
    fun onSample(raw: WorkoutSample): WorkoutState {
        if (!started) start(raw.timeMs)
        if (status == RunStatus.FINISHED) return state()
        // 1. Advance the clock up to this sample (may auto-pause or finish on the way).
        advanceTo(raw.timeMs)
        // 2. Take in the values (power and stroke rate the machine only repeats after the last stroke are left out).
        val s = fresh.clean(raw)
        s.powerW?.let { power.add(s.timeMs, it) }
        s.spm?.let { spm.add(s.timeMs, it) }
        s.heartRate?.let { hr.add(s.timeMs, it) }
        s.heartRate?.takeIf { it > 0 }?.let {
            if (lastHrAt == Long.MIN_VALUE || s.timeMs - lastHrAt > HR_GAP_MS) hrStreakSince = s.timeMs
            lastHrAt = s.timeMs
        }
        s.powerW?.let { meter.hold(s.timeMs, it) }
        // 3. Activity: resume or start.
        if (isActivity(s)) {
            lastActivityMs = s.timeMs
            if (status == RunStatus.WAITING || status == RunStatus.PAUSED) {
                status = RunStatus.RUNNING
                lastAdvanceMs = s.timeMs
            }
        }
        s.strokeCount?.let { lastStrokeCount = it }
        lastTimeMs = s.timeMs
        updateStatuses(s.timeMs)
        return state()
    }

    /** Advances the engine without a sample (e.g. once per second from the UI), so pauses and block changes are noticed when no data arrives. */
    fun tick(nowMs: Long): WorkoutState {
        if (!started) start(nowMs)
        if (status != RunStatus.FINISHED) {
            advanceTo(nowMs)
            lastTimeMs = maxOf(lastTimeMs, nowMs)
            updateStatuses(nowMs)
        }
        return state()
    }

    private fun isActivity(s: WorkoutSample): Boolean {
        val count = s.strokeCount
        return if (count != null) {
            val prev = lastStrokeCount
            // the first counter value is only the initial state; a reset (lower value) counts as activity too
            prev != null && count != prev
        } else {
            (s.powerW ?: 0.0) > 0.0
        }
    }

    private fun advanceTo(nowMs: Long) {
        while (status == RunStatus.RUNNING && lastAdvanceMs < nowMs) {
            val block = workout.blocks[blockIndex]
            val target = block.distanceM
            val blockEndsAt = if (target == null) {
                lastAdvanceMs + (plannedMs[blockIndex] - blockElapsedMs)
            } else {
                meter.timeToCover(target - blockMetres, lastAdvanceMs, fresh.freshUntilMs) ?: nowMs
            }
            val segEnd = minOf(nowMs, blockEndsAt)
            if (!config.paced && !block.kind.neverAutoPauses()) {
                // rest keeps counting down whatever the rower does, and so does the all-out test block (the 20-minute test must not stop its clock); everything else pauses without activity
                val pauseAt = maxOf(lastActivityMs + config.autoPauseMs, lastAdvanceMs)
                if (pauseAt < segEnd) {
                    credit(lastAdvanceMs, pauseAt)
                    lastAdvanceMs = pauseAt
                    status = RunStatus.PAUSED
                    break
                }
            }
            credit(lastAdvanceMs, segEnd)
            lastAdvanceMs = segEnd
            val done = if (target == null) blockElapsedMs >= plannedMs[blockIndex] else blockMetres >= target - DISTANCE_TOLERANCE_M
            if (done) {
                // when the rest ends, the auto-pause grace starts from that moment, not from the last stroke
                if (block.kind.neverAutoPauses()) lastActivityMs = maxOf(lastActivityMs, segEnd)
                if (blockIndex == workout.blocks.lastIndex) {
                    status = RunStatus.FINISHED
                } else {
                    blockIndex++
                    applyStale(workout.blocks[blockIndex])
                    blockElapsedMs = 0
                    blockMetres = 0.0
                }
            }
        }
    }

    /** Adds the wall time from [from] to [to] to the workout clock and to the current block, with the metres rowed in it. */
    private fun credit(from: Long, to: Long) {
        if (to <= from) return
        val part = to - from
        val i = blockIndex
        if (missing) {
            missedMs[i] += part
            blockElapsedMs += part
            elapsedMs += part
            return
        }
        // rest has a light target for the gauge only: it never counts in the time on target
        if (workout.blocks[i].target != null && workout.blocks[i].kind != BlockKind.REST) {
            measuredMs[i] += part
            // without a status for this block yet the time counts as measured, not in range
            if (i == statusBlock && targetStatus == TargetStatus.IN_RANGE) inRangeMs[i] += part
            if (i == statusBlock && source != Source.PLANNED && standInOf(workout.blocks[i]) != null) underStandInMs[i] += part
        }
        val m = meter.metres(from, to, fresh.freshUntilMs)
        metres[i] += m
        blockMetres += m
        spentMs[i] += part
        blockElapsedMs += part
        elapsedMs += part
    }

    private fun updateStatuses(nowMs: Long) {
        val i = blockIndex
        val block = workout.blocks[i]
        if (i != statusBlock) {
            // New block: the old status belongs to the previous target, so start from scratch.
            statusBlock = i
            targetStatus = TargetStatus.NO_DATA
            spmStatus = TargetStatus.NO_DATA
            // each heart rate block decides again: no heart rate in the last 15 s at its start is a stand-in until heart rate is there for good
            source = if (standInOf(block) != null && !heartRateSeen(nowMs, START_LOOKBACK_MS)) Source.STAND_IN_EARLY else Source.PLANNED
        } else {
            decideSource(block, nowMs)
        }
        val target = effectiveTarget(block)
        if (target != null) {
            val (lo, hi, h) = targetParams(target)
            targetStatus = decide(targetStatus, smoothed(target.metric, nowMs), lo, hi, h, target.metric == TargetMetric.SPLIT)
            // below the light target of a rest is never wrong: standing still is fine
            if (block.kind == BlockKind.REST && targetStatus == TargetStatus.TOO_LOW) targetStatus = TargetStatus.IN_RANGE
        }
        val range = block.spmRange
        if (range != null) {
            spmStatus = decide(spmStatus, smoothed(null, nowMs), range.first.toDouble(), range.last.toDouble(), config.spmHysteresis, false)
        }
    }

    /** The stand-in power of a heart rate block when the switch is on; null for any other block. */
    private fun standInOf(block: Block): Target.Power? = if (config.heartRateStandIn && block.target is Target.HeartRate) block.heartRateStandIn else null

    private fun heartRateSeen(now: Long, withinMs: Long): Boolean = lastHrAt != Long.MIN_VALUE && now - lastHrAt < withinMs

    /**
     * During a heart rate block: heart rate that drops out for 15 s switches to the stand-in for the rest of the block. A stand-in chosen because there was
     * no heart rate yet may go back to heart rate once it has been there for 5 s, but only in the first minute of the block.
     */
    private fun decideSource(block: Block, now: Long) {
        if (standInOf(block) == null) return
        when (source) {
            Source.PLANNED -> if (!heartRateSeen(now, DROPOUT_MS)) source = Source.STAND_IN_LOCKED
            Source.STAND_IN_EARLY -> when {
                blockElapsedMs > EARLY_WINDOW_MS -> source = Source.STAND_IN_LOCKED
                heartRateSeen(now, HR_GAP_MS) && now - hrStreakSince >= HR_PRESENT_MS -> source = Source.PLANNED
            }
            Source.STAND_IN_LOCKED -> Unit
        }
    }

    /** What the block is held against now: the stand-in when that is what it came to, else its own target. */
    private fun effectiveTarget(block: Block): Target? = if (source != Source.PLANNED) standInOf(block) ?: block.target else block.target

    private data class Params(val lo: Double, val hi: Double, val hysteresis: Double)

    private fun targetParams(t: Target): Params = when (t) {
        is Target.Power -> Params(t.minW.toDouble(), t.maxW.toDouble(), config.powerHysteresisW)
        is Target.HeartRate -> Params(t.minBpm.toDouble(), t.maxBpm.toDouble(), config.heartRateHysteresisBpm)
        is Target.Split -> Params(t.fastestSec.toDouble(), t.slowestSec.toDouble(), config.splitHysteresisSec)
        is Target.StrokeRate -> Params(t.minSpm.toDouble(), t.maxSpm.toDouble(), config.strokeRateTargetHysteresis)
    }

    /** Smoothed power; null while the machine only repeats a stale value. */
    private fun smoothedPower(now: Long): Double? = if (fresh.isStale(now)) null else power.mean(now, config.smoothingMs)

    private fun smoothedSpm(now: Long): Double? = if (fresh.isStale(now)) null else spm.mean(now, config.smoothingMs)

    /** The split is always derived from the smoothed power (never the mean of per-sample splits, never the machine's own split). */
    private fun smoothedSplit(now: Long): Double? = Pace.splitFromWatts(smoothedPower(now))

    /** Smoothed value of a metric; null = the stroke rate (it has no [TargetMetric]). */
    private fun smoothed(metric: TargetMetric?, now: Long): Double? = when (metric) {
        TargetMetric.POWER -> smoothedPower(now)
        TargetMetric.HEART_RATE -> hr.mean(now, config.smoothingMs)
        TargetMetric.SPLIT -> smoothedSplit(now)
        TargetMetric.STROKE_RATE, null -> smoothedSpm(now)
    }

    /**
     * Status with hysteresis on the raw numeric value. [inverted] flips the effort direction (split: a bigger number is easier).
     * Entering the range is immediate at the bound; leaving requires going more than [h] beyond it.
     */
    private fun decide(current: TargetStatus, value: Double?, lo: Double, hi: Double, h: Double, inverted: Boolean): TargetStatus {
        if (value == null) return TargetStatus.NO_DATA
        val below = value < lo
        val above = value > hi
        val raw = when {
            below -> if (inverted) TargetStatus.TOO_HIGH else TargetStatus.TOO_LOW
            above -> if (inverted) TargetStatus.TOO_LOW else TargetStatus.TOO_HIGH
            else -> TargetStatus.IN_RANGE
        }
        if (current == TargetStatus.IN_RANGE && raw != TargetStatus.IN_RANGE) {
            val beyond = if (below) lo - value else value - hi
            if (beyond <= h) return TargetStatus.IN_RANGE
        }
        return raw
    }

    private fun targetState(metric: TargetMetric?, value: Double?, lo: Double, hi: Double, status: TargetStatus, inverted: Boolean): TargetState {
        val raw = when {
            value == null -> 0.0
            value < lo -> value - lo
            value > hi -> value - hi
            else -> 0.0
        }
        // The status (with hysteresis) decides whether we report a deviation: inside the hysteresis band we are still "in range".
        val rawReported = if (status == TargetStatus.IN_RANGE || status == TargetStatus.NO_DATA) 0.0 else raw
        val effort = if (inverted) -rawReported else rawReported
        return TargetState(metric, value, lo, hi, status, effort, rawReported)
    }

    /**
     * Time left in the current block: exact for a time block. For a distance block an estimate: from the average speed in this block once there is
     * enough of it (steady, unlike the live value), before that from the planned estimate.
     */
    private fun blockRemainingMs(): Long {
        val block = workout.blocks[blockIndex]
        val target = block.distanceM ?: return plannedMs[blockIndex] - blockElapsedMs
        val left = (target - blockMetres).coerceAtLeast(0.0)
        val speed = if (blockElapsedMs >= ESTIMATE_AFTER_MS && blockMetres > 0.0) blockMetres / (blockElapsedMs / 1000.0)
        else target / (plannedMs[blockIndex] / 1000.0)
        return (left / speed * 1000.0).toLong()
    }

    private fun state(): WorkoutState {
        val i = blockIndex
        val block = workout.blocks[i]
        val finished = status == RunStatus.FINISHED
        val blockRemaining = if (finished) 0 else blockRemainingMs()
        val laterMs = (i + 1 until workout.blocks.size).sumOf { plannedMs[it] }
        val totalRemaining = if (finished) 0 else blockRemaining + laterMs
        val now = lastTimeMs
        val live = LiveValues(
            powerW = smoothedPower(now),
            splitSec = smoothedSplit(now),
            spm = smoothedSpm(now),
            heartRate = hr.mean(now, config.smoothingMs),
            distanceM = if (meter.hasData) metres.sum() else null,
        )
        val t = if (i == statusBlock) effectiveTarget(block) else block.target
        val targetState = t?.let {
            val p = targetParams(it)
            targetState(it.metric, smoothed(it.metric, now), p.lo, p.hi, if (i == statusBlock) targetStatus else TargetStatus.NO_DATA, it.metric == TargetMetric.SPLIT)
        }
        val spmState = block.spmRange?.let {
            targetState(null, live.spm, it.first.toDouble(), it.last.toDouble(), if (i == statusBlock) spmStatus else TargetStatus.NO_DATA, false)
        }
        return WorkoutState(
            status = status,
            blockIndex = i,
            block = if (t != block.target) block.copy(target = t) else block,
            nextBlock = workout.blocks.getOrNull(i + 1)?.let { next ->
                // not known yet which target will apply: what the state is at this moment
                val standIn = standInOf(next)
                if (standIn != null && !heartRateSeen(now, START_LOOKBACK_MS)) next.copy(target = standIn) else next
            },
            blockElapsedMs = blockElapsedMs,
            blockRemainingMs = blockRemaining,
            totalElapsedMs = elapsedMs,
            totalRemainingMs = totalRemaining,
            totalDurationMs = elapsedMs + totalRemaining,
            live = live,
            target = targetState,
            spm = spmState,
            hrZone = live.heartRate?.let { config.zones.zoneOf(it) },
            blockResults = workout.blocks.indices.map { BlockResult(it, measuredMs[it], inRangeMs[it], spentMs[it], metres[it], missedMs[it], underStandInMs[it], standInOf(workout.blocks[it]).takeIf { _ -> underStandInMs[it] > 0 }) },
            blockDistanceM = block.distanceM?.let { blockMetres },
            blockTargetM = block.distanceM,
            totalEstimated = !finished && (i until workout.blocks.size).any { workout.blocks[it].distanceM != null },
            onStandIn = i == statusBlock && source != Source.PLANNED && standInOf(block) != null,
        )
    }

    private companion object {
        /** A distance block counts as done when less than this is left (rounding of the last millisecond). */
        const val DISTANCE_TOLERANCE_M = 0.001

        /** After this long in a distance block the estimate of the time left uses the rower's own average speed. */
        const val ESTIMATE_AFTER_MS = 20_000L

        /** Heart rate seen within this long before a block starts: the block starts on heart rate. */
        const val START_LOOKBACK_MS = 15_000L

        /** Heart rate gone for this long inside a block: the stand-in for the rest of the block. */
        const val DROPOUT_MS = 15_000L

        /** A stand-in chosen at the start may go back to heart rate during this part of the block (block clock)... */
        const val EARLY_WINDOW_MS = 60_000L

        /** ...once heart rate has been there for this long without a gap longer than [HR_GAP_MS]. */
        const val HR_PRESENT_MS = 5_000L
        const val HR_GAP_MS = 3_000L
    }

    /** Samples of one metric within the smoothing window. */
    private class Window {
        private val times = ArrayList<Long>()
        private val values = ArrayList<Double>()

        fun add(t: Long, v: Double) {
            times.add(t)
            values.add(v)
            // keep memory bounded: the largest window we ever ask for is far below 60 s
            while (times.size > 1 && t - times[0] > 60_000) {
                times.removeAt(0)
                values.removeAt(0)
            }
        }

        /** Mean of the values with time in (now - windowMs, now]; null if there are none. */
        fun mean(now: Long, windowMs: Long): Double? {
            var sum = 0.0
            var n = 0
            for (k in times.indices.reversed()) {
                if (now - times[k] >= windowMs) break
                sum += values[k]
                n++
            }
            return if (n == 0) null else sum / n
        }
    }
}

/** Rest and the all-out test block keep their clock running when the rower stops (no auto-pause). */
private fun BlockKind.neverAutoPauses(): Boolean = this == BlockKind.REST || this == BlockKind.TEST
