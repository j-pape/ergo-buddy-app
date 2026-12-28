package nl.ergobuddy.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateCapabilities
import nl.ergobuddy.erg.HeartRateReading
import nl.ergobuddy.erg.HeartRateSource

/** The scanner as the coordinator needs it (implemented by the Android scanner, faked in tests). */
interface ScanPort {
    val state: StateFlow<ErgConnState>
    val results: StateFlow<List<ScannedDevice>>
    fun start(timeoutMs: Long)
    fun stop()
}

/** Creates the real Bluetooth sources. */
interface SourceFactory {
    fun ergometer(address: String, name: String, kind: ErgDeviceKind, autoConnect: Boolean): ErgometerSource
    fun heartRate(address: String, name: String, autoConnect: Boolean): HeartRateSource
}

/** A source that is there at once (state Connecting) and is backed by the real source as soon as the device has been found. */
private interface RoleSlot {
    val state: StateFlow<ErgConnState>
    fun attach(delegate: Any)

    /** A new attempt starts: show Connecting again. */
    fun markConnecting()
    /** Drops the real source (disconnecting it) but keeps the slot. */
    fun detach()
    fun fail(reason: String)
    /** Ends the slot for good (the user disconnected or forgot the device). */
    fun close()
}

private class ErgSlot(
    override val kind: ErgDeviceKind,
    private val scope: CoroutineScope,
    private val onConnect: () -> Unit,
    private val onDisconnect: () -> Unit,
) : ErgometerSource, RoleSlot {
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Connecting)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _caps = MutableStateFlow(ErgCapabilities.of(kind))
    override val capabilities: StateFlow<ErgCapabilities> = _caps.asStateFlow()
    private val _events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 8192)
    override val events: Flow<ErgEvent> = _events.asSharedFlow()
    private var delegate: ErgometerSource? = null
    private val jobs = ArrayList<Job>()
    private var closed = false

    override fun attach(delegate: Any) {
        detach()
        val d = delegate as ErgometerSource
        this.delegate = d
        // collect before the delegate connects: it has no replay
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.events.collect { _events.tryEmit(it) } }
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.state.collect { _state.value = it } }
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.capabilities.collect { _caps.value = it } }
        d.connect()
    }

    override fun detach() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        delegate?.disconnect()
        delegate = null
    }

    override fun markConnecting() { _state.value = ErgConnState.Connecting }

    override fun fail(reason: String) { detach(); _state.value = ErgConnState.Failed(reason) }

    override fun close() { closed = true; detach(); _state.value = ErgConnState.Idle }

    /** (Re)connect: the real source when there is one (idempotent), else search for the device again. */
    override fun connect() {
        if (closed) return
        delegate?.connect() ?: onConnect()
    }

    /** Stops the link but keeps the slot, so [connect] can start again ("Opnieuw zoeken"). */
    override fun disconnect() {
        if (closed) return
        onDisconnect()
        detach()
        _state.value = ErgConnState.Idle
    }
}

private class HrSlot(
    private val scope: CoroutineScope,
    private val onConnect: () -> Unit,
    private val onDisconnect: () -> Unit,
) : HeartRateSource, RoleSlot {
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Connecting)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _caps = MutableStateFlow(HeartRateCapabilities(sensorContact = false, rrIntervals = false))
    override val capabilities: StateFlow<HeartRateCapabilities> = _caps.asStateFlow()
    private val _readings = MutableSharedFlow<HeartRateReading>(extraBufferCapacity = 256)
    override val readings: Flow<HeartRateReading> = _readings.asSharedFlow()
    private var delegate: HeartRateSource? = null
    private val jobs = ArrayList<Job>()
    private var closed = false

    override fun attach(delegate: Any) {
        detach()
        val d = delegate as HeartRateSource
        this.delegate = d
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.readings.collect { _readings.tryEmit(it) } }
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.state.collect { _state.value = it } }
        jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { d.capabilities.collect { _caps.value = it } }
        d.connect()
    }

    override fun detach() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        delegate?.disconnect()
        delegate = null
    }

    override fun markConnecting() { _state.value = ErgConnState.Connecting }
    override fun fail(reason: String) { detach(); _state.value = ErgConnState.Failed(reason) }
    override fun close() { closed = true; detach(); _state.value = ErgConnState.Idle }
    override fun connect() { if (!closed) delegate?.connect() ?: onConnect() }
    override fun disconnect() { if (closed) return; onDisconnect(); detach(); _state.value = ErgConnState.Idle }
}

