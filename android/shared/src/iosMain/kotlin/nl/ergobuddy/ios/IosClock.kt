package nl.ergobuddy.ios

import platform.Foundation.NSProcessInfo
import platform.QuartzCore.CACurrentMediaTime
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** The monotonic clock of the phone in nanoseconds (`CACurrentMediaTime`), the same clock as the one Swift stamps Bluetooth messages with. */
internal fun phoneNanos(): Long = (CACurrentMediaTime() * 1_000_000_000.0).toLong()

/** Milliseconds since the phone started (monotonic; for timeouts and the queue clock). */
internal fun uptimeMs(): Long = (NSProcessInfo.processInfo.systemUptime * 1000.0).toLong()

/** Runs [block] on the main thread after [delayMs]; the returned function cancels it (the block then does not run). */
internal fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit {
    var cancelled = false
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMs * 1_000_000L), dispatch_get_main_queue()) { if (!cancelled) block() }
    return { cancelled = true }
}
