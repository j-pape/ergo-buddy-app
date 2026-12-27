package nl.ergobuddy.core.group

import nl.ergobuddy.core.race.RaceEntry
import nl.ergobuddy.core.race.RaceRanking
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.race.RaceWire

/**
 * A race as a group. The own rowing comes from the race engine's track ([rowing]); this sends where the rower is (once a second, twice in the last
 * 200 m, and every finished leg) and keeps a track per rower of what was **sent**, the own included: every phone ranks the same figures, to the same
 * whole decimetres. For the live gap on screen the app may use the exact own track.
 *
 * Somebody who joined after the start is not in the race. A rower who left, or has not been heard from for 20 s, stopped with what was last sent;
 * heard again, they are back in.
 */
class GroupRace(private val session: GroupSession, val game: Game.Race) : GameLayer {
    init {
        require(session.workout == game.plan) { "The session is not one of this race" }
        session.layer = this
    }

    private val course = game.course
    private val tracks = HashMap<MemberId, RaceTrack>()
    /** The newest sequence number per rower and leg, to tell news from a repeat. */
    private val newest = HashMap<Pair<MemberId, Int>, Long>()
    /** The legs of each rower that arrived as finished. */
    private val ended = HashMap<MemberId, MutableSet<Int>>()
    private var own: RaceTrack? = null
    private val sentLegs = LinkedHashMap<Int, GroupMessage.Progress>()
    private var sentLast: GroupMessage.Progress? = null
    private var sentAtMs: Long? = null

    /** The own track of this race: the race engine's, which runs from the shared start. */
    fun rowing(track: RaceTrack) {
        require(track.course == course) { "Another course" }
        own = track
    }

    /** Where [member] is, as sent; null before anything arrived. */
    fun track(member: MemberId): RaceTrack? = tracks[member]

    override fun due(nowMs: Long, seq: () -> Long): List<GroupMessage> {
        val track = own ?: return emptyList()
        if (session.isLate(session.self)) return emptyList()
        val out = ArrayList<GroupMessage>()
        for (leg in course.legs.indices) {
            if (leg in sentLegs) continue
            val end = track.legEndMs(leg) ?: break
            out += GroupMessage.Progress(seq(), leg, course.legStart(leg + 1) * 10, end, final = true).also {
                sentLegs[leg] = it
                keep(session.self, it)
            }
        }
        val every = if (course.totalMetres - track.lastCourseMetres <= CLOSE_METRES) CLOSE_EVERY_MS else EVERY_MS
        val before = sentAtMs
        if (before != null && nowMs - before < every) return out
        latest(seq)?.let {
            sentAtMs = nowMs
            out += it
        }
        return out
    }

    /** Where the own rower is now, as it is sent; null when there is nothing to say (not off yet, or the leg is already sent as finished). */
    private fun latest(seq: () -> Long): GroupMessage.Progress? {
        val track = own ?: return null
        if (track.isFinished || track.lastElapsedMs <= 0 || session.isLate(session.self)) return null
        val leg = course.legAt(track.lastCourseMetres)
        if (leg in sentLegs) return null
        // short of the end of the leg: only a finished leg says it is there
        val dm = minOf(RaceWire.dm(track.lastCourseMetres), course.legStart(leg + 1) * 10 - 1)
        return GroupMessage.Progress(seq(), leg, dm, track.lastElapsedMs, final = false).also {
            sentLast = it
            keep(session.self, it)
        }
    }

    /**
     * Also what [GroupSession.leave] sends: a rower who stops early leaves, and the others get the last place at once, the one on the own screen.
     */
    override fun again(): List<GroupMessage> = sentLegs.values + listOfNotNull(sentLast?.takeIf { it.leg !in sentLegs })

    override fun leaving(seq: () -> Long): List<GroupMessage> {
        val now = latest(seq) ?: sentLast?.takeIf { it.leg !in sentLegs }
        return sentLegs.values + listOfNotNull(now)
    }

    override fun reset() {
        tracks.clear()
        newest.clear()
        ended.clear()
        own = null
        sentLegs.clear()
        sentLast = null
        sentAtMs = null
    }

    override fun take(from: MemberId, message: GroupMessage): Boolean = message is GroupMessage.Progress && keep(from, message)

    private fun keep(from: MemberId, message: GroupMessage.Progress): Boolean {
        val point = RaceWire.point(course, message.leg, message.distanceDm, message.elapsedMs) ?: return false
        tracks.getOrPut(from) { RaceTrack(course) }.add(point)
        if (message.final) ended.getOrPut(from) { HashSet() } += message.leg
        val key = from to message.leg
        if (message.seq <= (newest[key] ?: 0)) return false
        newest[key] = message.seq
        return true
    }

    override fun forget(member: MemberId) {
        tracks -= member
        ended -= member
        newest.keys.removeAll { it.first == member }
    }

    /** What was sent, to keep for [restore] when the app is closed during the race. */
    val sent: List<GroupMessage.Progress> get() = sentLegs.values + listOfNotNull(sentLast)

    fun restore(messages: List<GroupMessage.Progress>) = messages.forEach {
        if (it.final) sentLegs[it.leg] = it else sentLast = it
        keep(session.self, it)
    }

    /**
     * The standing now. [RaceRanking.final] once everybody has finished (every leg of theirs arrived) or stopped; it can still change when somebody
     * comes back.
     */
    fun ranking(nowMs: Long): RaceRanking {
        val over = session.phase(nowMs) == GroupPhase.FINISHED
        val entries = session.players(nowMs).map { player ->
            RaceEntry(player.id.value, player.joinedAtMs, tracks[player.id] ?: RaceTrack(course), out = over || session.isOut(player, nowMs))
        }
        val ranking = RaceRanking.rank(entries)
        val complete = ranking.rows.all { !it.finished || ended[MemberId(it.id)]?.size == course.legs.size }
        return ranking.copy(final = ranking.final && complete)
    }

    private companion object {
        const val EVERY_MS = 1_000L
        const val CLOSE_EVERY_MS = 500L
        const val CLOSE_METRES = 200
    }
}
