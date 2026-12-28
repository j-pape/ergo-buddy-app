package nl.ergobuddy.core.command

import nl.ergobuddy.core.workout.WorkoutSample

/** What the rower normally does: the stroke rate (per minute) and the power (watts) per stroke, the median of the last strokes before an order. */
data class CommandBaseline(val rate: Double, val powerW: Double, val rateSpread: Double = 0.0, val powerSpread: Double = 0.0)

/**
 * How far from the normal level counts. Doing an order with "Commando" is right early (a modest change); being fooled by one without it only when it is clear. Neither is
 * narrower than what the rower's own spread asks ([CommandEngine.K_DO] and [CommandEngine.K_FOOL] times it): a child rows with a spread of 15 to 20 % from stroke to stroke.
 * Power is a share of the normal power, the rate is in strokes per minute.
 */
class CommandBands(base: CommandBaseline, strokes: Int = 1) {
    // the mean of [strokes] strokes spreads 1/sqrt(strokes) of the spread of one; the normal level it is compared with is itself the median of a few strokes and has an error
    private val k = kotlin.math.sqrt(1.0 / strokes.coerceAtLeast(1) + 1.0 / CommandEngine.BASELINE_STROKES)
    val doRate = maxOf(CommandEngine.DO_RATE, CommandEngine.K_DO * base.rateSpread * k)
    val doPower = maxOf(CommandEngine.DO_POWER, CommandEngine.K_DO * base.powerSpread * k)
    val doFull = maxOf(CommandEngine.DO_FULL, CommandEngine.K_DO * base.powerSpread * k)
    val foolRate = maxOf(CommandEngine.FOOL_RATE, CommandEngine.K_FOOL * base.rateSpread * k)
    val foolPower = maxOf(CommandEngine.FOOL_POWER, CommandEngine.K_FOOL * base.powerSpread * k)
    val foolFull = maxOf(CommandEngine.FOOL_FULL, CommandEngine.K_FOOL * base.powerSpread * k)
    val holdRate = maxOf(CommandEngine.HOLD_RATE, CommandEngine.K_FOOL * base.rateSpread * k)
    val holdPower = maxOf(CommandEngine.HOLD_POWER, CommandEngine.K_FOOL * base.powerSpread * k)
}

/** One stroke as the game sees it. [rate] comes from the time between strokes (see [CommandEngine.RATE_SPAN]); null while there are not enough strokes in a row. */
data class CommandStroke(val timeMs: Long, val powerW: Double?, val rate: Double?)

enum class CommandPhase {
    /** Before the first stroke. */
    WAITING,

    /** Rowing on while the normal level is measured. */
    MEASURING,

    /** The level is known; the next order may be given ([CommandEngine.issueNext]). */
    READY,

    /** An order is on: the strokes after it are watched. */
    ORDER,

    /** Out, or stopped. */
    OVER,
}

/** How an order ended. [FOLLOWED] "Goed zo!", [IGNORED] "Goed gehoord!", [FOOLED] "Gefopt!" (done without commando), [MISSED] not done in time, or stopped when that was not the order. */
enum class CommandOutcome(val good: Boolean) { FOLLOWED(true), IGNORED(true), FOOLED(false), MISSED(false) }

/** The verdict on one call, with what it was measured against and the strokes that were judged (for the result and the picture after it). */
data class CommandJudgment(
    val call: CommandCall,
    val outcome: CommandOutcome,
    val atMs: Long,
    val baseline: CommandBaseline,
    val strokes: List<CommandStroke>,
    /** The lives left after this verdict (a mistake costs one). */
    val livesLeft: Int = CommandEngine.LIVES,
    /** The rower is out: the last life is gone. */
    val out: Boolean = !outcome.good,
)

data class CommandState(
    val phase: CommandPhase,
    /** The call that is on, or null. */
    val call: CommandCall?,
    /** The strokes still to row in the window of the call (the one to think included while it is not rowed yet); 0 without a call. */
    val strokesLeft: Int,
    val rate: Double?,
    val powerW: Double?,
    /** The normal level the call is measured against; known from the moment the call is given. */
    val baseline: CommandBaseline?,
    /** Calls done right so far. */
    val good: Int,
    /** The verdict on the last call, for the reaction; null before the first. */
    val last: CommandJudgment?,
    val out: Boolean,
    /** The strokes that were judged so far for the call that is on (the one to think about not included). */
    val strokesUsed: Int = 0,
    /** The number of strokes the call that is on allows to react in; 0 without a call. */
    val strokesAllowed: Int = 0,
    /** The lives that are left. */
    val lives: Int = CommandEngine.LIVES,
)

