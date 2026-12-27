package nl.ergobuddy.core.group

/** Where this phone is in the group. */
enum class GroupPhase {
    LOBBY,
    /** A start moment is set and not reached yet. */
    COUNTDOWN,
    RUNNING,
    /** The schedule is over, or the starter ended the group. */
    FINISHED,
    LEFT,
    REMOVED,
    /** There were already 20 others. */
    FULL,
}

enum class Connection { ONLINE, STALE, GONE }

/** Someone in the group as this phone knows them. */
data class Member(
    val id: MemberId,
    val name: String,
    val joinedAtMs: Long,
    val checks: ReadyChecks,
    val leftAtMs: Long?,
    val ackStartSeq: Long,
    val lastHeardMs: Long,
)

/**
 * The group as one phone sees it. Transport independent and without a clock of its own: every call gets the shared time, and returns the messages to
 * send. The same messages in any order, also twice, give the same state.
 *
 * Nobody depends on a live connection to keep rowing: after the start every phone follows the schedule on its own shared clock. There is no pause.
 *
 * @param starter who may direct (start, remove, end); comes from the relay when joining, not from a message
 */
/**
 * What a phone has to keep to take up its own place again after the app was closed during a group: the moment it joined, the letters it knows, what it
 * scored itself (the relay does not send a member its own scores back) and, for the starter, the start and the end it gave.
 */
data class GroupProgress(
    val joinedAtMs: Long?,
    val letters: List<GroupMessage.Letters>,
    val scores: List<GroupMessage.Score>,
    val start: GroupMessage.Start?,
    val end: GroupMessage.End?,
)

