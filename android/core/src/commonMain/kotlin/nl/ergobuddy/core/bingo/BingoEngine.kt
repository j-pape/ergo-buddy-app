package nl.ergobuddy.core.bingo

import nl.ergobuddy.core.group.BingoDraw
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.abs
import kotlin.math.floor

/** The rules of Bingo (docs/games.md). The schedule is the one of the group game (`Game.Bingo`), so solo and group never differ. */
class BingoConfig(val level: BingoLevel) {
    private val game = Game.Bingo(level)
    val rounds: Int get() = game.rounds
    val roundMs: Long get() = game.roundMs
    val restMs: Long get() = game.restMs
    val cycleMs: Long get() = game.periodMs

    companion object {
        /** "Iets" more or less force up to this many seconds off the split, "veel" from one more. */
        const val SPLIT_SMALL_S = 3

        /** "Iets" faster or slower up to this many strokes off the rate, "veel" from one more. */
        const val RATE_SMALL = 2
    }
}

enum class BingoPhase { WAITING, ROUND, REST, FINISHED }

/**
 * How the last judged stroke was off the target, in the words of the screen. [force] is +1 = more force (the split was too slow), -1 = less force, 0 = right;
 * [rate] is +1 = faster strokes (the rate was too low), -1 = calmer, 0 = right. [forceBig] and [rateBig] say "veel" instead of "iets".
 */
data class BingoMiss(val force: Int, val forceBig: Boolean, val rate: Int, val rateBig: Boolean)

/** One judged stroke: what was rowed and whether it hit. */
data class BingoStroke(val timeMs: Long, val splitSec: Int?, val spm: Int?, val hit: Boolean, val miss: BingoMiss?)

/** The score of a finished round. [streakBest] is the longest run of hits. */
data class BingoRound(val round: Int, val points: Int, val strokes: Int, val hits: Int, val streakBest: Int, val interrupted: Boolean)

/** One attempt at a game: the targets of the five rounds and what was scored in the rounds that were rowed. */
data class BingoAttempt(val level: BingoLevel, val targets: List<BingoTarget>, val rounds: List<BingoRound>, val demo: Boolean = false) {
    val points: Int get() = rounds.sumOf { it.points }
    val hits: Int get() = rounds.sumOf { it.hits }
    val strokes: Int get() = rounds.sumOf { it.strokes }
    val complete: Boolean get() = rounds.size == BingoDraw.ROUNDS
    val interrupted: Boolean get() = rounds.any { it.interrupted }
}

/** Everything the Bingo screens show, at one moment. */
data class BingoState(
    val phase: BingoPhase,
    /** 1-based; 0 before the start. While resting it is the round that just ended. */
    val round: Int,
    val msInPhase: Long,
    val msLeftInPhase: Long,
    /** The target of the round that is on, or of the next one while resting (null after the last round and before the start: see the first target). */
    val target: BingoTarget?,
    val points: Int,
    val streak: Int,
    val hits: Int,
    val strokes: Int,
    val lastStroke: BingoStroke?,
    val splitSec: Int?,
    val spm: Int?,
    val heartRate: Int?,
    val interrupted: Boolean,
    val finished: List<BingoRound>,
)

data class BingoUpdate(val state: BingoState, val judged: List<BingoStroke>, val roundsEnded: List<BingoRound>)

/**
 * The round engine of Bingo: 5 rounds of 120 s with 30 s rest, a target per round (split in whole seconds and stroke rate in whole strokes, from
 * [BingoDraw]). A stroke counts when the stroke counter of the device goes up; it is a bingo when the split as the app shows it (from the power, whole
 * seconds) and the rate (whole strokes) are exactly the target. The n-th bingo in a row gives n points; any other judged stroke ends the row. A stroke that
 * cannot be judged (the counter jumped by more than one, or there is no power or rate) ends the row as well. Strokes in a rest do not count.
 */
