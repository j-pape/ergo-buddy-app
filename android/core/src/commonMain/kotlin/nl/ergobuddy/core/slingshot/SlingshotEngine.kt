package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.workout.StrokeFeed
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.floor
import kotlin.math.min

/** The rules of Slingshot (docs/games.md). The schedule is the one of the group game (`Game.Slingshot`), so solo and group never differ. */
object SlingshotConfig {
    val ROUNDS: Int get() = Game.Slingshot.rounds
    val ROUND_MS: Long get() = Game.Slingshot.roundMs
    val REST_MS: Long get() = Game.Slingshot.restMs

    /** Time from the start of one round to the start of the next. */
    val CYCLE_MS: Long get() = Game.Slingshot.periodMs

    /** A packet credits at most this many strokes: a bigger jump of the counter is a glitch, not rowing. */
    const val MAX_STROKES_PER_PACKET = 3

    /** The jerk of a pull whose power is not known yet (the first strokes of a WaterRower): felt, but it adds nothing until there is a number. */
    const val NOMINAL_JERK_W = 100

    /** No sample for this long inside a round: the round counts in the game, but is never a record. */
    const val SILENCE_MS = 5_000L

    /** The version of these rules, stored with a game: version 1 was 10 rounds of 30 s. */
    const val RULES_VERSION = Game.Slingshot.rulesVersion

    /** Metres from the total of a round or of the game: the tenths are cut off. */
    fun metres(total: Int): Int = Game.Slingshot.metres(total)
}

enum class SlingshotPhase { WAITING, PULLING, REST, FINISHED }

/** One stroke that earned points, for the animation of the pull and for the watts of the last stroke on the screen. */
data class StrokeCredit(val timeMs: Long, val watts: Int, val counted: Boolean = true)

/** A stroke of the round that is worth another number of watts than first thought (see [StrokeFeed]): [delta] is what the round total changed by. */
data class StrokeCorrection(val timeMs: Long, val watts: Int, val delta: Int)

/** The score of one finished round: the watts of every stroke added up. */
data class RoundScore(val round: Int, val total: Int, val strokes: Int, val interrupted: Boolean) {
    val metres: Int get() = SlingshotConfig.metres(total)
}

/**
 * One attempt at a game, as kept for "your previous attempt" and "your best": the round scores and, per round, the running total at the end of every
 * second of the 30 (the ghost, shown with words only).
 */
data class SlingshotAttempt(
    val rounds: List<RoundScore>,
    val curves: List<List<Int>>,
    val demo: Boolean = false,
    /** The version of the rules it was rowed under: a game of the first rules (10 rounds) can be shown but never is a previous attempt or a record. */
    val rules: Int = SlingshotConfig.RULES_VERSION,
    /** PM5, WATERROWER or OTHER (`RaceMachine`), kept with the game so that the scoreboard can tell them apart; null for a game from before it was kept. */
    val machine: String? = null,
) {
    val total: Int get() = rounds.sumOf { it.total }

    /** The distance of the whole game: the sum of the round totals, then divided (not the sum of the round distances). */
    val metres: Int get() = SlingshotConfig.metres(total)
    val interrupted: Boolean get() = rounds.any { it.interrupted }
    val ofCurrentRules: Boolean get() = rules == SlingshotConfig.RULES_VERSION
    val complete: Boolean get() = ofCurrentRules && rounds.size == SlingshotConfig.ROUNDS

    /** The running total of [round] (1-based) at [elapsedMs] into it, between the whole seconds on a straight line (for the drawn ghost). */
    fun totalAtSmooth(round: Int, elapsedMs: Long): Double {
        val curve = curves.getOrNull(round - 1) ?: return 0.0
        val seconds = (elapsedMs / 1000).toInt().coerceIn(0, curve.size)
        val from = if (seconds <= 0) 0 else curve[seconds - 1]
        if (seconds >= curve.size) return from.toDouble()
        val frac = (elapsedMs % 1000) / 1000.0
        return from + (curve[seconds] - from) * frac
    }

    /** The running total of [round] (1-based) at [elapsedMs] into it, as it was at the last whole second; 0 in the first second. */
    fun totalAt(round: Int, elapsedMs: Long): Int {
        val curve = curves.getOrNull(round - 1) ?: return 0
        val seconds = (elapsedMs / 1000).toInt().coerceAtMost(curve.size)
        return if (seconds <= 0) 0 else curve[seconds - 1]
    }
}

/** Everything the Slingshot screens show, at one moment. [total] is internal: nothing may show it while pulling (the distance is a surprise). */
data class SlingshotState(
    val phase: SlingshotPhase,
    /** 1-based; 0 before the start. While resting it is the round that just ended. */
    val round: Int,
    val msInPhase: Long,
    val msLeftInPhase: Long,
    /** The running total of this round; for the position of the stone only. */
    val total: Int,
    val strokes: Int,
    val lastStrokeWatts: Int?,
    val spm: Int?,
    val heartRate: Int?,
    /** Against the previous attempt: true = further than last time, false = still behind, null = no previous attempt or nothing to compare yet. */
    val ahead: Boolean?,
    val interrupted: Boolean,
    val finished: List<RoundScore>,
)

