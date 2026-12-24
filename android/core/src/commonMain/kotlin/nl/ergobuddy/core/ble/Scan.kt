package nl.ergobuddy.core.ble

/** What to do with a request to scan. */
sealed interface ScanDecision {
    /** No scan is running: start one on the platform. */
    data object Start : ScanDecision

    /** A scan is already running: do NOT restart it (Android limits scan starts), only push its end back. */
    data object Extend : ScanDecision

    /** Too many scan starts lately: refuse until [retryAfterMs] has passed. */
    data class TooFrequent(val retryAfterMs: Long) : ScanDecision
}

/**
 * Bookkeeping for BLE scans, without Android. Android allows only about 5 scan starts per 30 s per app and answers further starts with "scanning too
 * frequently", so a request while a scan runs extends that scan instead of restarting it, and starts beyond the limit are refused up front.
 */
class ScanController(
    private val clock: () -> Long,
    private val maxStarts: Int = 5,
    private val windowMs: Long = 30_000,
) {
    private val starts = ArrayDeque<Long>()
    private var deadlineMs: Long? = null

    /** The time the running scan ends, or null if none runs. */
    val runningUntilMs: Long? get() = deadlineMs?.takeIf { it > clock() }

    val isRunning: Boolean get() = runningUntilMs != null

    fun request(timeoutMs: Long): ScanDecision {
        val now = clock()
        val running = deadlineMs
        if (running != null && running > now) {
            deadlineMs = maxOf(running, now + timeoutMs)
            return ScanDecision.Extend
        }
        deadlineMs = null
        while (starts.isNotEmpty() && now - starts.first() >= windowMs) starts.removeFirst()
        if (starts.size >= maxStarts) return ScanDecision.TooFrequent(starts.first() + windowMs - now)
        starts.addLast(now)
        deadlineMs = now + timeoutMs
        return ScanDecision.Start
    }

    /** The scan ended (timeout, stop or failure). */
    fun stopped() { deadlineMs = null }

    /** The platform refused a start we counted (so it does not count against us locally any more). */
    fun startFailed() {
        deadlineMs = null
        if (starts.isNotEmpty()) starts.removeLast()
    }
}

/** Android's `ScanCallback.onScanFailed` codes. */
object ScanFailure {
    const val ALREADY_STARTED = 1
    const val APPLICATION_REGISTRATION_FAILED = 2
    const val INTERNAL_ERROR = 3
    const val FEATURE_UNSUPPORTED = 4
    const val OUT_OF_HARDWARE_RESOURCES = 5

    /** `SCAN_FAILED_SCANNING_TOO_FREQUENTLY` (not a public constant in older SDKs). */
    const val SCANNING_TOO_FREQUENTLY = 6

    fun isTooFrequent(code: Int) = code == SCANNING_TOO_FREQUENTLY
}

/** Counters for the debug log of a scan: only numbers, never names or addresses of devices. */
class ScanStats {
    var advertisements = 0
        private set
    private val perKind = LinkedHashMap<BleDeviceKind, Int>()
    var errorCode: Int? = null

    fun seen(kind: BleDeviceKind?) {
        advertisements++
        if (kind != null) perKind[kind] = (perKind[kind] ?: 0) + 1
    }

    fun summary(): String = "advertisements=$advertisements recognised=" + BleDeviceKind.entries.joinToString(",") { "${it.name}:${perKind[it] ?: 0}" } + (errorCode?.let { " error=$it" } ?: "")
}