class BingoEngine(
    val level: BingoLevel,
    val targets: List<BingoTarget>,
    private val ghost: BingoAttempt? = null,
    /** The group layer: `report(round (0-based), points, streak, over)`. */
    private val report: ((round: Int, points: Int, streak: Int, over: Boolean) -> Unit)? = null,
) {
    private val config = BingoConfig(level)
    private var startMs: Long? = null
    private var stopped = false

    private val ended = ArrayList<BingoRound>()
    private var current = -1
    private var points = 0
    private var streak = 0
    private var bestStreak = 0
    private var hits = 0
    private var strokes = 0
    private var interrupted = false
    private var lastSampleInRound = 0L
    private var lastStroke: BingoStroke? = null

    private val feed = nl.ergobuddy.core.workout.StrokeFeed()
    private var lastCount: Int? = null
    private var splitSec: Int? = null
    private var spm: Int? = null
    private var heartRate: Int? = null

    init { require(targets.size == config.rounds) { "a game has ${config.rounds} targets" } }

    fun start(timeMs: Long) {
        check(startMs == null) { "started twice" }
        startMs = timeMs
    }

    private fun roundStart(i: Int) = startMs!! + i * config.cycleMs
    private fun roundEnd(i: Int) = roundStart(i) + config.roundMs

    private fun advance(timeMs: Long): List<BingoRound> {
        val start = startMs ?: return emptyList()
        if (timeMs < start || stopped) return emptyList()
        val out = ArrayList<BingoRound>()
        while (true) {
            if (current >= 0) {
                if (timeMs >= roundEnd(current)) out += finishRound() else break
            }
            val next = ended.size
            if (next >= config.rounds || timeMs < roundStart(next)) break
            current = next
            points = 0; streak = 0; bestStreak = 0; hits = 0; strokes = 0; interrupted = false; lastStroke = null
            lastSampleInRound = roundStart(next)
            report?.invoke(next, 0, 0, false)
        }
        return out
    }

    private fun finishRound(): BingoRound {
        if (roundEnd(current) - lastSampleInRound >= SILENCE_MS) interrupted = true
        val score = BingoRound(current + 1, points, strokes, hits, bestStreak, interrupted)
        ended += score
        report?.invoke(current, points, streak, true)
        current = -1
        return score
    }

    /** Feeds a sample; returns the strokes it judged and the rounds that ended up to its time. */
    fun onSample(sample: WorkoutSample): BingoUpdate {
        val ends = advance(sample.timeMs).toMutableList()
        sample.heartRate?.let { heartRate = it.toInt() }
        val split = sample.powerW?.let { Pace.splitSec(it) }
        splitSec = split
        spm = sample.spm?.let { whole(it) }
        val judged = ArrayList<BingoStroke>(1)
        val count = sample.strokeCount
        val step = feed.onSample(sample)
        val previous0 = lastCount
        if (current >= 0 && !stopped) {
            if (sample.timeMs - lastSampleInRound >= SILENCE_MS) interrupted = true
            lastSampleInRound = sample.timeMs
            val previous = lastCount
            if (count != null && previous != null && count > previous) {
                // a stroke whose power the machine does not know yet (its first strokes, and again after a rest) is no hit and no miss: it is not judged
                val unknown = step.strokes.any { it.estimated }
                // the stroke rate of the machine is made from the time since the stroke before: after a rest (or a restart) the first ones are nonsense (46, 41 or 1 a minute)
                val rateKnown = plausibleRate(sample.timeMs)
                if (count - previous == 1) { if (!unknown && rateKnown) judged += judge(sample, split, spm) else strokes++ } else { strokes += count - previous; breakRow() }
            }
        }
        if (count != null && previous0 != null && count > previous0) lastStrokeMs = sample.timeMs
        // the counter went back: the machine restarted, what it counts from now has no stroke before it
        if (count != null && previous0 != null && count < previous0) lastStrokeMs = null
        if (count != null) lastCount = count
        return BingoUpdate(state(sample.timeMs), judged, ends)
    }

    private var lastStrokeMs: Long? = null

    /**
     * The stroke rate of a machine is made from the time since the stroke before: the first stroke of a machine, and the one after a long pause or a restart (the RP3
     * gave 46, 41 and 1 a minute there), carry a rate that is nonsense. Such a stroke is not judged; the one after it has a stroke 12 s or less before it.
     */
    private fun plausibleRate(timeMs: Long): Boolean {
        val before = lastStrokeMs ?: return false
        return timeMs - before <= MAX_STROKE_GAP_MS
    }

    private fun breakRow() { if (streak != 0) { streak = 0; reportNow() } }

    private fun judge(sample: WorkoutSample, split: Int?, rate: Int?): BingoStroke {
        val target = targets[current]
        strokes++
        val hit = split != null && rate != null && split == target.splitSec && rate == target.spm
        val miss = if (hit || split == null || rate == null) null else missOf(split, rate, target)
        if (hit) { hits++; streak++; points += streak; if (streak > bestStreak) bestStreak = streak } else streak = 0
        val stroke = BingoStroke(sample.timeMs, split, rate, hit, miss)
        lastStroke = stroke
        reportNow()
        return stroke
    }

    private fun reportNow() { report?.invoke(current, points, streak, false) }

    /** Moves the clock without a sample (a tick of the screen). */
    fun tick(timeMs: Long): BingoUpdate {
        val ends = advance(timeMs)
        return BingoUpdate(state(timeMs), emptyList(), ends)
    }

    /** Stops the game now; a round that is on counts with what it has (never a record). */
    fun stop(timeMs: Long) {
        if (stopped) return
        advance(timeMs)
        if (current >= 0) { interrupted = true; finishRound() }
        stopped = true
    }

    fun attempt(demo: Boolean = false) = BingoAttempt(level, targets, ended.toList(), demo)

    fun state(timeMs: Long): BingoState {
        val start = startMs
        val phase: BingoPhase; val round: Int; val inPhase: Long; val left: Long
        if (start == null || timeMs < start) {
            phase = BingoPhase.WAITING; round = 0; inPhase = 0; left = 0
        } else if (stopped || ended.size >= config.rounds && current < 0) {
            phase = BingoPhase.FINISHED; round = ended.size; inPhase = 0; left = 0
        } else if (current >= 0) {
            phase = BingoPhase.ROUND; round = current + 1; inPhase = timeMs - roundStart(current); left = roundEnd(current) - timeMs
        } else {
            phase = BingoPhase.REST; round = ended.size; inPhase = timeMs - roundEnd(ended.size - 1); left = roundStart(ended.size) - timeMs
        }
        val target = when (phase) {
            BingoPhase.WAITING -> targets.first()
            BingoPhase.ROUND -> targets[round - 1]
            BingoPhase.REST -> targets.getOrNull(round)
            BingoPhase.FINISHED -> null
        }
        val on = phase == BingoPhase.ROUND
        return BingoState(
            phase, round, inPhase.coerceAtLeast(0), left.coerceAtLeast(0), target, if (on) points else 0, if (on) streak else 0, if (on) hits else 0, if (on) strokes else 0,
            if (on) lastStroke else null, splitSec, spm, heartRate, interrupted && on, ended.toList(),
        )
    }

    /** The own previous attempt, for the words "vorige keer" (points of the same round). */
    fun previousRoundPoints(round: Int): Int? = ghost?.rounds?.getOrNull(round - 1)?.points

    private fun whole(v: Double) = floor(v + 0.5).toInt()

    companion object {
        const val SILENCE_MS = 5_000L
        const val MAX_STROKE_GAP_MS = 12_000L

        /** How a stroke was off the target; for a stroke that is not a bingo. */
        fun missOf(split: Int, rate: Int, target: BingoTarget): BingoMiss {
            val ds = split - target.splitSec
            val dr = rate - target.spm
            return BingoMiss(
                force = ds.compareTo(0), forceBig = abs(ds) > BingoConfig.SPLIT_SMALL_S,
                rate = (-dr).compareTo(0), rateBig = abs(dr) > BingoConfig.RATE_SMALL,
            )
        }

        /** The targets of a solo game: any seed of the rower's own. */
        fun soloTargets(level: BingoLevel, seedMs: Long): List<BingoTarget> = BingoDraw.targets(level, "solo", 0, seedMs)
    }
}

/** Which attempt counts as the previous one and as a record, per level. */
object BingoRecords {
    fun countsAsRecord(a: BingoAttempt) = a.complete && !a.interrupted && !a.demo
    fun isPreviousAttempt(a: BingoAttempt) = a.complete && !a.demo
}
