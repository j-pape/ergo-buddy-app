package nl.ergobuddy.group

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.ergobuddy.core.group.GroupTransport
import nl.ergobuddy.core.group.MemberId
import kotlin.random.Random

/** Why the connection stopped for good. The workout itself never waits for it: every phone follows the schedule on its own. */
enum class GroupEnd {
    /** This phone left. */
    LEFT,

    /** The same place connected somewhere else. */
    REPLACED,
    FULL,
    REMOVED,
    EXPIRED,

    /** The relay does not accept the ticket (any more), or this phone kept sending what it may not. */
    REFUSED,
}

sealed interface ConnectionState {
    data object Connecting : ConnectionState

    data object Online : ConnectionState

    data object Reconnecting : ConnectionState

    data class Ended(val why: GroupEnd) : ConnectionState
}

/**
 * The connection of one phone to the relay, with the close codes and reconnecting of the group contract (contracts/group/fixtures). Nothing is sent or opened before
 * [start], and nothing any more after it ended.
 *
 * Everything runs on [scope], which must use one thread at a time: the callbacks, and whoever calls [send] and [leave], so that the group session
 * needs no locks.
 *
 * @param renew a fresh ticket for the same place after the relay refused the old one
 * @param onFrame a message with who sent it, as the relay says
 * @param onOpen the connection is (again) open: the time to send everything of the own
 */
class GroupConnection(
    private val dialer: RelayDialer,
    private val url: String,
    private var ticket: String,
    private val renew: suspend (old: String) -> GroupResult<String>,
    private val scope: CoroutineScope,
    private val onFrame: (from: MemberId, bytes: ByteArray) -> Unit,
    private val onOpen: () -> Unit,
    private val random: Random = Random.Default,
) : GroupTransport {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var job: Job? = null
    private var link: RelayLink? = null
    private var attempt = 0
    private var cutOff = false

    fun start() {
        if (job == null && _state.value !is ConnectionState.Ended) job = scope.launch { run() }
    }

    /** Dropped while offline: everything is sent again after reconnecting. */
    override fun send(bytes: ByteArray) {
        link?.send(bytes)
    }

    /** Ends the connection for good, after what was already queued with [send] went out. */
    suspend fun leave() {
        val open = link
        link = null
        end(GroupEnd.LEFT)
        open?.close()
        job?.cancel()
    }

    private fun end(why: GroupEnd) {
        if (_state.value !is ConnectionState.Ended) _state.value = ConnectionState.Ended(why)
    }

    private val ended get() = _state.value is ConnectionState.Ended

    private suspend fun run() {
        var renewed = false
        while (!ended) {
            when (val dial = dialer.dial(url, ticket)) {
                is Dial.Open -> {
                    renewed = false
                    serve(dial.link)
                }
                // once with a fresh ticket for the same place; a second refusal is final
                Dial.TicketRefused -> {
                    if (renewed) return end(GroupEnd.REFUSED)
                    when (val answer = renew(ticket)) {
                        is GroupResult.Ok -> {
                            ticket = answer.value
                            renewed = true
                            continue
                        }
                        is GroupResult.Failed -> when (answer.problem) {
                            GroupProblem.OFFLINE, GroupProblem.SERVER, GroupProblem.TOO_MANY -> Unit
                            GroupProblem.NOT_FOUND, GroupProblem.OFF -> return end(GroupEnd.EXPIRED)
                            else -> return end(GroupEnd.REFUSED)
                        }
                    }
                }
                Dial.Failed -> Unit
            }
            if (ended) return
            _state.value = ConnectionState.Reconnecting
            delay(backoff())
        }
    }

    /** Receives until the connection is gone; sets [state] to ended when the close code says to stop. */
    private suspend fun serve(open: RelayLink) {
        if (ended) return open.close()
        link = open
        _state.value = ConnectionState.Online
        // only a connection that stayed counts as working again, else a relay that closes at once is hammered
        val stayed = scope.launch {
            delay(STABLE_MS)
            attempt = 0
            cutOff = false
        }
        try {
            onOpen()
            while (!ended) {
                val frame = open.receive() ?: break
                deliver(frame)
            }
            if (ended) return
            when (open.closeCode()) {
                4000 -> end(GroupEnd.REPLACED)
                4001 -> end(GroupEnd.FULL)
                4003 -> end(GroupEnd.REMOVED)
                4010 -> end(GroupEnd.EXPIRED)
                // sent too much, too big or not binary: once more, then give up
                4008, 1009 -> if (cutOff) end(GroupEnd.REFUSED) else cutOff = true
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            stayed.cancel()
            if (link === open) link = null
        }
    }

    /** From the relay: one byte with the length of the sender id, the id, then the message. */
    private fun deliver(frame: ByteArray) {
        val length = frame.firstOrNull()?.toInt() ?: return
        if (length !in 1..MemberId.MAX_LENGTH || frame.size <= length) return
        val from = frame.decodeToString(1, 1 + length)
        if (!MemberId.isValid(from)) return
        onFrame(MemberId(from), frame.copyOfRange(1 + length, frame.size))
    }

    /** 0.5 s doubling to 10 s, with jitter so that a restarted relay is not hit by everyone at once. */
    private fun backoff(): Long {
        val full = minOf(MAX_WAIT_MS, FIRST_WAIT_MS shl minOf(attempt, 10))
        attempt++
        return full / 2 + random.nextLong(full / 2 + 1)
    }

    private companion object {
        const val FIRST_WAIT_MS = 500L
        const val MAX_WAIT_MS = 10_000L
        const val STABLE_MS = 5_000L
    }
}
