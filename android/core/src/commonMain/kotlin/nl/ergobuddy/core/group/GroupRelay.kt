package nl.ergobuddy.core.group

/**
 * What whoever relays has to do (the reference for the server, and usable as is when the starter's phone relays over Bluetooth): check the sender,
 * forward, keep the newest of each kind, give that to whoever (re)joins, and repeat a few of them with every heartbeat, so that also a lost message
 * of someone who has stopped sending arrives in the end. In a game it also slows a phone that sends too many places or points. It never computes anything.
 */
class GroupRelay(private val starter: MemberId) {
    /** One delivery: [bytes] from [from] to [to]. */
    data class Delivery(val to: MemberId, val from: MemberId, val bytes: ByteArray)

    private data class Key(val from: MemberId, val type: String, val detail: String)

    private val retained = LinkedHashMap<Key, Pair<Long, ByteArray>>()
    private val members = LinkedHashSet<MemberId>()
    private val removed = HashSet<MemberId>()
    private val repeatCursor = HashMap<MemberId, Int>()

    /** What a member may still send of places and running points at [atMs]; see [GroupConfig.PROGRESS_BURST]. */
    private class Allowance(var left: Double, var atMs: Long)

    private val allowances = HashMap<MemberId, Allowance>()
    /** The kept places and points that are not the end of a leg or round, with when they came; repeated only once no newer one follows. */
    private val passing = HashMap<Key, Long>()
    /** The sequence number of the newest start: what a game sent before it belongs to the game before. */
    private var floor = 0L
    /** When the starter last sent something; null when they have not, or said they left. */
    private var starterHeardMs: Long? = null

    /** (Re)connects [id]; null when the group is full or the member was removed. Returns what they have to receive first. */
    fun join(id: MemberId): List<Delivery>? {
        if (id in removed) return null
        if (id !in members && members.size >= GroupConfig.MAX_MEMBERS) return null
        members += id
        // A starter who comes back (also with a new app process) gets the letters they gave out, and gets them first: before anybody's presence, so
        // that nobody is given other letters.
        val own = retained.filterKeys { it.from == id && (it.type == "letters" || it.type == "team" || it.type == "verdict") }
        val others = retained.filterKeys { it.from != id }
        return (own.entries + others.entries).map { (key, value) -> Delivery(id, key.from, value.second) }
    }