class GroupSession(
    val self: MemberId,
    val starter: MemberId,
    name: String,
    val workout: GroupWorkout,
) {
    init {
        require(workout.refusal == null) { "Not usable as a group workout: ${workout.refusal}" }
    }

    private val ownName = requireNotNull(GroupCodec.cleanName(name)) { "A name is needed" }
    private val others = HashMap<MemberId, GroupMessage.Presence>()
    private val heard = HashMap<MemberId, Long>()
    private val scores = HashMap<Pair<MemberId, Int>, GroupMessage.Score>()
    private val removed = HashSet<MemberId>()
    /** As the starter gave them out; the first one learned stays. */
    private val letters = LinkedHashMap<MemberId, GroupMessage.Letters>()
    private var startMessage: GroupMessage.Start? = null
    private var endMessage: GroupMessage.End? = null
    private val tracker = ScoreTracker(workout)
    /** The own scores of before the app was closed. */
    private val earlier = HashMap<Int, GroupMessage.Score>()
    private var earlierJoinedAtMs: Long? = null
    private var seq = 0L
    private var joinedAtMs: Long? = null
    private var leftAtMs: Long? = null
    private var checks = ReadyChecks()
    private var lastSentMs: Long? = null
    private var resendIndex = 0

    /** The game this group plays, if it plays one; set by the game itself. */
    internal var layer: GameLayer? = null

    /** The other phone has another version of the workout. */
    var workoutMismatch = false
        private set

    // ---- what the phone does itself

    /** Call after the clock is set: the join time must be shared time. */
    fun join(nowMs: Long): List<GroupMessage> {
        // whoever comes back after the app was closed joined when they first did, and is not late
        if (joinedAtMs == null || leftAtMs != null) joinedAtMs = earlierJoinedAtMs?.takeIf { joinedAtMs == null } ?: nowMs
        leftAtMs = null
        lastSentMs = nowMs
        if (self != starter) return listOf(presence(nowMs))
        give(self, ownName, nowMs)
        // all of them: after the app was started again the relay may not have every one
        return listOf(presence(nowMs)) + givenAgain(nowMs)
    }

    /** As new messages, so that a relay that lost them keeps them again. */
    private fun givenAgain(nowMs: Long): List<GroupMessage.Letters> = letters.values.map { it.copy(seq = nextSeq(nowMs)) }

    /** The starter's decision for a member who has no letters yet. */
    private fun give(member: MemberId, name: String, nowMs: Long): GroupMessage.Letters? {
        if (member in letters) return null
        val slot = (0 until GroupConfig.MAX_LETTERS).firstOrNull { free -> letters.values.none { it.slot == free } } ?: return null
        val given = GroupInitials.assign(name, slot + 1, letters.values.mapTo(HashSet()) { it.letters })
        return GroupMessage.Letters(nextSeq(nowMs), member, given, slot).also { letters[member] = it }
    }

    /** The two letters and colour of [member]; null until the starter's decision has arrived: show a neutral dot, never a guess. */
    fun lettersOf(member: MemberId): GroupMessage.Letters? = letters[member]

    fun setChecks(value: ReadyChecks, nowMs: Long): List<GroupMessage> {
        if (value == checks || joinedAtMs == null) {
            checks = value
            return emptyList()
        }
        checks = value
        return listOf(presence(nowMs))
    }

    fun leave(nowMs: Long): List<GroupMessage> {
        if (joinedAtMs == null || leftAtMs != null) return emptyList()
        leftAtMs = nowMs
        return listOf(presence(nowMs)) + ownScores(nowMs) + layer?.leaving { nextSeq(nowMs) }.orEmpty()
    }

    /** Starter only: schedules the start; everyone who receives it follows it, and answers with the start they know. */
    fun start(nowMs: Long, leadMs: Long = GroupConfig.DEFAULT_START_LEAD_MS): List<GroupMessage> {
        if (self != starter || phase(nowMs) != GroupPhase.LOBBY) return emptyList()
        val message = GroupMessage.Start(nextSeq(nowMs), nowMs + maxOf(leadMs, GroupConfig.MIN_START_LEAD_MS), workout.fingerprint)
        startMessage = message
        return listOf(message, presence(nowMs))
    }

    fun cancelStart(nowMs: Long): List<GroupMessage> {
        if (self != starter || phase(nowMs) != GroupPhase.COUNTDOWN) return emptyList()
        val message = GroupMessage.Start(nextSeq(nowMs), null, workout.fingerprint)
        startMessage = message
        return listOf(message)
    }

    fun remove(target: MemberId, nowMs: Long): List<GroupMessage> {
        if (self != starter || target == self) return emptyList()
        removed += target
        layer?.forget(target)
        return listOf(GroupMessage.Remove(nextSeq(nowMs), target))
    }

    fun end(nowMs: Long): List<GroupMessage> {
        if (self != starter || endMessage != null || startAtMs == null) return emptyList()
        val message = GroupMessage.End(nextSeq(nowMs), nowMs)
        endMessage = message
        return listOf(message)
    }

    /** The own rowing right now; only counts while the group runs. */
    fun observe(nowMs: Long, status: RowingStatus) {
        val start = startAtMs ?: return
        if (joinedAtMs == null || leftAtMs != null) return
        tracker.observe(minOf(nowMs, endAtMs) - start, status)
    }

    // ---- what comes in

    /** Takes in a message; [from] is who the transport says sent it. Messages that the sender may not send are ignored. */
    fun receive(from: MemberId, message: GroupMessage, nowMs: Long): List<GroupMessage> {
        // the own letters come back from the relay after the app was started again
        if (from == self) {
            if (message is GroupMessage.Letters && self == starter) keep(message)
            // a decision is kept under the starter's name, also when the starter's own was not the first
            if (message is GroupMessage.Verdict && isOfThisStart(message.seq)) layer?.take(from, message)
            return emptyList()
        }
        // Heard from somebody who was removed: a relay that restarted let them in before it could know. Say it again, now that it knows them.
        if (from in removed) return if (self == starter) listOf(GroupMessage.Remove(nextSeq(nowMs), from)) else emptyList()
        val directs = message is GroupMessage.Start || message is GroupMessage.Remove || message is GroupMessage.End ||
            message is GroupMessage.Letters || message is GroupMessage.Team
        if (directs && from != starter) return emptyList()
        // only news counts as a sign of life: the relay repeats old messages, also of people who are gone
        when (message) {
            is GroupMessage.Presence -> {
                val known = others[from]
                if (known == null || message.seq > known.seq) {
                    others[from] = message
                    heard[from] = nowMs
                }
                if (self == starter && joinedAtMs != null && from in admitted()) return listOfNotNull(give(from, message.name, nowMs))
            }
            is GroupMessage.Letters -> keep(message)
            is GroupMessage.Score -> {
                val key = from to message.blockIndex
                val known = scores[key]
                if (message.blockIndex < workout.blocks.size && (known == null || message.seq > known.seq)) {
                    scores[key] = message
                    heard[from] = nowMs
                }
            }
            is GroupMessage.Start -> {
                if (message.workoutFingerprint != workout.fingerprint) {
                    workoutMismatch = true
                } else if (message.seq > (startMessage?.seq ?: 0)) {
                    follow(message)
                    return if (joinedAtMs != null) listOf(presence(nowMs)) else emptyList()
                }
            }
            is GroupMessage.Remove -> {
                removed += message.target
                others.remove(message.target)
                scores.keys.removeAll { it.first == message.target }
                layer?.forget(message.target)
            }
            is GroupMessage.End -> if (message.seq > (endMessage?.seq ?: 0)) endMessage = message
            // a game keeps the places and points itself; news of them is a sign of life as a score is
            is GroupMessage.Progress -> if (isOfThisStart(message.seq) && layer?.take(from, message) == true) heard[from] = nowMs
            is GroupMessage.Round -> if (isOfThisStart(message.seq) && layer?.take(from, message) == true) heard[from] = nowMs
            is GroupMessage.Live -> if (isOfThisStart(message.seq) && layer?.take(from, message) == true) heard[from] = nowMs
            is GroupMessage.Verdict -> if (isOfThisStart(message.seq)) layer?.take(from, message)
            is GroupMessage.Team -> layer?.take(from, message)
            is GroupMessage.Ping, is GroupMessage.Pong -> Unit
        }
        return emptyList()
    }

    /**
     * Whether this phone is the one that decides in a live game: the starter; or, once the starter has left or has been quiet for a while, the
     * member still there with the lowest id.
     */
    internal fun isReferee(nowMs: Long): Boolean {
        if (self == starter) return true
        val all = players(nowMs)
        fun there(it: Member) = it.leftAtMs == null && (it.id == self || nowMs - it.lastHeardMs < GroupConfig.REFEREE_AWAY_MS)
        if (all.any { it.id == starter && there(it) }) return false
        return all.filter { it.id != starter && there(it) }.minByOrNull { it.id.value }?.id == self
    }

    private fun isOfThisStart(seq: Long): Boolean = startMessage?.takeIf { it.startAtMs != null }?.let { seq >= it.seq } != false

    /** A start of the starter's. One that comes after another start of the game is the game once more: everything of the one before goes. */
    private fun follow(message: GroupMessage.Start) {
        val before = startAtMs
        startMessage = message
        if (before == null || message.startAtMs == null || message.startAtMs == before) return
        endMessage = endMessage?.takeIf { it.seq > message.seq }
        layer?.reset()
    }

    /** Starter only, a game only: once more with the same group, after it was played. */
    fun again(nowMs: Long, leadMs: Long = GroupConfig.DEFAULT_START_LEAD_MS): List<GroupMessage> {
        if (self != starter || layer == null || startAtMs == null || phase(nowMs) == GroupPhase.LEFT) return emptyList()
        val message = GroupMessage.Start(nextSeq(nowMs), nowMs + maxOf(leadMs, GroupConfig.MIN_START_LEAD_MS), workout.fingerprint)
        follow(message)
        return listOf(message, presence(nowMs))
    }

    /** Starter only: a decision of a game about teams, before or during it. */
    internal fun directed(nowMs: Long, make: (seq: Long) -> GroupMessage): GroupMessage? = make(nextSeq(nowMs)).takeIf { self == starter }

    private fun keep(message: GroupMessage.Letters) {
        // Whatever comes in, no two members ever show the same letters or colour: letters somebody else has already are not taken (that member keeps
        // the neutral dot). A starter only gives such if it lost what it gave before, which keeping it with the seat prevents.
        if (message.target in letters || letters.values.any { it.letters == message.letters || it.slot == message.slot }) return
        letters[message.target] = message
    }

    /** What the starter gave out, to be kept with their seat: a relay that restarted has forgotten it. */
    val givenLetters: List<GroupMessage.Letters> get() = letters.values.toList()

    /** Before [join], after the app was started again: what was given out stays as it was. */
    fun restoreLetters(given: List<GroupMessage.Letters>) = given.forEach(::keep)

    /** What to keep for [restore]. */
    fun progress(nowMs: Long): GroupProgress = GroupProgress(
        joinedAtMs ?: earlierJoinedAtMs, givenLetters, ownScores(nowMs, stamp = false),
        startMessage.takeIf { self == starter }, endMessage.takeIf { self == starter },
    )

    /** Before [join]: takes up where this phone was when the app was closed. */
    fun restore(progress: GroupProgress) {
        earlierJoinedAtMs = progress.joinedAtMs
        restoreLetters(progress.letters)
        progress.scores.filter { it.blockIndex in workout.blocks.indices }.forEach { earlier[it.blockIndex] = it }
        if (self == starter) {
            startMessage = progress.start?.takeIf { it.workoutFingerprint == workout.fingerprint }
            endMessage = progress.end?.takeIf { end -> startMessage?.let { end.seq > it.seq } == true }
        }
    }

    // ---- what goes out regularly

    /** Heartbeat and results; call every tick, it decides itself how often something is sent. */
    fun tick(nowMs: Long): List<GroupMessage> {
        if (joinedAtMs == null || leftAtMs != null) return emptyList()
        val phase = phase(nowMs)
        if (phase == GroupPhase.REMOVED || phase == GroupPhase.FULL) return emptyList()
        // after a game the group stays together: it may be played once more
        if (layer == null && phase == GroupPhase.FINISHED && nowMs > endAtMs + GroupConfig.RESEND_AFTER_END_MS) return emptyList()
        // a game has its own rhythm, next to the heartbeat
        val played = if (phase == GroupPhase.RUNNING || phase == GroupPhase.FINISHED) layer?.due(nowMs) { nextSeq(nowMs) }.orEmpty() else emptyList()
        val every = if (phase == GroupPhase.LOBBY) GroupConfig.LOBBY_HEARTBEAT_MS else GroupConfig.REPORT_EVERY_MS
        val last = lastSentMs
        if (last != null && nowMs - last < every) return played
        lastSentMs = nowMs
        val out = ArrayList<GroupMessage>(played)
        out += presence(nowMs)
        val mine = ownScores(nowMs)
        // the newest block every time, plus one older one in turn, so that a lost message is repaired
        mine.lastOrNull()?.let(out::add)
        if (mine.size > 1) out += mine[resendIndex++ % (mine.size - 1)]
        if (self == starter) {
            startMessage?.let { start -> if (others.values.any { it.ackStartSeq < start.seq }) out += start }
            endMessage?.let(out::add)
        }
        return out
    }

    /** After a lost connection: everything of the own, at once. */
    fun reconnected(nowMs: Long): List<GroupMessage> {
        if (joinedAtMs == null) return emptyList()
        lastSentMs = nowMs
        val directing = if (self == starter) {
            givenAgain(nowMs) + listOfNotNull(startMessage, endMessage) +
                removed.map { GroupMessage.Remove(nextSeq(nowMs), it) }
        } else emptyList()
        return listOf(presence(nowMs)) + ownScores(nowMs) + directing + layer?.again().orEmpty()
    }

    // ---- what the screens read

    val startAtMs: Long? get() = startMessage?.startAtMs

    /** Tells the starts of one group apart: a game derives what is the same on every phone from this and [startAtMs]. */
    val startSeq: Long? get() = startMessage?.seq

    /** End of the schedule, or earlier when the starter ended the group. */
    val endAtMs: Long
        get() {
            val start = startAtMs ?: return Long.MAX_VALUE
            return minOf(start + workout.totalMs, endMessage?.endAtMs ?: Long.MAX_VALUE)
        }

    fun phase(nowMs: Long): GroupPhase {
        val start = startAtMs
        return when {
            self in removed -> GroupPhase.REMOVED
            leftAtMs != null -> GroupPhase.LEFT
            joinedAtMs != null && self !in admitted() -> GroupPhase.FULL
            start == null -> GroupPhase.LOBBY
            nowMs >= endAtMs -> GroupPhase.FINISHED
            nowMs < start -> GroupPhase.COUNTDOWN
            else -> GroupPhase.RUNNING
        }
    }

    /** The first 20 by join time; the relay enforces the same, this keeps phones in agreement. */
    private fun admitted(): Set<MemberId> {
        val all = others.map { it.key to it.value.joinedAtMs } + listOfNotNull(joinedAtMs?.let { self to it })
        return all.filter { it.first !in removed }
            .sortedWith(compareBy<Pair<MemberId, Long>> { it.first != starter }.thenBy { it.second }.thenBy { it.first.value })
            .take(GroupConfig.MAX_MEMBERS).map { it.first }.toSet()
    }

    /** Everyone in the group, this phone included, in the order of joining. */
    fun members(nowMs: Long): List<Member> {
        val admitted = admitted()
        val list = others.filterKeys { it in admitted }.map { (id, p) ->
            Member(id, p.name, p.joinedAtMs, p.checks, p.leftAtMs, p.ackStartSeq, heard[id] ?: nowMs)
        }
        val me = joinedAtMs?.takeIf { self in admitted }?.let {
            Member(self, ownName, it, checks, leftAtMs, startMessage?.seq ?: 0, nowMs)
        }
        return (list + listOfNotNull(me)).sortedWith(compareBy<Member> { it.joinedAtMs }.thenBy { it.id.value })
    }

    fun connection(member: Member, nowMs: Long): Connection = when {
        member.id == self -> Connection.ONLINE
        nowMs - member.lastHeardMs >= GroupConfig.GONE_AFTER_MS -> Connection.GONE
        nowMs - member.lastHeardMs >= GroupConfig.STALE_AFTER_MS -> Connection.STALE
        else -> Connection.ONLINE
    }

    /** Who has not yet confirmed the start (for the starter's screen). */
    fun missingStartAcks(nowMs: Long): List<Member> {
        val start = startMessage ?: return emptyList()
        return members(nowMs).filter { it.id != self && it.leftAtMs == null && it.ackStartSeq < start.seq }
    }

    /** Joined after the start: not in a game (a workout takes late rowers, a game does not). */
    fun isLate(member: MemberId): Boolean {
        val start = startAtMs ?: return false
        val joined = if (member == self) joinedAtMs else others[member]?.joinedAtMs
        return joined != null && joined > start
    }

    /** Who plays a game: everyone in the group who was there at the start, also who left or lost the connection since. */
    internal fun players(nowMs: Long): List<Member> = members(nowMs).filterNot { isLate(it.id) }

    /** Left, or not heard from for so long that nothing is expected of them for now. */
    internal fun isOut(member: Member, nowMs: Long): Boolean = member.leftAtMs != null || connection(member, nowMs) == Connection.GONE

    /** The data every ranking is computed from; null before there is a start moment. */
    fun rankingData(nowMs: Long): RankingData? {
        val start = startAtMs ?: return null
        val members = members(nowMs)
        val mine = ownScores(nowMs, stamp = false).associateBy { self to it.blockIndex }
        return RankingData(workout, start, endAtMs, members.map { Participant(it.id, it.joinedAtMs, it.leftAtMs) }, scores + mine)
    }

    private fun ownScores(nowMs: Long, stamp: Boolean = true): List<GroupMessage.Score> {
        val start = startAtMs ?: 0
        return (tracker.measuredBlocks + earlier.keys).distinct().sorted().mapNotNull { block ->
            val sequence = if (stamp) nextSeq(nowMs) else seq
            val now = tracker.score(block, sequence, endAtMs - start)
            val before = earlier[block] ?: return@mapNotNull now
            // a block this phone was in before and after: both parts count; the time in between was not measured
            GroupMessage.Score(
                sequence, block, before.elapsedMs + (now?.elapsedMs ?: 0), before.usableMs + (now?.usableMs ?: 0),
                before.inTargetMs + (now?.inTargetMs ?: 0), before.final || (now?.final ?: (nowMs >= start + workout.startOf(block + 1))),
            )
        }
    }

    private fun presence(nowMs: Long) =
        GroupMessage.Presence(nextSeq(nowMs), ownName, joinedAtMs ?: nowMs, checks, leftAtMs, startMessage?.seq ?: 0)

    /** Rising also across a restart of the app, because shared time moves on. */
    private fun nextSeq(nowMs: Long): Long {
        seq = maxOf(seq + 1, nowMs)
        return seq
    }
}
