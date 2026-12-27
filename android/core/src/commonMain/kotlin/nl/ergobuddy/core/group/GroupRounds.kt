package nl.ergobuddy.core.group

/** One rower's place in one round; [points] null = no score (the next round began without it). */
data class RoundScore(val id: MemberId, val place: Int, val points: Int?, val streak: Int)

/** One rower's place over all rounds; [missed] = rounds that are over without a score of theirs. */
data class TotalScore(val id: MemberId, val place: Int, val points: Int, val missed: Int)

/**
 * Slingshot and Bingo as a group. The round engine says what the own figures are ([report]); this sends them and keeps everybody's.
 *
 * A round that is over counts as its final says, sent once right after the round (and again after a lost connection). Without it when the next round
 * begins it counts 0 and shows as no score, until it does arrive. Only while a round goes on do running points count (Bingo; Slingshot never sends
 * them). So every phone adds up what was sent, the own included.
 */
class GroupRounds(private val session: GroupSession, val game: Game.InRounds) : GameLayer {
    init {
        require(session.workout == game.plan) { "The session is not one of this game" }
        session.layer = this
    }

    private data class Figures(val points: Int, val streak: Int, val over: Boolean)

    private val scores = HashMap<MemberId, HashMap<Int, GroupMessage.Round>>()
    /** Own figures not sent yet. */
    private val waiting = LinkedHashMap<Int, Figures>()
    private var liveSentAtMs: Long? = null

    /**
     * The own figures of [round] (0-based); call whenever they change, and with [over] when the round is over. What the machine reports after that no
     * longer counts.
     */
    fun report(round: Int, points: Int, streak: Int, over: Boolean) {
        if (round !in 0 until game.rounds) return
        if (waiting[round]?.over == true || scores[session.self]?.get(round)?.final == true) return
        val run = if (game.live) streak.coerceIn(0, GroupConfig.MAX_STREAK) else 0
        waiting[round] = Figures(points.coerceIn(0, GroupConfig.MAX_POINTS), run, over)
    }

    override fun due(nowMs: Long, seq: () -> Long): List<GroupMessage> {
        if (session.isLate(session.self)) return emptyList()
        val out = ArrayList<GroupMessage>()
        val each = waiting.iterator()
        while (each.hasNext()) {
            val (round, figures) = each.next()
            val before = scores[session.self]?.get(round)
            if (!figures.over) {
                val wait = liveSentAtMs?.let { nowMs - it < LIVE_EVERY_MS } == true
                if (!game.live || wait || before != null && before.points == figures.points && before.streak == figures.streak) continue
                liveSentAtMs = nowMs
            }
            out += GroupMessage.Round(seq(), round, figures.points, figures.streak, figures.over).also { keep(session.self, it) }
            each.remove()
        }
        return out
    }

    override fun again(seq: () -> Long): List<GroupMessage> =
        scores[session.self]?.values?.sortedBy { it.round }?.map { it.copy(seq = seq()) }.orEmpty()

    override fun take(from: MemberId, message: GroupMessage): Boolean = message is GroupMessage.Round && keep(from, message)

    private fun keep(from: MemberId, message: GroupMessage.Round): Boolean {
        if (message.round >= game.rounds || !game.live && !message.final) return false
        val rounds = scores.getOrPut(from) { HashMap() }
        val known = rounds[message.round]
        if (known != null && (message.seq <= known.seq || known.final && !message.final)) return false
        rounds[message.round] = message
        return true
    }

    override fun forget(member: MemberId) {
        scores -= member
    }

    /** What was sent, to keep for [restore] when the app is closed during the game. */
    val sent: List<GroupMessage.Round> get() = scores[session.self]?.values?.sortedBy { it.round }.orEmpty()

    fun restore(messages: List<GroupMessage.Round>) = messages.forEach { keep(session.self, it) }

    /** Milliseconds since the shared start; null before there is one. */
    private fun position(nowMs: Long): Long? = session.startAtMs?.let { nowMs - it }

    /** The round that is being rowed or was just rowed (during the rest after it); null before the start. */
    fun currentRound(nowMs: Long): Int? {
        val at = position(nowMs)?.takeIf { it >= 0 } ?: return null
        return (at / game.periodMs).toInt().coerceAtMost(game.rounds - 1)
    }

    /** Whether [round] is settled: the next one has begun (the last: shortly after the end), or the starter ended the game. */
    private fun closed(round: Int, nowMs: Long): Boolean {
        val at = position(nowMs) ?: return false
        if (session.phase(nowMs) == GroupPhase.FINISHED && nowMs >= session.endAtMs + LAST_ROUND_WAIT_MS) return true
        return if (round < game.rounds - 1) at >= (round + 1) * game.periodMs else at >= game.plan.totalMs + LAST_ROUND_WAIT_MS
    }

    private fun pointsOf(member: MemberId, round: Int, nowMs: Long): Int? {
        val score = scores[member]?.get(round) ?: return null
        return score.points.takeIf { score.final || !closed(round, nowMs) && round == currentRound(nowMs) }
    }

    /** The standing of one round, by points. Equal points share the place (1, 2, 2, 4); within it, who joined first stands first. */
    fun roundStanding(round: Int, nowMs: Long): List<RoundScore> {
        val sorted = session.players(nowMs)
            .map { it to pointsOf(it.id, round, nowMs) }
            .sortedWith(compareByDescending<Pair<Member, Int?>> { it.second ?: -1 }.thenBy { it.first.joinedAtMs }.thenBy { it.first.id.value })
        return sorted.map { (player, points) ->
            val place = 1 + sorted.count { (it.second ?: -1) > (points ?: -1) }
            RoundScore(player.id, place, points, scores[player.id]?.get(round)?.streak.takeIf { points != null } ?: 0)
        }
    }

    /** The standing over all rounds so far; equal totals share the place as in [roundStanding]. */
    fun totalStanding(nowMs: Long): List<TotalScore> {
        val sorted = session.players(nowMs).map { player ->
            val rounds = (0 until game.rounds).map { pointsOf(player.id, it, nowMs) to it }
            Triple(player, rounds.sumOf { it.first ?: 0 }, rounds.count { it.first == null && closed(it.second, nowMs) })
        }
            .sortedWith(compareByDescending<Triple<Member, Int, Int>> { it.second }.thenBy { it.first.joinedAtMs }.thenBy { it.first.id.value })
        return sorted.map { (player, points, missed) -> TotalScore(player.id, 1 + sorted.count { it.second > points }, points, missed) }
    }

    /** The game is over and nothing more is expected: of everybody every round, or they stopped. */
    fun isFinal(nowMs: Long): Boolean {
        if (session.phase(nowMs) != GroupPhase.FINISHED) return false
        return session.players(nowMs).all { player ->
            session.isOut(player, nowMs) || (0 until game.rounds).all { scores[player.id]?.get(it)?.final == true }
        }
    }

    private companion object {
        const val LIVE_EVERY_MS = 1_000L
        const val LAST_ROUND_WAIT_MS = 3_000L
    }
}