    /** A message of a member at relay time [nowMs]; pings are answered, everything else is checked and forwarded. */
    fun receive(from: MemberId, bytes: ByteArray, nowMs: Long): List<Delivery> {
        if (from !in members || from in removed) return emptyList()
        val message = GroupCodec.decode(bytes) ?: return emptyList()
        if (from == starter) starterHeardMs = nowMs.takeUnless { message is GroupMessage.Presence && message.leftAtMs != null }
        val key: Key
        val seq: Long
        when (message) {
            is GroupMessage.Ping -> {
                val pong = GroupCodec.encode(GroupMessage.Pong(message.id, message.t0, nowMs, nowMs))
                return listOf(Delivery(from, from, pong))
            }
            is GroupMessage.Pong -> return emptyList()
            is GroupMessage.Presence -> {
                key = Key(from, "presence", "")
                seq = message.seq
            }
            is GroupMessage.Score -> {
                key = Key(from, "score", message.blockIndex.toString())
                seq = message.seq
            }
            is GroupMessage.Progress -> {
                key = Key(from, "progress", message.leg.toString())
                seq = message.seq
                if (!message.final && !passesOn(key, nowMs)) return emptyList()
            }
            is GroupMessage.Round -> {
                key = Key(from, "round", message.round.toString())
                seq = message.seq
                if (!message.final && !passesOn(key, nowMs)) return emptyList()
            }
            is GroupMessage.Live -> {
                key = Key(from, "live", "")
                seq = message.seq
                if (!message.final && !passesOn(key, nowMs)) return emptyList()
            }
            is GroupMessage.Verdict -> {
                // the starter decides; somebody else only once the starter is gone or has been quiet for a while. The first decision of a step
                // stands, kept under the starter's id so that it survives whoever sent it
                if (from != starter && starterHeardMs?.let { nowMs - it < GroupConfig.REFEREE_AWAY_MS } == true) return emptyList()
                key = Key(starter, "verdict", message.step.toString())
                seq = message.seq
                if (key in retained) return emptyList()
            }
            is GroupMessage.Team -> {
                if (from != starter) return emptyList()
                key = Key(from, "team", message.target.value)
                seq = message.seq
                if (key !in retained && retained.keys.count { it.type == "team" } >= GroupConfig.MAX_LETTERS) return emptyList()
            }
            is GroupMessage.Start -> {
                if (from != starter) return emptyList()
                key = Key(from, "start", "")
                seq = message.seq
            }
            is GroupMessage.End -> {
                if (from != starter) return emptyList()
                key = Key(from, "end", "")
                seq = message.seq
            }
            is GroupMessage.Letters -> {
                if (from != starter) return emptyList()
                key = Key(from, "letters", message.target.value)
                seq = message.seq
                // also for somebody not (yet) here: after a restart of the relay the starter sends them again before everybody is back
                if (key !in retained && retained.keys.count { it.type == "letters" } >= GroupConfig.MAX_LETTERS) return emptyList()
            }
            is GroupMessage.Remove -> {
                if (from != starter || message.target == starter) return emptyList()
                // only somebody who is or was here, and no more than a group can use: what is kept stays small
                val target = message.target
                if (target !in removed && (target !in members || removed.size >= GroupConfig.MAX_REMOVALS)) return emptyList()
                key = Key(from, "remove", message.target.value)
                seq = message.seq
            }
        }
        val known = retained[key]
        if (known != null && seq <= known.first) return emptyList()
        // what belongs to a game before the newest start is of no use any more
        if (message.ofAGame && seq < floor) return emptyList()
        if (message is GroupMessage.Start && message.startAtMs != null) {
            floor = seq
            val old = retained.filter { (key, value) -> key.type in OF_A_GAME && value.first < seq }.keys.toList()
            old.forEach { retained.remove(it); passing.remove(it) }
        }
        retained[key] = seq to bytes
        val onTheWay = message is GroupMessage.Progress && !message.final || message is GroupMessage.Round && !message.final ||
            message is GroupMessage.Live && !message.final
        if (onTheWay) passing[key] = nowMs else passing -= key
        val out = members.filter { it != from }.map { Delivery(it, from, bytes) }.toMutableList()
        if (message is GroupMessage.Remove) {
            // the removed one still gets this message, and nothing after it
            removed += message.target
            members -= message.target
            retained.keys.removeAll { it.from == message.target }
            passing.keys.removeAll { it.from == message.target }
        }
        if (message is GroupMessage.Presence) {
            val start = retained[Key(starter, "start", "")]
            if (start != null && from != starter && message.ackStartSeq < start.first) out += Delivery(from, starter, start.second)
            out += repeats(from, nowMs)
        }
        return out
    }

    /** The next few of what the others sent, in turn. */
    private fun repeats(to: MemberId, nowMs: Long): List<Delivery> {
        val others = retained.entries.filter { entry ->
            entry.key.from != to && passing[entry.key]?.let { nowMs - it >= GroupConfig.REPEAT_STILL_AFTER_MS } != false
        }
        if (others.isEmpty()) return emptyList()
        val cursor = repeatCursor[to] ?: 0
        val count = minOf(REPEATS_PER_HEARTBEAT, others.size)
        repeatCursor[to] = (cursor + count) % others.size
        return (0 until count).map { i ->
            val entry = others[(cursor + i) % others.size]
            Delivery(to, entry.key.from, entry.value.second)
        }
    }

    /** Whether an unfinished leg or round is taken: a finished one stays finished, and nobody sends without end. */
    private fun passesOn(key: Key, nowMs: Long): Boolean = (key !in retained || key in passing) && allow(key.from, nowMs)

    private fun allow(from: MemberId, nowMs: Long): Boolean {
        val a = allowances.getOrPut(from) { Allowance(GroupConfig.PROGRESS_BURST.toDouble(), nowMs) }
        a.left = minOf(GroupConfig.PROGRESS_BURST.toDouble(), a.left + (nowMs - a.atMs).toDouble() / GroupConfig.PROGRESS_EVERY_MS)
        a.atMs = nowMs
        if (a.left < 1) return false
        a.left -= 1
        return true
    }

    private val GroupMessage.ofAGame: Boolean
        get() = this is GroupMessage.Score || this is GroupMessage.Progress || this is GroupMessage.Round || this is GroupMessage.Live ||
            this is GroupMessage.Verdict || this is GroupMessage.End

    private companion object {
        const val REPEATS_PER_HEARTBEAT = 8
        val OF_A_GAME = setOf("score", "progress", "round", "live", "verdict", "end")
    }
}