/** What one sample or tick did. [judgment] is set when a call ended. */
data class CommandUpdate(val state: CommandState, val judgment: CommandJudgment?)

/**
 * The game Commando, per rower (the series is the same for a group, the judging is each phone's own and only "still in" or "out" is shared).
 *
 * Strokes are the unit: the stroke rate comes from the time between strokes (not from the machine's own figure, which many machines show late) and the
 * power is the one of the stroke. After an order the first stroke is for thinking and does not count; then the window of [CommandSeries.windowStrokes]
 * strokes follows. With commando the order has to be done: the criterion has to hold in two strokes in a row (from the sixth call: in the last stroke).
 * Without commando it must not be done: two strokes in a row that meet the criterion put the rower out.
 */
class CommandEngine(private val series: CommandSeriesSource, private val previous: CommandBaseline? = null, private val startLives: Int = LIVES) {
    private val strokes = ArrayList<CommandStroke>()
    private val clean = ArrayList<CommandStroke>()
    private var lastCount: Int? = null
    private var lastStrokeMs: Long? = null
    private var firstSampleMs: Long? = null
    private var broken = 0
    private var phase = CommandPhase.WAITING
    private var good = 0
    private var lives = startLives
    private var strokeNo = 0
    private var last: CommandJudgment? = null
    private var restStrokes = 0
    private var nextIndex = 1
    private var run: Run? = null
    private var rate: Double? = null
    private var power: Double? = null

    private class Run(val call: CommandCall, val atMs: Long, val baseline: CommandBaseline, val window: Int) {
        var thought = false
        var thinkStrokeMs: Long? = null
        val judged = ArrayList<CommandStroke>()
        val ok = ArrayList<Boolean>()
        var strokesAfterThink = 0
    }

    /** The next call, once the level is known and enough strokes were rowed on after the last one; null otherwise. */
    fun nextCall(): CommandCall? = if (phase == CommandPhase.READY) series.call(nextIndex) else null

    /** Gives the next order at [timeMs] (the moment it is shown and spoken), if it may be given. */
    fun issueNext(timeMs: Long): CommandCall? {
        if (phase != CommandPhase.READY) return null
        val base = baseline() ?: return null
        val call = series.call(nextIndex)
        run = Run(call, timeMs, base, CommandSeries.windowStrokes(call.index, call.order))
        phase = CommandPhase.ORDER
        return call
    }

    fun onSample(sample: WorkoutSample): CommandUpdate {
        if (firstSampleMs == null) firstSampleMs = sample.timeMs
        var judgment: CommandJudgment? = null
        val count = sample.strokeCount
        val previous = lastCount
        if (count != null && previous != null && count > previous && phase != CommandPhase.OVER) {
            if (count - previous == 1) judgment = onStroke(sample.timeMs, sample.powerW) else onBrokenStrokes(sample.timeMs)
        }
        if (count != null) lastCount = count
        if (phase == CommandPhase.WAITING && count != null) phase = CommandPhase.MEASURING
        return CommandUpdate(state(), judgment ?: checkTime(sample.timeMs))
    }

    /** Moves the clock without a sample (a tick of the screen). */
    fun tick(timeMs: Long): CommandUpdate = CommandUpdate(state(), checkTime(timeMs))

    /** Ends the game now. */
    fun stop() { phase = CommandPhase.OVER }

    private fun onBrokenStrokes(timeMs: Long) {
        // the counter jumped by more than one: a stroke was missed (a packet got lost), so what follows has no clean interval for a while
        broken = RATE_SPAN + 1
        lastStrokeMs = timeMs
        rate = null
    }

