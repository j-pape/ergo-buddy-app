package nl.ergobuddy.ios

import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_no_ble
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.device.hexOf
import nl.ergobuddy.device.shortId
import nl.ergobuddy.device.unhex
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

// The iOS Bluetooth transport. CoreBluetooth lives in Swift (iosApp/Sources/Ble/SwiftBleBackend.swift, handed over through [BleBridge]); this file is the Kotlin side:
// it turns the bridge into scanning and per-device links ([IosGattLink], [IosErgometerSource], [IosHeartRateSource]) that use the same parsers, plans and queue of :core
// as Android. Only simple types cross the bridge (text, numbers, bytes as hex text), so there is no pointer interop. Everything runs on the main thread: Swift takes the
// phone time at the moment CoreBluetooth reports something (on its own queue), then moves to the main thread and calls these methods.

/** What the Swift side does (CoreBluetooth). Called on the main thread. Numbers are the raw values of `CBManagerAuthorization` and `CBManagerState`. */
interface IosBleBackend {
    /** 0 not determined, 1 restricted, 2 denied, 3 allowed. */
    fun authorization(): Int

    /** State of the central manager: -1 if it does not exist yet, else 0 unknown, 1 resetting, 2 unsupported, 3 unauthorized, 4 powered off, 5 powered on. */
    fun state(): Int

    /** Creates the central manager (the first time that asks the user for permission) and reports to `callbacks`. */
    fun start(callbacks: IosBleCallbacks)

    /** Scans without a service filter; every advertisement is reported with the services it carries. */
    fun startScan()
    fun stopScan()

    /** Starts connecting to a device (by the identifier from the scan); false if that cannot be done now (Bluetooth not on, unknown device). */
    fun connect(address: String): Boolean

    /** Disconnects; afterwards nothing of this device is reported any more. */
    fun cancel(address: String)

    /** Starts an operation (`kind` 0 read, 1 write with response, 2 notifications on); false if it cannot start. `valueHex` is the value to write. */
    fun operate(address: String, kind: Int, uuid: String, valueHex: String): Boolean
}

/** What Kotlin hears from the Swift side. Called on the main thread. UUIDs are lower-case 128-bit text. */
interface IosBleCallbacks {
    fun stateChanged(state: Int)

    /** The device is connected; Swift now discovers its services and characteristics. */
    fun connected(address: String)
    fun found(address: String, name: String?, rssi: Int, services: List<String>)

    /** Services and characteristics of the device are discovered. */
    fun ready(address: String, characteristics: List<String>)

    /** `reason` 0 lost, 1 could not connect, 2 discovery failed; `code` the platform error code (0 for none). `nanos` is the phone time of the event. */
    fun down(address: String, nanos: Long, reason: Int, code: Int)
    /** `code` is the platform error code of a failed operation (0 for none): CBATTError 5 and 15 mean the device wants an authenticated or encrypted link. */
    fun opDone(address: String, kind: Int, uuid: String, success: Boolean, code: Int)
    fun value(address: String, uuid: String, valueHex: String, nanos: Long, isRead: Boolean)
}

/** Where the Swift side puts its implementation (`BleBridge.shared.backend = SwiftBleBackend()`). Without it (tests, a build without the bridge) there is no Bluetooth. */
object BleBridge {
    var backend: IosBleBackend? = null
}

/** Dutch text from the shared resources for non-composable code; called on the main thread, the resources are tiny. */
internal fun str(res: StringResource, vararg args: Any): String = runBlocking { getString(res, *args) }

/** What one device on the bridge hears (the part of [IosBleCallbacks] that belongs to an address). */
internal interface IosLinkHandler {
    /** The device is connected; its services are being discovered. */
    fun connected()
    fun ready(characteristics: Set<String>)
    fun down(nanos: Long, reason: Int, code: Int)
    fun opDone(kind: Int, uuid: String, success: Boolean, code: Int)
    fun value(uuid: String, value: ByteArray, nanos: Long, isRead: Boolean)
}

/** The listener of a running scan. */
internal interface IosScanListener {
    fun onResult(address: String, name: String?, rssi: Int, services: List<String>)

    /** The scan cannot run: Bluetooth is off, not allowed or not there. */
    fun onBlocked(state: ErgConnState)
}

