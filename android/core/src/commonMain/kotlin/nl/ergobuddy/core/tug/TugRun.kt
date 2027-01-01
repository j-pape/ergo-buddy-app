package nl.ergobuddy.core.tug

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.game.StopRule
import nl.ergobuddy.core.voice.TugCue
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.math.roundToInt

/** Who pulls in a match: the other rowers of the group, or the team of the app. The teams are 0 and 1; [own] is this phone's. */
interface TugTeams {
    val own: Int

    /** The rounds decided so far, in order. */
    val results: List<TugResult>

    /** The effort of team 0 and team 1 now, each the average of its rowers in percent of their own FTP; [mine] is this rower's; [advantage] is how far this rower's team is ahead on the rope, -1 to 1. */
    fun efforts(elapsedMs: Long, mine: Double, advantage: Double): Pair<Double, Double>

    /** This phone's rope says [round] is decided. */
    fun propose(round: Int, result: TugResult)
}

/** One rower against the team of the app. */
class SoloTugTeams(val level: () -> TugLevel) : TugTeams {
    override val own = 0
    private val decided = ArrayList<TugResult>()
    override val results: List<TugResult> get() = decided
    override fun efforts(elapsedMs: Long, mine: Double, advantage: Double) = mine to level().effortAt(elapsedMs, advantage)
    override fun propose(round: Int, result: TugResult) {
        if (round == decided.size) decided += result
    }
}

/** Everything a screen shows of a match at one moment; [advantage] is the rope from this rower's side, -1 to 1. */
data class TugView(
    val state: TugState,
    val advantage: Double,
    val word: TugLead.Word,
    val ownEffort: Int,
    val ownWins: Int,
    val otherWins: Int,
    /** While a round has begun but the rope does not move yet ("neem de spanning op"): how long that still takes; 0 otherwise. The same on every phone. */
    val warmLeftMs: Long = 0,
)

/** The engine of a match of Touwtrekken for the shared game frame, alone and in a group. */
class TugRun(private val teams: TugTeams) : GameRun {
    private val rope = TugRope()
    private val stop = StopRule()
    private val lead = TugLead()
    private var lastMs = 0L
    private var round = -1
    private var pulledMs = 0L
    private var effortSum = 0.0
    private var teamSum = 0.0
    private val solo = teams is SoloTugTeams
    private val lines = ArrayList<TugCue>()
    private var saidPull = -1
    private var saidTen = -1
    private var saidRounds = 0
    private var saidEnd = false
    private var saidWord = TugLead.Word.LEVEL
    private var saidWordAt = 0L

    override fun spoken(voice: VoiceTemplates): List<Utterance> = if (lines.isEmpty()) emptyList() else lines.map(voice::tug).also { lines.clear() }

    private fun say(cue: TugCue) { lines += cue }

    private fun coach(elapsedMs: Long, view: TugView) {
        val state = view.state
        if (state.pulling) {
            if (saidPull != state.round && view.warmLeftMs == 0L) { saidPull = state.round; saidWord = TugLead.Word.LEVEL; say(TugCue.PULL) }
            if (saidTen != state.round && state.leftMs in 1..10_000) { saidTen = state.round; say(TugCue.TEN_SECONDS) }
            if (view.word != saidWord && (view.word == TugLead.Word.AHEAD || view.word == TugLead.Word.BEHIND) && elapsedMs - saidWordAt >= WORDS_EVERY_MS) {
                saidWord = view.word
                saidWordAt = elapsedMs
                val ahead = view.word == TugLead.Word.AHEAD
                say(if (solo) { if (ahead) TugCue.SOLO_AHEAD else TugCue.SOLO_BEHIND } else { if (ahead) TugCue.TEAM_AHEAD else TugCue.TEAM_BEHIND })
            }
        }
        val rounds = view.ownWins + view.otherWins
        if (state.over && !saidEnd) {
            saidEnd = true
            saidRounds = rounds
            val won = view.ownWins > view.otherWins
            say(if (won) { if (solo) TugCue.SOLO_WON else TugCue.TEAM_WON } else TugCue.TEAM_LOST)
        } else if (rounds > saidRounds) {
            val won = teams.results[rounds - 1].winner == teams.own
            saidRounds = rounds
            say(if (won) TugCue.ROUND_WON else TugCue.ROUND_LOST)
        }
    }