/** What one sample or tick did: the strokes it credited and the rounds that ended on the way. */
data class SlingshotUpdate(val state: SlingshotState, val credits: List<StrokeCredit>, val roundsEnded: List<RoundScore>, val corrections: List<StrokeCorrection> = emptyList())

/**
 * The round engine of Slingshot: 10 rounds of 30 s with 20 s rest after each (the last one is followed by the end). Scoring is by the stroke COUNTER of the
 * device, not by events: each packet credits d x power for the d strokes the counter went up (at most 3); over a gap (d > 1) the mean of the power before and
 * after is used. A stroke counts in the round in which it is reported. Pure: the app feeds it samples and the time.
 */
class SlingshotEngine(
    private val ghost: SlingshotAttempt? = null,
    /** The group layer: `report(round (0-based), points, streak, over)`, called whenever the figures of a round change and once more when it is over. */
    private val report: ((round: Int, points: Int, streak: Int, over: Boolean) -> Unit)? = null,
) {
    private var startMs: Long? = null
    private var stopped = false

    private val ended = ArrayList<RoundScore>()
    private val curves = ArrayList<List<Int>>()

    // the round that is running (0-based index), or -1
    private var current = -1
    private var total = 0
    private var strokes = 0
    private var interrupted = false
    private var lastSampleInRound = 0L
    private var lastStrokeW: Int? = null
    private var curve = ArrayList<Int>()

    // the device
    private val feed = StrokeFeed(SlingshotConfig.MAX_STROKES_PER_PACKET)
    private var lastPower: Int? = null

    private class RoundStroke(val id: Int, val timeMs: Long, var watts: Int)
    private val roundStrokes = ArrayList<RoundStroke>()
    private var spm: Int? = null
    private var heartRate: Int? = null

    /** The first round starts at [timeMs] (after the countdown). */
    fun start(timeMs: Long) {
        check(startMs == null) { "started twice" }
        startMs = timeMs
    }

    private fun roundStart(index: Int) = startMs!! + index * SlingshotConfig.CYCLE_MS
    private fun roundEnd(index: Int) = roundStart(index) + SlingshotConfig.ROUND_MS

    /** Moves the clock to [timeMs]: closes the rounds that are over and opens the next. Returns the rounds that ended. */
    private fun advance(timeMs: Long): List<RoundScore> {
        val start = startMs ?: return emptyList()
        if (timeMs < start || stopped) return emptyList()
        val out = ArrayList<RoundScore>()
        while (true) {
            if (current >= 0) {
                fillCurve(min(timeMs, roundEnd(current)))
                if (timeMs >= roundEnd(current)) out += finishRound() else break
            }
            val next = ended.size
            if (next >= SlingshotConfig.ROUNDS || timeMs < roundStart(next)) break
            openRound(next)
        }
        return out
    }

    /** The total does not change between samples: the seconds that passed get the total of that moment. */
    private fun fillCurve(upTo: Long) {
        val begin = roundStart(current)
        while (curve.size < SlingshotConfig.ROUND_MS / 1000 && begin + (curve.size + 1) * 1000L <= upTo) curve += total
    }

    private fun openRound(index: Int) {
        current = index
        total = 0
        strokes = 0
        interrupted = false
        lastSampleInRound = roundStart(index)
        lastStrokeW = null
        curve = ArrayList()
        roundStrokes.clear()
    }

    private fun finishRound(): RoundScore {
        // a silence at the end of the round counts as well
        if (roundEnd(current) - lastSampleInRound >= SlingshotConfig.SILENCE_MS) interrupted = true
        val score = RoundScore(current + 1, total, strokes, interrupted)
        report?.invoke(current, total, 0, true)
        ended += score
        curves += curve.toList()
        current = -1
        return score
    }

    /** The mean of two powers in whole watts, halves up. */
    private fun mean(a: Int, b: Int) = (a + b + 1) / 2

    private fun whole(v: Double) = floor(v + 0.5).toInt()

    fun onSample(sample: WorkoutSample): SlingshotUpdate {
        val roundsEnded = advance(sample.timeMs)
        val credits = ArrayList<StrokeCredit>()
        val power = sample.powerW?.let(::whole)
        sample.spm?.let { spm = whole(it) }
        sample.heartRate?.let { heartRate = whole(it) }
        if (current >= 0 && !stopped) {
            if (sample.timeMs - lastSampleInRound >= SlingshotConfig.SILENCE_MS) interrupted = true
            lastSampleInRound = sample.timeMs
        }
        // the strokes come from the one place that knows the first strokes of a WaterRower have no power yet (see StrokeFeed); outside a round they are only followed
        val step = feed.onSample(sample)
        val corrected = ArrayList<StrokeCorrection>(1)
        val inRound = current >= 0 && !stopped
        for (st in step.strokes) {
            if (!inRound) continue
            val w = st.watts
            if (w == null && !st.powerField) {
                // a machine without a power field earns nothing and nothing is made up (as it always was)
                continue
            } else if (w == null) {
                // nothing known yet: the pull is felt (a nominal one) but nothing counts until there is a number
                credits += StrokeCredit(st.timeMs, SlingshotConfig.NOMINAL_JERK_W, counted = false)
                roundStrokes += RoundStroke(st.id, st.timeMs, 0)
                strokes++
            } else {
                credits += StrokeCredit(st.timeMs, w)
                roundStrokes += RoundStroke(st.id, st.timeMs, w)
                total += w
                strokes++
                lastStrokeW = w
            }
            report?.invoke(current, total, 0, false)
        }
        for (c in step.corrections) {
            if (!inRound) continue
            val rs = roundStrokes.firstOrNull { it.id == c.id } ?: continue
            val delta = c.watts - rs.watts
            if (delta == 0) continue
            rs.watts = c.watts
            total += delta
            lastStrokeW = c.watts
            // the seconds since that stroke had the old total
            val from = ((c.timeMs - roundStart(current)) / 1000).toInt().coerceIn(0, curve.size)
            for (i in from until curve.size) curve[i] += delta
            corrected += StrokeCorrection(c.timeMs, c.watts, delta)
            report?.invoke(current, total, 0, false)
        }
        if (power != null) lastPower = power
        return SlingshotUpdate(state(sample.timeMs), credits, roundsEnded, corrected)
    }

    /** Time passes without a sample (the screen asks every frame). */
    fun tick(timeMs: Long): SlingshotUpdate {
        val roundsEnded = advance(timeMs)
        return SlingshotUpdate(state(timeMs), emptyList(), roundsEnded)
    }

    /** The game is stopped before the end; what was rowed stays in [attempt] (an unfinished game never is a record). */
    fun stop(timeMs: Long) {
        advance(timeMs)
        stopped = true
    }

    /** The rounds that are over. */
    val roundScores: List<RoundScore> get() = ended.toList()

    /** The attempt so far; [complete][SlingshotAttempt.complete] only when all rounds are over. */
    fun attempt(demo: Boolean = false) = SlingshotAttempt(ended.toList(), curves.toList(), demo)

    /** The state at [timeMs]; call [tick] or [onSample] first so that the rounds up to that time are closed. */
    fun state(timeMs: Long): SlingshotState {
        val start = startMs
        val finished = ended.toList()
        if (start == null || timeMs < start) return SlingshotState(SlingshotPhase.WAITING, 0, 0, 0, 0, 0, null, spm, heartRate, null, false, finished)
        if (stopped) return SlingshotState(SlingshotPhase.FINISHED, ended.size, 0, 0, 0, 0, null, spm, heartRate, null, false, finished)
        if (current >= 0) {
            val inRound = timeMs - roundStart(current)
            val ghostTotal = ghost?.takeIf { it.rounds.size > current }?.totalAt(current + 1, inRound)
            val ahead = if (ghostTotal == null || (ghostTotal == 0 && total == 0)) null else total >= ghostTotal
            return SlingshotState(
                SlingshotPhase.PULLING, current + 1, inRound, SlingshotConfig.ROUND_MS - inRound, total, strokes, lastStrokeW, spm, heartRate, ahead, interrupted, finished,
            )
        }
        val done = ended.size
        val since = timeMs - roundEnd(done - 1)
        if (done >= SlingshotConfig.ROUNDS) return SlingshotState(SlingshotPhase.FINISHED, done, since, 0, 0, 0, null, spm, heartRate, null, false, finished)
        return SlingshotState(SlingshotPhase.REST, done, since, (SlingshotConfig.REST_MS - since).coerceAtLeast(0), 0, 0, null, spm, heartRate, null, false, finished)
    }
}

/** Which attempts count where. A game that is not complete, has a silence in it, or was rowed on the demo rower is never a record. */
object SlingshotRecords {
    fun countsAsRecord(a: SlingshotAttempt) = a.complete && !a.interrupted && !a.demo

    /** True when [attempt] beats [best] (or there is none yet) and may become the new best. */
    fun isNewBest(attempt: SlingshotAttempt, best: SlingshotAttempt?) = countsAsRecord(attempt) && (best == null || attempt.total > best.total)

    /** The previous attempt that a new one is compared with: a complete game, interrupted or not, but never one on the demo rower. */
    fun isPreviousAttempt(a: SlingshotAttempt) = a.complete && !a.demo
}
