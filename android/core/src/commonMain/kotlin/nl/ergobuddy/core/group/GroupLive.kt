package nl.ergobuddy.core.group

/** A player of a live game as last heard. [value] and [score] mean what the game says ([GroupMessage.Live]). */
data class LivePlayer(
    val id: MemberId,
    val value: Int,
    val score: Int,
    val out: Boolean,
    val final: Boolean,
    /** Left, or not heard from for so long that nothing is expected of them for now. */
    val gone: Boolean,
    /** 0 or 1 once the starter said so (Touwtrekken); null otherwise. */
    val team: Int?,
)

/** A decision all phones share: [value] and [target] mean what the game says ([GroupMessage.Verdict]). */
data class LiveVerdict(val step: Int, val value: Int, val target: MemberId?)

/**
 * The group part of a game that is shown while it goes on (Touwtrekken, Schatduiken, Bergop, Commando, Afvalrace). The game says what the own
 * figures are ([report], as often as it likes: at most one a second goes out, a change of [LivePlayer.out] or the last figures at once) and what it
 * decided ([decide]); this keeps everybody's. The teams are the starter's ([assign]) and stay when the game is played once more.
 */
class GroupLive(private val session: GroupSession, val game: Game.Live) : GameLayer {
    init {
        require(session.workout == game.plan) { "The session is not one of this game" }
        session.layer = this
    }

    private val last = HashMap<MemberId, GroupMessage.Live>()
    private val decided = HashMap<Int, GroupMessage.Verdict>()
    private val teams = HashMap<MemberId, GroupMessage.Team>()

    private class Figures(val value: Int, val score: Int, val out: Boolean, val final: Boolean)

    private var waiting: Figures? = null
    private var sentAtMs: Long? = null
    private val toDecide = LinkedHashMap<Int, LiveVerdict>()

    /** The own figures now; what the game may not say of a player is left out. After [final] nothing changes any more. */
    fun report(value: Int, score: Int = 0, out: Boolean = false, final: Boolean = false) {
        if (waiting?.final == true || last[session.self]?.final == true) return
        val (v, s) = game.allowed(value, score)
        waiting = Figures(v, s, out, final)
    }

    /**
     * What this phone worked out for [step]. Only the referee's counts (the starter, or their stand-in once they are gone): on every other phone
     * this does nothing, and the decision arrives. So call it on every phone, and show what [verdicts] says.
     */
    fun decide(step: Int, value: Int, nowMs: Long, target: MemberId? = null) {
        if (step !in 0 until GroupConfig.MAX_STEPS || step in decided || !session.isReferee(nowMs)) return
        toDecide[step] = LiveVerdict(step, value.coerceIn(0, GroupConfig.MAX_VERDICT_VALUE), target)
    }

    /** Starter only: [member] is in [team] (0 or 1); what has to be sent. Before the start as well. */
    fun assign(member: MemberId, team: Int, nowMs: Long): List<GroupMessage> {
        if (team !in 0..1 || teams[member]?.team == team) return emptyList()
        val message = session.directed(nowMs) { GroupMessage.Team(it, member, team) } as GroupMessage.Team? ?: return emptyList()
        teams[member] = message
        return listOf(message)
    }

    override fun due(nowMs: Long, seq: () -> Long): List<GroupMessage> {
        if (session.isLate(session.self)) return emptyList()
        val out = ArrayList<GroupMessage>()
        waiting?.let { figures ->
            val before = last[session.self]
            val atOnce = figures.final || figures.out != (before?.out ?: false)
            val wait = sentAtMs?.let { nowMs - it < GroupConfig.LIVE_EVERY_MS } == true
            val same = before != null && before.value == figures.value && before.score == figures.score &&
                before.out == figures.out && before.final == figures.final
            if (same) waiting = null
            else if (atOnce || !wait) {
                val message = GroupMessage.Live(seq(), figures.value, figures.score, figures.out, figures.final)
                last[session.self] = message
                sentAtMs = nowMs
                waiting = null
                out += message
            }
        }
        for (verdict in toDecide.values) {
            if (verdict.step in decided) continue
            val message = GroupMessage.Verdict(seq(), verdict.step, verdict.value, verdict.target)
            decided[verdict.step] = message
            out += message
        }
        toDecide.clear()
        return out
    }

    override fun again(): List<GroupMessage> =
        listOfNotNull(last[session.self]) + teams.values.filter { session.self == session.starter } + decided.values.sortedBy { it.step }

    override fun take(from: MemberId, message: GroupMessage): Boolean = when (message) {
        is GroupMessage.Live -> {
            val known = last[from]
            if (known != null && (message.seq <= known.seq || known.final && !message.final)) false
            else {
                last[from] = message
                true
            }
        }
        // the relay passes on only the first decision of a step: what comes in replaces what this phone thought itself
        is GroupMessage.Verdict -> {
            decided[message.step] = message
            true
        }
        is GroupMessage.Team -> {
            if ((teams[message.target]?.seq ?: 0) < message.seq) teams[message.target] = message
            true
        }
        else -> false
    }

    override fun reset() {
        last.clear()
        decided.clear()
        toDecide.clear()
        waiting = null
        sentAtMs = null
    }

    override fun forget(member: MemberId) {
        last -= member
        teams -= member
    }

    /** Everybody who plays, in the order of joining; who sent nothing yet stands at zero. */
    fun players(nowMs: Long): List<LivePlayer> = session.players(nowMs).map { player ->
        val figures = last[player.id]
        LivePlayer(
            player.id, figures?.value ?: 0, figures?.score ?: 0, figures?.out == true, figures?.final == true,
            session.isOut(player, nowMs), teams[player.id]?.team,
        )
    }

    /** The team of [member], also before the start. */
    fun teamOf(member: MemberId): Int? = teams[member]?.team

    val verdicts: List<LiveVerdict> get() = decided.values.sortedBy { it.step }.map { LiveVerdict(it.step, it.value, it.target) }
}
