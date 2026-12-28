package nl.ergobuddy.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateSource

/** A device found while scanning. */
data class ScannedDevice(val address: String, val name: String?, val kind: BleDeviceKind, val rssi: Int) {
    /** Not seen in a scan, only known to the phone (a bonded device): there is no signal strength. */
    val seenNearby: Boolean get() = rssi != NO_RSSI

    companion object {
        const val NO_RSSI = -127
    }
}

/** Finding a remembered device among scan results: by address, else by name (straps use a random address that can change; their name carries a serial number). */
object DeviceMatch {
    fun find(known: KnownDevice, scanned: List<ScannedDevice>): ScannedDevice? =
        scanned.firstOrNull { it.address == known.address }
            ?: scanned.firstOrNull { it.kind == known.kind && it.name != null && it.name == known.name }
}

/** A device the user used before ("last used devices"). Matches the planned `DeviceEntity` (address, name, kind, lastSeen). */
data class KnownDevice(val address: String, val name: String, val kind: BleDeviceKind, val lastSeenMs: Long)

/** Connection of one device, by address. */
data class DeviceConnection(val address: String, val name: String, val kind: BleDeviceKind, val state: ErgConnState)

/** Remembers the devices that were used. The UI layer can back this with the database; [InMemoryDeviceStore] is the default. */
interface DeviceStore {
    suspend fun all(): List<KnownDevice>
    suspend fun save(device: KnownDevice)
    suspend fun forget(address: String)
}

class InMemoryDeviceStore : DeviceStore {
    private val devices = LinkedHashMap<String, KnownDevice>()
    override suspend fun all(): List<KnownDevice> = devices.values.sortedByDescending { it.lastSeenMs }
    override suspend fun save(device: KnownDevice) { devices[device.address] = device }
    override suspend fun forget(address: String) { devices.remove(address) }
}

/**
 * Scanning for and connecting to Bluetooth devices (ergometers and heart rate straps). Connections outlive screens: the workout takes the connected
 * sources from here. Android implementation in `:app`.
 */
interface DeviceManager {
    /** Idle, Scanning, BluetoothOff, NoPermission or Failed. */
    val scanState: StateFlow<ErgConnState>

    /** Devices found by the current scan, strongest signal first; only ergometers (FTMS, PM5) and heart rate straps. */
    val scanResults: StateFlow<List<ScannedDevice>>

    /** Current connections by address. */
    val connections: StateFlow<Map<String, DeviceConnection>>

    /** Runtime permissions that are still missing for scanning and connecting (empty = fine). */
    fun missingPermissions(): List<String>

    /**
     * Starts scanning for 30 s by default. A request while a scan runs extends that scan (it is not restarted: Android limits scan starts);
     * [scanState] becomes [ErgConnState.ScanTooFrequent] when the limit is hit.
     */
    fun startScan(timeoutMs: Long = 30_000)
    fun stopScan()

    /** Connects (and keeps reconnecting with backoff) and remembers the device in the [DeviceStore]. Replaces a connection of the same role (ergometer or strap). */
    fun connect(device: ScannedDevice)
    /**
     * Connects to a remembered device. When it is not in the scan results the manager first looks for it by address or name (a strap can change its address);
     * if it is still not seen it connects with `autoConnect` so the phone waits until the device wakes up. [giveUpAfterMs] ends the wait with a message
     * (the settings screen); null waits for ever (a workout that starts with the device switched off).
     */
    fun connect(device: KnownDevice, giveUpAfterMs: Long? = null)

    /** A workout takes over the connections: a device that has not shown up yet is waited for without a time limit (no give-up timer from Settings). */
    fun keepConnecting()

    /** Recognised devices the phone knows from earlier (bonded or cached), whether or not they are nearby now. */
    fun phoneKnownDevices(): List<ScannedDevice>
    fun disconnect(address: String)

    /** The ergometer to use for a workout: the connected or connecting real ergometer, if any. */
    fun ergometerSource(): ErgometerSource?

    /** The heart rate strap to use for a workout, if any. */
    fun heartRateSource(): HeartRateSource?

