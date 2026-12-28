package nl.ergobuddy.ios

import nl.ergobuddy.core.ble.GattQueue
import nl.ergobuddy.device.hexOf
import nl.ergobuddy.core.ble.GattStep
import nl.ergobuddy.core.ble.GattStepKind
import nl.ergobuddy.core.ble.LinkTimeouts
import nl.ergobuddy.core.ble.ReconnectPolicy
import nl.ergobuddy.core.ble.SetupPlan
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_auth
import nl.ergobuddy.shared.resources.ble_err_auth_pm5
import nl.ergobuddy.shared.resources.ble_err_bt_error
import nl.ergobuddy.shared.resources.ble_err_cannot_connect
import nl.ergobuddy.shared.resources.ble_err_connect_start
import nl.ergobuddy.shared.resources.ble_err_discovery
import nl.ergobuddy.shared.resources.ble_err_link_lost
import nl.ergobuddy.shared.resources.ble_err_services_timeout

/**
 * The GATT side of one device on iOS: connecting, waiting for the discovered characteristics, one GATT operation at a time ([GattQueue]), automatic reconnecting with
 * backoff and the connection state. The same logic as `GattLink` on Android (app module), with CoreBluetooth behind the bridge instead of the Android Bluetooth API.
 * Everything runs on the main thread. CoreBluetooth has no `autoConnect` flag: a connect request that cannot be completed simply stays pending, which is what
 * `autoConnect` gives on Android for a device that sleeps.
 */
