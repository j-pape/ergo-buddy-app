package nl.ergobuddy.core.group

/**
 * Who sent a message. Assigned by whoever relays (server or the starter's phone) and passed along **by the transport**, never read from a message, so
 * that nobody can speak for someone else.
 */
data class MemberId(val value: String) {
    init {
        require(isValid(value)) { "Invalid member id" }
    }

    companion object {
        const val MAX_LENGTH = 32
        fun isValid(value: String): Boolean =
            value.length in 1..MAX_LENGTH && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }
    }
}

/** What "ready" in the lobby is made of. */
data class ReadyChecks(
    val workoutReceived: Boolean = false,
    val clockOk: Boolean = false,
    val rowerConnected: Boolean = false,
    val strokeSeen: Boolean = false,
) {
    val ready: Boolean get() = workoutReceived && clockOk && rowerConnected && strokeSeen
}

/**
 * Everything that ever leaves a phone during a group workout or race. Only a name, the connection state, the score or the place in a race and what
 * is needed to keep in step:
 * **no heart rate, weight, FTP or watts**, and no free text besides the name. A test fails when a field is added.
 *
 * Every message is a state, not an event: receiving it twice or late does no harm, the highest [seq] per sender (per block for scores, per leg for places in a race) wins.
 */
sealed interface GroupMessage {
    /** A member says who and how they are. [joinedAtMs] and [leftAtMs] are shared time; [ackStartSeq] = the start this phone knows (0 = none). */
    data class Presence(
        val seq: Long,
        val name: String,
        val joinedAtMs: Long,
        val checks: ReadyChecks,
        val leftAtMs: Long?,
        val ackStartSeq: Long,
    ) : GroupMessage

    /** Starter only. [startAtMs] null = the planned start is cancelled. */
    data class Start(val seq: Long, val startAtMs: Long?, val workoutFingerprint: Long) : GroupMessage

    /**
     * A member's score in one block, cumulative: [elapsedMs] of own time in the block, [usableMs] of it with data, [inTargetMs] in the own target.
     * [final] = the block is over.
     */
    data class Score(
        val seq: Long,
        val blockIndex: Int,
        val elapsedMs: Long,
        val usableMs: Long,
        val inTargetMs: Long,
        val final: Boolean,
    ) : GroupMessage

    /**
     * A racer's place on the course: [distanceDm] decimetres of the course done, [elapsedMs] after the common start, in the course's [leg] (0 for a
     * course of one piece). [final] = this leg is finished, and these are the figures it was finished with. Metres and time only: **no watts, no
     * heart rate**.
     */
    data class Progress(val seq: Long, val leg: Int, val distanceDm: Int, val elapsedMs: Long, val final: Boolean) : GroupMessage

    /** Starter only: [target] is removed for good. */
    data class Remove(val seq: Long, val target: MemberId) : GroupMessage

    /**
     * Starter only: the two [letters] of [target] and which of the colours they get ([slot], in the order they were given out). Given once;
     * a phone keeps the first it learns.
     */
    data class Letters(val seq: Long, val target: MemberId, val letters: String, val slot: Int) : GroupMessage

    /** Starter only: the group workout ends for everyone at [endAtMs]. */
    data class End(val seq: Long, val endAtMs: Long) : GroupMessage

    /** Clock check, answered by the reference only. [t0] is the sender's clock. */
    data class Ping(val id: Long, val t0: Long) : GroupMessage

    data class Pong(val id: Long, val t0: Long, val t1: Long, val t2: Long) : GroupMessage
}

/**
 * How bytes get from phone to phone (internet or Bluetooth). Implementations only move bytes and tell who sent them; they are not part of `:core`.
 */
interface GroupTransport {
    /** Sends to the relay, which forwards to the others (a [GroupMessage.Ping] is answered by the relay itself). May drop while offline. */
    fun send(bytes: ByteArray)
}
