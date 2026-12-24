package nl.ergobuddy.account

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncRequestsTest {
    @Test fun requestsMadeWhileOneWaitsAreOneRunAndForcedWins() = runBlocking {
        val requests = SyncRequests()
        requests.request(force = true)
        requests.request(force = false)
        assertTrue(requests.next())
        requests.request(force = false)
        assertFalse(requests.next(), "a forced request counts once")
    }

    /**
     * "Nu synchroniseren" tapped just as a run is taking its request must still give a forced run. The moment is between reading and clearing the
     * flag, so it is tried very often, from another thread, while ordinary requests keep the reader busy.
     */
    @Test fun aForcedRequestIsNeverLost() = runBlocking(Dispatchers.Default) {
        val requests = SyncRequests()
        val forcedRuns = MutableStateFlow(0)
        val reader = launch { while (true) if (requests.next()) forcedRuns.update { it + 1 } }
        val others = List(2) { launch { while (isActive) { requests.request(force = false); yield() } } }
        var lost = 0
        var tries = 0
        while (tries < TRIES && lost == 0) {
            val before = forcedRuns.value
            requests.request(force = true)
            if (withTimeoutOrNull(2_000) { forcedRuns.first { it > before } } == null) lost++
            tries++
        }
        others.forEach { it.cancelAndJoin() }
        reader.cancelAndJoin()
        assertEquals(0, lost, "a forced request was lost at try $tries")
    }

    private companion object {
        const val TRIES = 200_000
    }
}