internal class IosGattLink(
    private val address: String,
    private val deviceName: String,
    private val policy: ReconnectPolicy,
    private val plan: (has: (String) -> Boolean) -> SetupPlan,
    private val planError: (SetupPlan) -> String,
    private val onState: (ErgConnState) -> Unit,
    private val onValue: (uuid: String, value: ByteArray, phoneNanos: Long, isRead: Boolean) -> Unit,
    /** The link went down (before reconnecting): hand over what is pending. */
    private val onLinkDown: (phoneNanos: Long) -> Unit,
    private val onNote: (phoneNanos: Long, text: String) -> Unit,
) {
    private var handler: Handler? = null
    private var wanted = false
    private var attempt = 0
    private var everConnected = false
    private var cancelTicker: (() -> Unit)? = null
    private val cancels = HashMap<String, () -> Unit>()

    private val queue = GattQueue(
        start = ::startStep, timeoutMs = 5000,
        onFailed = { step, why -> onNote(phoneNanos(), "GATT ${step.label}: $why"); stepFailed(step) },
        onDrained = { setupDone() },
    )

    // connected, but the characteristics never arrive (one watchdog per connection attempt, see LinkTimeouts)
    private val timeouts = LinkTimeouts(
        schedule = { tag, ms, action -> cancels.remove(tag)?.invoke(); cancels[tag] = postDelayed(ms, action) },
        cancel = { tag -> cancels.remove(tag)?.invoke() },
        onServicesTimeout = { if (wanted) linkDown(phoneNanos(), str(Res.string.ble_err_services_timeout)) },
    )

    fun connect() {
        if (wanted) return
        IosBle.blocker()?.let { onState(it); return }
        wanted = true; attempt = 0; everConnected = false
        onState(ErgConnState.Connecting)
        open()
        cancelTicker = postDelayed(1000, ::tick)
    }

    private fun tick() {
        queue.tick(uptimeMs())
        if (wanted) cancelTicker = postDelayed(1000, ::tick)
    }

    fun disconnect() {
        wanted = false
        cancelTicker?.invoke(); cancelTicker = null
        cancels.values.forEach { it() }; cancels.clear()
        onLinkDown(phoneNanos())
        teardown()
        onState(ErgConnState.Idle)
    }

    private fun fail(reason: String) {
        onState(ErgConnState.Failed(reason))
        teardown()
        wanted = false
    }

    private fun open() {
        val h = Handler()
        handler = h
        IosBle.register(address, h)
        val started = IosBle.backend?.connect(address) ?: false
        if (!started) {
            // not now: Bluetooth is not on yet or the device is not known to CoreBluetooth; a failed start counts as a link that went down
            IosBle.unregister(address, h)
            handler = null
            linkDown(phoneNanos(), str(Res.string.ble_err_connect_start))
        }
    }

    private fun teardown() {
        timeouts.attemptEnded()
        queue.clear()
        handler?.let { IosBle.unregister(address, it) }
        handler = null
        IosBle.backend?.cancel(address)
    }

    /** Connection lost or failed: hand over what is pending, retry with backoff or give up. */
    private fun linkDown(t: Long, why: String, lostAfterConnect: Boolean = false) {
        if (!wanted) return
        onLinkDown(t)
        teardown()
        if (attempt >= policy.maxAttempts) {
            wanted = false
            onState(if (everConnected) ErgConnState.Lost(why) else ErgConnState.Failed(str(Res.string.ble_err_cannot_connect, deviceName, why)))
            return
        }
        attempt++
        onState(ErgConnState.Reconnecting(attempt, policy.maxAttempts))
        cancels["retry"]?.invoke()
        if (lostAfterConnect) {
            // a link that was up and went away: ask CoreBluetooth to connect again right now. The request stays pending and the phone completes it when the device is
            // back, also with the app in the background (bluetooth-central); a timer of ours would not run then. Nothing waits for a backoff.
            open()
        } else {
            cancels["retry"] = postDelayed(policy.delayMs(attempt)) { if (wanted) open() }
        }
    }

    private fun stepFailed(step: GattStep) {
        // a failed notification is fatal for this link: without it there is no data
        if (step is GattStep.Notify) {
            // CBATTError insufficientAuthentication (5) or insufficientEncryption (15): the device wants a secure, bonded link
            if (lastCode == 5 || lastCode == 15) fail(str(if (nl.ergobuddy.core.ble.BleServices.detectKindByName(deviceName) == nl.ergobuddy.core.ble.BleDeviceKind.PM5) Res.string.ble_err_auth_pm5 else Res.string.ble_err_auth)) else fail(str(Res.string.ble_err_bt_error, lastCode))
        }
    }

    private var lastCode = 0

    private fun setupDone() {
        if (!wanted || handler == null) return
        attempt = 0
        everConnected = true
        onState(ErgConnState.Connected(deviceName))
    }

    private fun startStep(step: GattStep): Boolean {
        val kind = when (step) { is GattStep.Read -> 0; is GattStep.Write -> 1; is GattStep.Notify -> 2 }
        val hex = if (step is GattStep.Write) hexOf(step.value) else ""
        return IosBle.backend?.operate(address, kind, step.uuid, hex) ?: false
    }

    /** The messages of the bridge for this connection attempt; an older attempt that is still registered is ignored by identity. */
    private inner class Handler : IosLinkHandler {
        override fun connected() {
            if (this !== handler) return
            // the link is up and the characteristics are being discovered: they must arrive in time
            timeouts.servicesRequested()
        }

        override fun ready(characteristics: Set<String>) {
            if (this !== handler) return
            timeouts.servicesArrived()
            val p = plan { u -> u in characteristics }
            if (p.error != null) { fail(planError(p)); return }
            if (!wanted) return
            if (p.steps.isEmpty()) setupDone() else queue.enqueueAll(p.steps, uptimeMs())
        }

        override fun down(nanos: Long, reason: Int, code: Int) {
            if (this !== handler) return
            lastCode = code
            linkDown(
                nanos,
                when (reason) {
                    2 -> str(Res.string.ble_err_discovery, code)
                    else -> if (code == 0) str(Res.string.ble_err_link_lost) else "${str(Res.string.ble_err_link_lost)} ($code)"
                },
                lostAfterConnect = reason == 0,
            )
        }

        override fun opDone(kind: Int, uuid: String, success: Boolean, code: Int) {
            if (this !== handler) return
            if (!success) lastCode = code
            val k = when (kind) { 0 -> GattStepKind.READ; 1 -> GattStepKind.WRITE; else -> GattStepKind.NOTIFY }
            queue.complete(k, uuid, success, uptimeMs())
        }

        override fun value(uuid: String, value: ByteArray, nanos: Long, isRead: Boolean) {
            if (this !== handler) return
            onValue(uuid, value, nanos, isRead)
        }
    }
}
