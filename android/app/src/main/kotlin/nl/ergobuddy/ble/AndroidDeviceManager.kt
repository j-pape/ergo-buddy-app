package nl.ergobuddy.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.ble.BleServices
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
import java.io.File

/**
 * Android [DeviceManager]: scanning ([BleScanner]) and the Bluetooth sources, with the connection logic (roles, resolving a remembered device, give-up)
 * in the platform independent [ConnectionCoordinator]. Connections live as long as this object (the app process), so a workout started later can
 * pick them up. Must be used from the main thread.
 */
class AndroidDeviceManager(
    context: Context,
    private val store: DeviceStore,
    clock: () -> Long = System::currentTimeMillis,
) : DeviceManager {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanner = BleScanner(appContext)
    private val logDir = File(appContext.filesDir, "erg-logs")

    private val factory = object : SourceFactory {
        override fun ergometer(address: String, name: String, kind: ErgDeviceKind, autoConnect: Boolean): ErgometerSource =
            BleErgometerSource(appContext, address, name, kind, logDir, autoConnect = autoConnect)

        override fun heartRate(address: String, name: String, autoConnect: Boolean): HeartRateSource =
            BleHeartRateSource(appContext, address, name, logDir, autoConnect = autoConnect)
    }
    private val coordinator = ConnectionCoordinator(scope, scanner, factory, store, { kind -> str(if (kind == nl.ergobuddy.core.ble.BleDeviceKind.HEART_RATE) Res.string.ble_err_wait_timeout_strap else Res.string.ble_err_wait_timeout) }, clock)

    override val scanState: StateFlow<ErgConnState> = scanner.state
    override val scanResults: StateFlow<List<ScannedDevice>> = scanner.results
    override val connections: StateFlow<Map<String, DeviceConnection>> = coordinator.connections

    override fun missingPermissions(): List<String> = BlePrerequisites.missingPermissions(appContext, Build.VERSION.SDK_INT)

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

    @SuppressLint("MissingPermission")
    override fun phoneKnownDevices(): List<ScannedDevice> {
        if (missingPermissions().isNotEmpty()) return emptyList()
        val adapter = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().mapNotNull { d ->
                val name = d.name
                val kind = BleServices.detectKind(d.uuids?.map { it.uuid.toString() } ?: emptyList(), name) ?: return@mapNotNull null
                ScannedDevice(d.address, name, kind, ScannedDevice.NO_RSSI)
            }
        } catch (e: SecurityException) {
            emptyList()
        }
    }
}