/** The central manager of the app: routes the callbacks of the bridge to the scan and to the devices, and knows the permission and state. */
internal object IosBle : IosBleCallbacks {
    private var started = false
    private val links = HashMap<String, IosLinkHandler>()
    private var scanListener: IosScanListener? = null
    private var scanRunning = false
    private var afterPoweredOn: (() -> Unit)? = null
    private var afterStateKnown: (() -> Unit)? = null

    val backend: IosBleBackend? get() = BleBridge.backend

    /** Creates the central manager if that was not done yet (the first time this asks for the Bluetooth permission). False without a Swift backend. */
    fun ensureStarted(): Boolean {
        val b = backend ?: return false
        if (!started) { started = true; b.start(this) }
        return true
    }

    /** 0 not determined, 1 restricted, 2 denied, 3 allowed; 1 without a backend. */
    fun authorization(): Int = backend?.authorization() ?: 1

    /**
     * Why Bluetooth is not possible right now, or null. Not yet asked and not yet known count as possible: starting the manager asks for permission, and a block
     * is reported as soon as it is known (see [startScan]), so a first scan needs no separate permission step.
     */
    fun blocker(): ErgConnState? {
        val b = backend ?: return ErgConnState.Failed(str(Res.string.ble_err_no_ble))
        when (b.authorization()) {
            1, 2 -> return ErgConnState.NoPermission
            0 -> return null
        }
        ensureStarted()
        return blockOfState(b.state())
    }

    private fun blockOfState(state: Int): ErgConnState? = when (state) {
        2 -> ErgConnState.Failed(str(Res.string.ble_err_no_ble))
        3 -> ErgConnState.NoPermission
        4 -> ErgConnState.BluetoothOff
        else -> null
    }

    /** Asks for the permission (by starting the manager) and calls [action] once the state is known; at once when the answer is already there. */
    fun requestPermission(action: () -> Unit) {
        val b = backend
        if (b == null || b.authorization() != 0) { action(); return }
        afterStateKnown = action
        ensureStarted()
    }

    fun startScan(listener: IosScanListener) {
        stopScan()
        scanListener = listener
        if (!ensureStarted()) { fireBlocked(ErgConnState.Failed(str(Res.string.ble_err_no_ble))); return }
        evaluateScan()
    }

    fun stopScan() {
        if (scanRunning) { scanRunning = false; backend?.stopScan() }
        scanListener = null
    }

    private fun fireBlocked(state: ErgConnState) {
        val l = scanListener
        scanListener = null
        l?.onBlocked(state)
    }

    /** Starts the pending scan when Bluetooth is on, reports a block, or keeps waiting while the state is not known yet. */
    private fun evaluateScan() {
        val b = backend ?: return
        if (scanListener == null || scanRunning) return
        val auth = b.authorization()
        if (auth == 1 || auth == 2) { fireBlocked(ErgConnState.NoPermission); return }
        val st = b.state()
        if (st == 5) { scanRunning = true; b.startScan(); return }
        blockOfState(st)?.let { fireBlocked(it) }
    }

    fun register(address: String, handler: IosLinkHandler) { links[address] = handler }
    fun unregister(address: String, handler: IosLinkHandler) { if (links[address] === handler) links.remove(address) }

    // ---- IosBleCallbacks (from Swift, on the main thread) ----
    override fun stateChanged(state: Int) {
        if (state != 0 && state != 1) afterStateKnown?.let { afterStateKnown = null; it() }
        if (state == 5) afterPoweredOn?.let { afterPoweredOn = null; it() }
        if (scanRunning && state != 5) scanRunning = false // the scan ended with Bluetooth
        evaluateScan()
    }

    override fun found(address: String, name: String?, rssi: Int, services: List<String>) { scanListener?.onResult(address, name, rssi, services) }
    override fun connected(address: String) { links[address]?.connected() }
    override fun ready(address: String, characteristics: List<String>) { links[address]?.ready(characteristics.toSet()) }
    override fun down(address: String, nanos: Long, reason: Int, code: Int) { links[address]?.down(nanos, reason, code) }
    override fun opDone(address: String, kind: Int, uuid: String, success: Boolean, code: Int) { links[address]?.opDone(kind, uuid, success, code) }
    override fun value(address: String, uuid: String, valueHex: String, nanos: Long, isRead: Boolean) { links[address]?.value(uuid, unhex(valueHex), nanos, isRead) }
}