/**
 * The connections of the app: one ergometer and one heart rate strap ("roles"). Pure Kotlin with an injected scope, scanner and source factory, so the
 * timing (resolving a remembered device, giving up, cancelling) is tested on the JVM with virtual time.
 *
 * - A role's source is registered **immediately** in state Connecting (a slot); the real source is attached as soon as the device is found. A workout
 *   that picks the source up right after [connectKnown] therefore never falls back to the demo.
 * - **Resolving** a remembered device: in the scan results by address, else by name; else scan up to [resolveMs]; else connect with `autoConnect`.
 *   One resolve job per role; it is cancelled by [disconnect], by connecting another device of the same role, and a second tap does not start another.
 * - The scan is stopped after a connect only when no other resolve is pending, and [stopScanUnlessResolving] (a screen closing) does not end a resolve.
 * - The give-up timer (45 s from Settings) belongs to the slot; [keepConnecting] (a workout takes over) cancels it.
 */
class ConnectionCoordinator(
    private val scope: CoroutineScope,
    private val scan: ScanPort,
    private val factory: SourceFactory,
    private val store: DeviceStore,
    /** The message when a device was not found in time; gets the kind that was waited for (the PM5 hint does not belong with a heart rate strap). */
    private val waitTimeoutMessage: (BleDeviceKind) -> String,
    private val clock: () -> Long = { 0L },
    private val resolveMs: Long = 10_000,
) {
    private val _connections = MutableStateFlow<Map<String, DeviceConnection>>(emptyMap())
    val connections: StateFlow<Map<String, DeviceConnection>> = _connections.asStateFlow()

    private inner class Role {
        var target: KnownDevice? = null
        var resolve = false
        var giveUpMs: Long? = null
        var slot: RoleSlot? = null
        var ergSlot: ErgSlot? = null
        var hrSlot: HrSlot? = null
        var resolveJob: Job? = null
        var giveUpJob: Job? = null
        var stateJob: Job? = null
    }

    private val ergRole = Role()
    private val hrRole = Role()

    fun ergometerSource(): ErgometerSource? = ergRole.ergSlot
    fun heartRateSource(): HeartRateSource? = hrRole.hrSlot

    private fun roleOf(kind: BleDeviceKind) = if (kind == BleDeviceKind.HEART_RATE) hrRole else ergRole

    private fun resolvePending(except: Role? = null): Boolean = listOf(ergRole, hrRole).any { it !== except && it.resolveJob?.isActive == true }

    /** True while a remembered device is still being looked for (a screen closing must not stop that search). */
    fun hasPendingResolve(): Boolean = resolvePending()

    fun connectScanned(device: ScannedDevice) =
        begin(KnownDevice(device.address, device.name ?: device.address, device.kind, clock()), resolve = false, giveUpMs = null)

    fun connectKnown(device: KnownDevice, giveUpAfterMs: Long?) = begin(device, resolve = true, giveUpMs = giveUpAfterMs)

    private fun begin(device: KnownDevice, resolve: Boolean, giveUpMs: Long?) {
        val role = roleOf(device.kind)
        val current = role.target
        if (current != null && current.address == device.address && role.slot != null) {
            // the same device again: a second tap while it is connecting or connected does nothing; after a failure it starts again
            val st = role.slot!!.state.value
            if (st is ErgConnState.Connecting || st is ErgConnState.Connected || st is ErgConnState.Reconnecting) return
            role.giveUpMs = giveUpMs
            if (device.kind == BleDeviceKind.HEART_RATE) role.hrSlot?.connect() else role.ergSlot?.connect()
            return
        }
        closeRole(role)
        role.target = device
        role.resolve = resolve
        role.giveUpMs = giveUpMs
        if (device.kind == BleDeviceKind.HEART_RATE) {
            val s = HrSlot(scope, { startFlow(role) }, { cancelJobs(role) })
            role.hrSlot = s; role.slot = s
        } else {
            val s = ErgSlot(if (device.kind == BleDeviceKind.PM5) ErgDeviceKind.PM5 else ErgDeviceKind.FTMS_ROWER, scope, { startFlow(role) }, { cancelJobs(role) })
            role.ergSlot = s; role.slot = s
        }
        val slot = role.slot!!
        track(device.address, device.name, device.kind, ErgConnState.Connecting)
        role.stateJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            slot.state.collect { st -> role.target?.let { track(it.address, it.name, it.kind, st) } }
        }
        startFlow(role)
    }

    private fun startFlow(role: Role) {
        val t = role.target ?: return
        val slot = role.slot ?: return
        role.resolveJob?.cancel()
        if (slot.state.value !is ErgConnState.Connecting) slot.markConnecting()
        role.resolveJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (!role.resolve) {
                startDelegate(role, t.address, t.name, autoConnect = false)
                return@launch
            }
            val found = DeviceMatch.find(t, scan.results.value) ?: scanFor(t)
            if (found != null) startDelegate(role, found.address, found.name ?: t.name, autoConnect = false)
            else startDelegate(role, t.address, t.name, autoConnect = true)
        }
    }

    private suspend fun scanFor(t: KnownDevice): ScannedDevice? {
        scan.start(resolveMs)
        if (scan.state.value != ErgConnState.Scanning) return null // refused (too frequent, Bluetooth off...): fall back to autoConnect
        val results = withTimeoutOrNull(resolveMs) { scan.results.first { DeviceMatch.find(t, it) != null } } ?: return null
        return DeviceMatch.find(t, results)
    }

    private fun startDelegate(role: Role, address: String, name: String, autoConnect: Boolean) {
        val t = role.target ?: return
        val slot = role.slot ?: return
        val oldAddress = t.address
        if (address != oldAddress) {
            // the device turned up under another address (a strap): replace the remembered one
            role.target = t.copy(address = address, name = name)
            _connections.update { it - oldAddress }
            track(address, name, t.kind, slot.state.value)
            scope.launch { store.forget(oldAddress) }
        }
        val delegate: Any = if (t.kind == BleDeviceKind.HEART_RATE) factory.heartRate(address, name, autoConnect)
        else factory.ergometer(address, name, if (t.kind == BleDeviceKind.PM5) ErgDeviceKind.PM5 else ErgDeviceKind.FTMS_ROWER, autoConnect)
        slot.attach(delegate)
        scope.launch { store.save(KnownDevice(address, name, t.kind, clock())) }
        if (autoConnect) armGiveUp(role)
        // connecting while scanning disturbs the connection; but another device may still be looked for
        if (!resolvePending(except = role)) scan.stop()
    }

    private fun armGiveUp(role: Role) {
        val ms = role.giveUpMs ?: return
        val slot = role.slot ?: return
        role.giveUpJob?.cancel()
        role.giveUpJob = scope.launch {
            val connected = withTimeoutOrNull(ms) { slot.state.first { it is ErgConnState.Connected } }
            if (connected == null) slot.fail(waitTimeoutMessage(role.target?.kind ?: BleDeviceKind.FTMS_ROWER))
        }
    }

    /** A workout takes over the connections: a device that has not shown up yet is waited for without a time limit. */
    fun keepConnecting() {
        for (role in listOf(ergRole, hrRole)) {
            role.giveUpMs = null
            role.giveUpJob?.cancel()
            role.giveUpJob = null
        }
    }

    fun disconnect(address: String) {
        for (role in listOf(ergRole, hrRole)) {
            if (role.target?.address == address) closeRole(role)
        }
        _connections.update { it - address }
    }

    /** A screen closing must not end a resolve that is looking for a device. */
    fun stopScanUnlessResolving() {
        if (!resolvePending()) scan.stop()
    }

    private fun cancelJobs(role: Role) {
        role.resolveJob?.cancel(); role.resolveJob = null
        role.giveUpJob?.cancel(); role.giveUpJob = null
    }

    private fun closeRole(role: Role) {
        cancelJobs(role)
        role.stateJob?.cancel(); role.stateJob = null
        role.slot?.close()
        role.target?.let { t -> _connections.update { it - t.address } }
        role.slot = null; role.ergSlot = null; role.hrSlot = null; role.target = null
    }

    private fun track(address: String, name: String, kind: BleDeviceKind, state: ErgConnState) {
        _connections.update { it + (address to DeviceConnection(address, name, kind, state)) }
    }
}