    private fun onStroke(timeMs: Long, powerW: Double?): CommandJudgment? {
        val rateNow = if (broken > 0) null else estimateRate(timeMs)
        if (broken > 0) broken--
        val stroke = CommandStroke(timeMs, powerW, rateNow)
        strokes += stroke
        lastStrokeMs = timeMs
        rate = rateNow
        power = powerW
        val r = run
        if (r != null) return onStrokeInOrder(r, stroke)
        strokeNo++
        if (phase == CommandPhase.MEASURING || phase == CommandPhase.READY) {
            restStrokes++
            // the first strokes of a machine (their power is not known yet) and the first stroke after an order (still in the order) are not the normal level
            if (stroke.rate != null && stroke.powerW != null && strokeNo > sessionSkip && restStrokes > POST_SKIP) clean += stroke
            if (clean.size >= minBaseline && restStrokes >= requiredRest()) phase = CommandPhase.READY
        }
        return null
    }

    // a second game ("Nog een keer!") starts from the level of the game before: the machine is warm and the level is known, so it needs fewer strokes
    private val sessionSkip = if (previous != null) 0 else SESSION_SKIP
    private val minBaseline = if (previous != null) MIN_BASELINE_AGAIN else MIN_BASELINE_STROKES

    private fun requiredRest(): Int = if (nextIndex == 1) (if (previous != null) FIRST_ORDER_AGAIN else FIRST_ORDER_AFTER_STROKES) else series.restStrokes(nextIndex)

    /** The stroke rate at the latest stroke: strokes per minute over the last [RATE_SPAN] intervals; null without that many strokes in a row. */
    private fun estimateRate(timeMs: Long): Double? {
        if (strokes.size < RATE_SPAN) return null
        val from = strokes[strokes.size - RATE_SPAN].timeMs
        val span = timeMs - from
        // a long gap in the span (the first strokes after a rest, a restarted machine) is no rate: the rower was not rowing
        return if (span in 1..MAX_RATE_SPAN_MS) 60_000.0 * RATE_SPAN / span else null
    }

    private fun baseline(): CommandBaseline? {
        val recent = clean.takeLast(BASELINE_STROKES)
        if (recent.size < minBaseline) return null
        var rates = recent.mapNotNull { it.rate }
        var powers = recent.mapNotNull { it.powerW }
        if (rates.size < minBaseline || powers.size < minBaseline) return null
        // few strokes of this game: the level of the game before counts with them, unless this rower is clearly somewhere else (somebody else on the machine)
        val before = previous
        if (before != null && recent.size < BASELINE_STROKES) {
            val near = kotlin.math.abs(median(powers) - before.powerW) <= 0.3 * before.powerW
            if (near) {
                val fill = BASELINE_STROKES - recent.size
                rates = rates + List(fill) { before.rate }
                powers = powers + List(fill) { before.powerW }
            }
        }
        val mr = median(rates)
        val mp = median(powers)
        // the own spread: 1.48 times the median absolute deviation, as a share of the normal power for the power
        val rs = 1.4826 * median(rates.map { kotlin.math.abs(it - mr) })
        val ps = if (mp > 0.0) 1.4826 * median(powers.map { kotlin.math.abs(it - mp) }) / mp else 0.0
        return CommandBaseline(mr, mp, rs, ps)
    }

    // ---- judging

