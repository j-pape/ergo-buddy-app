package nl.ergobuddy.core.ble

/**
 * The timers of one GATT link, without Android: the watchdog on service discovery. [schedule] runs an action after a delay under a name, [cancel]
 * removes it. The rule it encodes (and the tests check): a watchdog belongs to ONE connection attempt, so it must be gone whenever that attempt ends
 * (link down, failure, disconnect), otherwise it kills the next, healthy connection.
 */
class LinkTimeouts(
    private val schedule: (tag: String, delayMs: Long, action: () -> Unit) -> Unit,
    private val cancel: (tag: String) -> Unit,
    private val servicesMs: Long = 10_000,
    private val onServicesTimeout: () -> Unit,
) {
    /** The link is up and services are being discovered: they must arrive in time. */
    fun servicesRequested() = schedule(SERVICES, servicesMs) { onServicesTimeout() }

    fun servicesArrived() = cancel(SERVICES)

    /** The attempt ended in any way (link down, failed, disconnected). */
    fun attemptEnded() = cancel(SERVICES)

    companion object {
        const val SERVICES = "services"
    }
}