    /** Devices used before, most recent first. */
    suspend fun knownDevices(): List<KnownDevice>
}

/** Does nothing; for previews, tests and platforms without Bluetooth support yet. */
class NoDeviceManager : DeviceManager {
    override val scanState: StateFlow<ErgConnState> = MutableStateFlow(ErgConnState.Idle)
    override val scanResults: StateFlow<List<ScannedDevice>> = MutableStateFlow(emptyList())
    override val connections: StateFlow<Map<String, DeviceConnection>> = MutableStateFlow(emptyMap())
    override fun missingPermissions(): List<String> = emptyList()
    override fun startScan(timeoutMs: Long) = Unit
    override fun phoneKnownDevices(): List<ScannedDevice> = emptyList()
    override fun keepConnecting() = Unit
    override fun stopScan() = Unit
    override fun connect(device: ScannedDevice) = Unit
    override fun connect(device: KnownDevice, giveUpAfterMs: Long?) = Unit
    override fun disconnect(address: String) = Unit
    override fun ergometerSource(): ErgometerSource? = null
    override fun heartRateSource(): HeartRateSource? = null
    override suspend fun knownDevices(): List<KnownDevice> = emptyList()
}

/** Which sources a workout starts with. [demo] is set when the simulated rower is used (it can be steered from the debug panel). */
class WorkoutSources(
    val ergometer: ErgometerSource,
    val heartRate: HeartRateSource?,
    val demo: nl.ergobuddy.erg.DemoErgometerSource?,
    /** The advertised name of the rowing machine, when it is a real one; a game stores it as the kind of machine. */
    val ergometerName: String? = null,
)

/** How the workout picks its sources. */
enum class SourceChoice { DEMO, CONNECTED_DEVICE, REMEMBERED_DEVICE }

object SourceSelection {
    /**
     * [forceDemo] (the "demo workout" button) always gives the demo. Otherwise a connected or connecting real ergometer is used, else a remembered
     * ergometer (to be connected now), else the demo.
     */
    fun choose(forceDemo: Boolean, hasActiveErgometer: Boolean, remembered: List<KnownDevice>): SourceChoice = when {
        forceDemo -> SourceChoice.DEMO
        hasActiveErgometer -> SourceChoice.CONNECTED_DEVICE
        remembered.any { it.kind != BleDeviceKind.HEART_RATE } -> SourceChoice.REMEMBERED_DEVICE
        else -> SourceChoice.DEMO
    }
}

/** Creates the sources for a workout from the device manager, the device store and the demo. */
class WorkoutSourceProvider(
    private val devices: DeviceManager,
    private val demoFactory: (kotlinx.coroutines.CoroutineScope) -> nl.ergobuddy.erg.DemoErgometerSource = { nl.ergobuddy.erg.DemoErgometerSource.live(it) },
) {
    suspend fun create(scope: kotlinx.coroutines.CoroutineScope, forceDemo: Boolean): WorkoutSources {
        val known = devices.knownDevices()
        val choice = SourceSelection.choose(forceDemo, devices.ergometerSource() != null, known)
        if (choice == SourceChoice.DEMO) {
            val demo = demoFactory(scope)
            return WorkoutSources(demo, null, demo)
        }
        // a remembered ergometer: the manager registers its source at once (state Connecting), so it is there right after this call
        if (choice == SourceChoice.REMEMBERED_DEVICE) known.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }?.let { devices.connect(it) }
        // the strap used before comes back too, whether the rower was connected already or not
        if (devices.heartRateSource() == null) known.firstOrNull { it.kind == BleDeviceKind.HEART_RATE }?.let { devices.connect(it) }
        devices.keepConnecting() // a workout waits for a sleeping device for as long as it takes
        val erg = checkNotNull(devices.ergometerSource()) { "the device manager did not register a source for the chosen ergometer" }
        val name = devices.connections.value.values.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }?.name
            ?: known.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }?.name
        return WorkoutSources(erg, devices.heartRateSource(), null, name)
    }
}
