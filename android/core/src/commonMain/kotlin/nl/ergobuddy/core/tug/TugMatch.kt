package nl.ergobuddy.core.tug

import kotlin.math.abs

/** The rules of Touwtrekken (designs/nieuwe-games/touwtrekken). */
object TugRules {
    const val ROUND_MS = 60_000L
    /** At the start of a round the rope stands still for this long, the same on every phone: the effort of the rowers has to build up first. */
    const val WARM_MS = 8_000L
    /** A tie at the end of a round: this much longer, until somebody is ahead. */
    const val EXTRA_MS = 15_000L
    const val PAUSE_MS = 20_000L
    const val WINS = 2
    const val MAX_ROUNDS = 3
    /** Rope per second per percent of difference between the two teams' effort: 10 percent decides a round in about 20 s. */
    const val SPEED = 0.005

    /** A round is never recorded as longer than this, so that it fits a decision on the wire. */
    const val MAX_SECONDS = 450

    /** A decision as one number: the winning team (0 or 1) and how long the round took. */
    fun encode(result: TugResult): Int = result.winner + 2 * result.seconds.coerceIn(0, MAX_SECONDS)
    fun decode(value: Int): TugResult = TugResult(value % 2, value / 2)
}

/** A decided round: the winning [winner] (0 or 1) after [seconds] of pulling. */
data class TugResult(val winner: Int, val seconds: Int)

/** Where a match is. [round] counts from 0; in the pause it is the round that just ended. */
data class TugState(
    val round: Int,
    val pulling: Boolean,
    val over: Boolean,
    /** Time since the round began (pulling) or since it ended (pause, over). */
    val sinceMs: Long,
    /** What is left of the pull, or of the pause before the next round. */
    val leftMs: Long,
    val wins: List<Int>,
)

/**
 * The rounds of a match from the decisions made so far: best of three, a pause between two rounds. Every phone derives the same from the same
 * [results], so the next round begins at the same moment everywhere.
 */
object TugMatch {
    fun state(results: List<TugResult>, elapsedMs: Long): TugState {
        var start = 0L
        val wins = intArrayOf(0, 0)
        for ((round, result) in results.take(TugRules.MAX_ROUNDS).withIndex()) {
            val end = start + result.seconds * 1000L
            wins[result.winner]++
            val over = wins[result.winner] >= TugRules.WINS || round == TugRules.MAX_ROUNDS - 1
            val next = end + TugRules.PAUSE_MS
            if (over || elapsedMs < next) {
                return TugState(round, false, over, (elapsedMs - end).coerceAtLeast(0), if (over) 0 else next - elapsedMs, wins.toList())
            }
            start = next
        }
        val since = (elapsedMs - start).coerceAtLeast(0)
        return TugState(results.size.coerceAtMost(TugRules.MAX_ROUNDS - 1), true, false, since, (TugRules.ROUND_MS - since).coerceAtLeast(0), wins.toList())
    }
}

/**
 * The rope of one round on this phone: [position] from -1 (team 1 has won) to 1 (team 0 has won). The effort of a team is the average of its rowers,
 * so the size of a team does not matter; a team without rowers pulls nothing.
 */
class TugRope {
    var position = 0.0
        private set

    fun reset() { position = 0.0 }

    fun advance(ms: Long, effort0: Double, effort1: Double) {
        position = (position + TugRules.SPEED * (effort0 - effort1) * ms / 1000.0).coerceIn(-1.0, 1.0)
    }

    /** The decision after [roundMs] of pulling; null while the round goes on. */
    fun decision(roundMs: Long): TugResult? {
        val over = abs(position) >= 1.0 ||
            roundMs >= TugRules.ROUND_MS && (roundMs - TugRules.ROUND_MS) % TugRules.EXTRA_MS < 1_000 && position != 0.0
        if (!over) return null
        return TugResult(if (position > 0) 0 else 1, ((roundMs + 500) / 1000).toInt().coerceAtMost(TugRules.MAX_SECONDS))
    }
}

/** Who is ahead, without flicker: the words change only when the new state has lasted a second, except "almost". */
class TugLead {
    enum class Word { LEVEL, AHEAD, BEHIND, ALMOST_WIN, ALMOST_LOSE }

    var word = Word.LEVEL
        private set
    private var wanted = Word.LEVEL
    private var wantedSince = 0L

    fun reset() { word = Word.LEVEL; wanted = Word.LEVEL; wantedSince = 0 }

    /** [advantage] of the own team, -1 to 1. */
    fun update(timeMs: Long, advantage: Double): Word {
        val size = abs(advantage)
        val almost = word == Word.ALMOST_WIN || word == Word.ALMOST_LOSE
        val next = when {
            size > ALMOST || almost && size > ALMOST_END -> if (advantage > 0) Word.ALMOST_WIN else Word.ALMOST_LOSE
            size >= AHEAD -> if (advantage > 0) Word.AHEAD else Word.BEHIND
            size < LEVEL -> Word.LEVEL
            // in between: what was said stays
            else -> when {
                word == Word.LEVEL -> Word.LEVEL
                advantage > 0 -> Word.AHEAD
                else -> Word.BEHIND
            }
        }
        if (next != wanted) { wanted = next; wantedSince = timeMs }
        if (wanted == Word.ALMOST_WIN || wanted == Word.ALMOST_LOSE || timeMs - wantedSince >= HOLD_MS) word = wanted
        return word
    }

    private companion object {
        // shares of half the rope; the design speaks of the whole length: 14, 7, 78 and 65 percent
        const val AHEAD = 0.14
        const val LEVEL = 0.07
        const val ALMOST = 0.78
        const val ALMOST_END = 0.65
        const val HOLD_MS = 1_000L
    }
}

/** The three levels of the team of the app when somebody plays alone. */
enum class TugLevel(val id: String, val percent: Int) {
    EASY("easy", 85),
    NORMAL("normal", 100),
    HARD("hard", 110);

    /** The effort of the app's team at [elapsedMs]: a small wave of 5 percent every 15 s. */
    fun effortAt(elapsedMs: Long): Double = percent + 5.0 * kotlin.math.sin(2 * kotlin.math.PI * elapsedMs / 15_000.0)
}