    private fun onStrokeInOrder(r: Run, stroke: CommandStroke): CommandJudgment? {
        val call = r.call
        if (!r.thought) {
            r.thought = true
            r.thinkStrokeMs = stroke.timeMs
            return null
        }
        r.strokesAfterThink++
        r.judged += stroke
        if (call.order == CommandOrder.STOP) {
            // a stroke after the one to think about: the rower did not stop (a stop that was long enough has been judged by the clock already)
            return finish(r, CommandOutcome.MISSED, stroke.timeMs)
        }
        if (call.order == CommandOrder.HOLD) {
            // held is judged over the whole window: its mean rate (from the time over all its strokes, so that a machine that reports once a second averages
            // out) and its mean power; one stroke that is a little off is not holding it any less
            if (r.judged.size < r.window) return null
            val from = r.thinkStrokeMs ?: r.atMs
            val rate = 60_000.0 * r.window / (stroke.timeMs - from).coerceAtLeast(1)
            val power = r.judged.mapNotNull { it.powerW }.let { if (it.isEmpty()) null else it.average() }
            val bands = CommandBands(r.baseline)
            // held when nothing changes clearly: the mean rate and the mean power over the window stay in the wide band around the normal level
            val held = power != null && rate in (r.baseline.rate - bands.holdRate)..(r.baseline.rate + bands.holdRate) &&
                power in (r.baseline.powerW * (1 - bands.holdPower))..(r.baseline.powerW * (1 + bands.holdPower))
            return finish(r, if (held) CommandOutcome.FOLLOWED else CommandOutcome.MISSED, stroke.timeMs)
        }
        // the rate is judged over the whole window: the strokes since the one to think about over the time they took (a machine that reports once a second averages out)
        val k0 = r.judged.size
        val think = r.thinkStrokeMs
        val windowRate = if (k0 >= 2 && think != null && stroke.timeMs > think) 60_000.0 * k0 / (stroke.timeMs - think) else stroke.rate
        val ok = meets(call.order, stroke.copy(rate = windowRate), r.baseline, fooled = !call.withCommand)
        r.ok += ok
        val twoInARow = r.ok.size >= 2 && r.ok[r.ok.size - 1] && r.ok[r.ok.size - 2]
        val k = r.judged.size
        val windowDone = k >= r.window
        // one stroke of a child or a WaterRower says little (the spread from stroke to stroke is 15 to 20 %): the mean of the strokes of the order says more
        val mean = meanOf(r.judged).copy(rate = windowRate)
        return if (call.withCommand) {
            val meanOk = k >= 2 && meets(call.order, mean, r.baseline, fooled = false, strokes = k)
            when {
                twoInARow || meanOk -> finish(r, CommandOutcome.FOLLOWED, stroke.timeMs)
                // with a window of two the last stroke counts (a good stroke is enough)
                windowDone -> finish(r, if (r.window <= 2 && r.ok.last()) CommandOutcome.FOLLOWED else CommandOutcome.MISSED, stroke.timeMs)
                else -> null
            }
        } else {
            // being fooled only at the end of the window and on the mean: with one life a verdict has to be sure, and every extra look at noisy strokes is another chance to be wrong
            when {
                windowDone -> finish(r, if (k >= 2 && meets(call.order, mean, r.baseline, fooled = true, strokes = k)) CommandOutcome.FOOLED else CommandOutcome.IGNORED, stroke.timeMs)
                else -> null
            }
        }
    }

    private fun meanOf(list: List<CommandStroke>): CommandStroke {
        val powers = list.mapNotNull { it.powerW }
        val rates = list.mapNotNull { it.rate }
        return CommandStroke(list.last().timeMs, if (powers.isEmpty()) null else powers.average(), if (rates.isEmpty()) null else rates.average())
    }

    /** The clock decides what strokes cannot: a stop that was long enough, a window that does not end, a rower who stopped when they should not. */
    private fun checkTime(now: Long): CommandJudgment? {
        val r = run ?: return null
        if (phase != CommandPhase.ORDER) return null
        val call = r.call
        val quietSince = maxOf(lastStrokeMs ?: r.atMs, r.atMs)
        if (call.order == CommandOrder.STOP) {
            // the stroke to think about is allowed; no further stroke for 3 s is a stop
            if (r.strokesAfterThink == 0 && now - quietSince >= STOP_QUIET_MS) return finish(r, CommandOutcome.FOLLOWED, now)
        } else if (now - quietSince >= NO_STROKES_MS) {
            // stopped rowing when that was not the order: wrong, with or without commando
            return finish(r, CommandOutcome.MISSED, now)
        }
        if (now - r.atMs >= SAFETY_NET_MS) return finish(r, if (call.withCommand) CommandOutcome.MISSED else CommandOutcome.IGNORED, now)
        return null
    }

    private fun finish(r: Run, outcome: CommandOutcome, atMs: Long): CommandJudgment {
        if (!outcome.good) lives--
        val out = lives <= 0
        val judgment = CommandJudgment(r.call, outcome, atMs, r.baseline, r.judged.toList(), lives.coerceAtLeast(0), out)
        last = judgment
        run = null
        restStrokes = 0
        nextIndex = r.call.index + 1
        if (outcome.good) good++
        // a mistake costs a life; the game goes on with the next order after the usual strokes at the normal level, and ends with the last life
        phase = if (out) CommandPhase.OVER else CommandPhase.MEASURING
        return judgment
    }

