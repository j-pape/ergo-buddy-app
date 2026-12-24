package nl.ergobuddy.account

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * The requests to synchronise, from any thread. Those that arrive while one is waiting are merged into it: a request during a running sync gives
 * exactly one more run, so nothing that just happened is left behind.
 */
internal class SyncRequests {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    // read and cleared in one step, so a forced request from another thread cannot fall in between
    private val forced = MutableStateFlow(false)

    /** [force]: the next run does not wait out an earlier failure. */
    fun request(force: Boolean) {
        if (force) forced.value = true
        signal.trySend(Unit)
    }

    /** Waits for the next request; true when a forced one is among those it stands for. */
    suspend fun next(): Boolean {
        signal.receive()
        return forced.getAndUpdate { false }
    }
}
