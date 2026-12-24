package nl.ergobuddy.core.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinkTimeoutsTest {
    private val scheduled = LinkedHashMap<String, Pair<Long, () -> Unit>>()
    private var fired = 0
    private val t = LinkTimeouts({ tag, ms, a -> scheduled[tag] = ms to a }, { scheduled.remove(it) }, 10_000) { fired++ }

    @Test
    fun servicesWatchdogFiresWhenServicesNeverArrive() {
        t.servicesRequested()
        assertEquals(10_000, scheduled.getValue(LinkTimeouts.SERVICES).first)
        scheduled.getValue(LinkTimeouts.SERVICES).second()
        assertEquals(1, fired)
    }

    @Test
    fun arrivingServicesCancelTheWatchdog() {
        t.servicesRequested()
        t.servicesArrived()
        assertTrue(scheduled.isEmpty())
    }

    @Test
    fun anEndedAttemptLeavesNoWatchdogForTheNextOne() {
        t.servicesRequested()
        t.attemptEnded() // link down / failed / disconnected
        assertTrue(scheduled.isEmpty())
        // the next attempt arms its own
        t.servicesRequested()
        assertEquals(1, scheduled.size)
    }
}