    fun state(): CommandState {
        val r = run
        return CommandState(
            phase, r?.call, r?.let { (if (it.thought) 0 else 1) + (it.window - it.strokesAfterThink).coerceAtLeast(0) } ?: 0, rate, power, r?.baseline, good, last,
            phase == CommandPhase.OVER && last?.out == true, r?.judged?.size ?: 0, r?.window ?: 0, lives.coerceAtLeast(0),
        )
    }

    companion object {
        /** The stroke rate is the mean of the last this many intervals (a machine that reports every second gives a stroke a second's uncertainty, which one interval cannot average out). */
        const val RATE_SPAN = 2
        /** Two strokes further apart than this (12 s, 10 strokes a minute) give no stroke rate. */
        const val MAX_RATE_SPAN_MS = 12_000L
        const val BASELINE_STROKES = 10
        const val MIN_BASELINE_STROKES = 5
        const val FIRST_ORDER_AFTER_STROKES = 8
        const val FIRST_ORDER_AGAIN = 4
        const val MIN_BASELINE_AGAIN = 3
        const val STOP_QUIET_MS = 3_000L
        const val NO_STROKES_MS = 8_000L
        const val SAFETY_NET_MS = 20_000L

        /** Three lives: a mistake (fooled, or an order with "Commando" not done) costs one; the game ends with the third. */
        const val LIVES = 1

        /** The game ends here for whoever still has a life: they have made it. */
        const val MAX_ORDERS = 40

        /** The strokes of a machine at the start (their power is not known yet) and the first one after an order do not count in the normal level. */
        const val SESSION_SKIP = 3
        const val POST_SKIP = 1

        /** Doing an order with "Commando" is right from this far: strokes per minute, and a share of the normal power ("Vol kracht" more). */
        const val DO_RATE = 1.0
        const val DO_POWER = 0.08
        const val DO_FULL = 0.12

        /** Being fooled, by doing an order without "Commando", only from this far (two strokes in a row): clear, not a matter of noise. */
        const val FOOL_RATE = 5.5
        const val FOOL_POWER = 0.25
        const val FOOL_FULL = 0.35

        /** "Houd vast" is right when nothing changes clearly: the mean rate within this many strokes per minute and the mean power within this share. */
        const val HOLD_RATE = 4.0
        const val HOLD_POWER = 0.25

        /** The bands are never narrower than this many times the own spread of the rower (the median absolute deviation of the normal strokes, scaled). */
        const val K_DO = 0.5
        const val K_FOOL = 3.0

        /** Whether [stroke] meets what [order] asks against [base]: with the margins of doing it, or (for [fooled]) of being fooled by it. */
        fun meets(order: CommandOrder, stroke: CommandStroke, base: CommandBaseline, fooled: Boolean = false, strokes: Int = 1): Boolean {
            val rate = stroke.rate
            val power = stroke.powerW
            val b = CommandBands(base, strokes)
            val dr = if (fooled) b.foolRate else b.doRate
            val dp = if (fooled) b.foolPower else b.doPower
            val df = if (fooled) b.foolFull else b.doFull
            // when in doubt in favour of the player: doing counts from the edge of the band, being fooled only beyond it
            fun reaches(value: Double, edge: Double, up: Boolean) = if (up) (if (fooled) value > edge else value >= edge) else (if (fooled) value < edge else value <= edge)
            val rateUp = rate != null && reaches(rate, base.rate + dr, true)
            val powerUp = power != null && reaches(power, base.powerW * (1 + dp), true)
            return when (order) {
                CommandOrder.FASTER -> rateUp
                CommandOrder.SLOWER -> rate != null && reaches(rate, base.rate - dr, false)
                CommandOrder.STRONGER -> powerUp
                CommandOrder.SOFTER -> power != null && reaches(power, base.powerW * (1 - dp), false)
                // doing: both go the right way and one of them clearly; being fooled: both clearly
                CommandOrder.FASTER_AND_STRONGER ->
                    if (fooled) rateUp && powerUp
                    else rate != null && power != null && rate >= base.rate && power >= base.powerW && (rateUp || powerUp)
                CommandOrder.FULL_POWER -> power != null && reaches(power, base.powerW * (1 + df), true)
                CommandOrder.STOP -> false
                CommandOrder.HOLD -> false
            }
        }

        fun median(values: List<Double>): Double {
            val s = values.sorted()
            return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        }
    }
}
