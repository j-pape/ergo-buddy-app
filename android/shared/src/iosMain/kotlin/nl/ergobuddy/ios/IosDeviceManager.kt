package nl.ergobuddy.ios

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.device.ConnectionCoordinator
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.DeviceStore
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.device.SourceFactory
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateSource
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_wait_timeout
import nl.ergobuddy.shared.resources.ble_err_wait_timeout_strap
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * iOS [DeviceManager]: scanning ([IosScanner]) and the Bluetooth sources, with the connection logic (roles, resolving a remembered device, give-up) in the platform
 * independent [ConnectionCoordinator], exactly as on Android. Must be used from the main thread.
 */
internal class IosDeviceManager(
    private val store: DeviceStore,
    clock: () -> Long = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
) : DeviceManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanner = IosScanner()

    private val factory = object : SourceFactory {
        override fun ergometer(address: String, name: String, kind: ErgDeviceKind, autoConnect: Boolean): ErgometerSource = IosErgometerSource(address, name, kind)
        override fun heartRate(address: String, name: String, autoConnect: Boolean): HeartRateSource = IosHeartRateSource(address, name)
    }
    private val coordinator = ConnectionCoordinator(scope, scanner, factory, store, { kind -> str(if (kind == nl.ergobuddy.core.ble.BleDeviceKind.HEART_RATE) Res.string.ble_err_wait_timeout_strap else Res.string.ble_err_wait_timeout) }, clock)

    override val scanState: StateFlow<ErgConnState> = scanner.state
    override val scanResults: StateFlow<List<ScannedDevice>> = scanner.results
    override val connections: StateFlow<Map<String, DeviceConnection>> = coordinator.connections

    /** iOS asks once; "bluetooth" stands for the denied or restricted permission (the user can only change it in Settings). */
    override fun missingPermissions(): List<String> = if (IosBle.authorization() in 1..2) listOf(BLUETOOTH_PERMISSION) else emptyList()

    override fun startScan(timeoutMs: Long) = scanner.start(timeoutMs)

    /** Leaving a screen stops a scan the user started, but never one that is looking for a remembered device. */
    override fun stopScan() = coordinator.stopScanUnlessResolving()

    override fun connect(device: ScannedDevice) = coordinator.connectScanned(device)
    override fun connect(device: KnownDevice, giveUpAfterMs: Long?) = coordinator.connectKnown(device, giveUpAfterMs)
    override fun disconnect(address: String) = coordinator.disconnect(address)
    override fun keepConnecting() = coordinator.keepConnecting()

    override fun ergometerSource(): ErgometerSource? = coordinator.ergometerSource()
    override fun heartRateSource(): HeartRateSource? = coordinator.heartRateSource()
    override suspend fun knownDevices(): List<KnownDevice> = store.all()

    /** iOS has no list of "bonded" devices an app can read. */
    override fun phoneKnownDevices(): List<ScannedDevice> = emptyList()

    companion object { const val BLUETOOTH_PERMISSION = "bluetooth" }
}