    var view = TugView(TugMatch.state(emptyList(), 0), 0.0, TugLead.Word.LEVEL, 0, 0, 0)
        private set

    /** The average effort while pulling, in percent; what a group hears at the end. */
    val averageEffort: Int get() = if (pulledMs == 0L) 0 else (effortSum / pulledMs).roundToInt()
    private val teamAverage: Int get() = if (pulledMs == 0L) 0 else (teamSum / pulledMs).roundToInt()

    override val durationMs: Long = TugRules.MAX_ROUNDS * (TugRules.MAX_SECONDS * 1000L + TugRules.PAUSE_MS)
    override val over: Boolean get() = view.state.over

    /** The time left of the round that is being pulled; none between the rounds (the card with the clock is there) and after the match. */
    override fun timeLeftMs(elapsedMs: Long): Long? = if (view.state.pulling) view.state.leftMs else null
    override val endHoldMs: Long = 4_000

    override fun update(elapsedMs: Long, effort: Effort) {
        val step = (elapsedMs - lastMs).coerceIn(0, 1_000)
        lastMs = elapsedMs
        val state = TugMatch.state(teams.results, elapsedMs)
        stop.follow(elapsedMs, effort)
        // a rower who stops counts less and less ([StopRule]) and in the end 0 for his part of the team
        val mine = stop.percent(elapsedMs, effort)
        // a new round, or the first tick of it: the rope starts in the middle
        if (state.pulling && state.round != round) {
            round = state.round
            rope.reset()
            lead.reset()
        }
        if (state.pulling) {
            val ahead = if (teams.own == 0) rope.position else -rope.position
            val (first, second) = teams.efforts(elapsedMs, mine, ahead)
            // the effort of a rower still has to build up from the rest of the pause (it is smoothed over the strokes): for the first [TugRules.WARM_MS] of a
            // round the rope stands still. It is the same time on every phone, counted from the start of the round that all phones derive from the decisions.
            val ms = minOf(step, state.sinceMs, (state.sinceMs - TugRules.WARM_MS).coerceAtLeast(0))
            rope.advance(ms, first, second)
            pulledMs += ms
            effortSum += mine * ms
            teamSum += (if (teams.own == 0) first else second) * ms
            rope.decision(state.sinceMs)?.let { teams.propose(state.round, it) }
        }
        val after = TugMatch.state(teams.results, elapsedMs)
        // once a round is decided the rope is where the winner pulled it
        val position = if (!after.pulling && teams.results.size > after.round) if (teams.results[after.round].winner == 0) 1.0 else -1.0 else rope.position
        val advantage = if (teams.own == 0) position else -position
        view = TugView(
            after, advantage, lead.update(elapsedMs, advantage), mine.roundToInt(), after.wins[teams.own], after.wins[1 - teams.own],
            if (after.pulling) (TugRules.WARM_MS - after.sinceMs).coerceAtLeast(0) else 0,
        )
        coach(elapsedMs, view)
    }

    /** The score is the number of rounds won; a match stopped early keeps what was won. */
    override fun outcome(complete: Boolean) = GameOutcome(
        view.ownWins, complete, RULES,
        buildJsonObject {
            put("won", view.ownWins > view.otherWins)
            put("lost", view.otherWins)
            put("effort", averageEffort)
            put("teamEffort", teamAverage)
        },
    )

    /** The simulated rower gives a fair fight: a little above the level of the team of the app (105 percent in a group). */
    override fun demoEffortPercent(elapsedMs: Long): Double = (teams as? SoloTugTeams)?.let { it.level().percent + 4.0 } ?: 105.0

    private companion object {
        const val RULES = 1
        const val WORDS_EVERY_MS = 10_000L
    }
}
