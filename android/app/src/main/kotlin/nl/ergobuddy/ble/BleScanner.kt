package nl.ergobuddy.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.ble.BleServices
import nl.ergobuddy.core.ble.ScanController
import nl.ergobuddy.core.ble.ScanDecision
import nl.ergobuddy.core.ble.ScanFailure
import nl.ergobuddy.core.ble.ScanStats
import nl.ergobuddy.device.ScanPort
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_scan_failed

/**
 * BLE scan for ergometers and heart rate straps. It scans WITHOUT a hardware service filter and classifies every advertisement in code (service UUID, else
 * a conservative name match, see [BleServices.detectKind]): a device that does not put its service in the advertisement is still found. Only recognised
 * devices are kept; everything else is dropped immediately (only counted, never stored or logged by name or address).
 *
 * Android limits scan starts (about 5 per 30 s): a request during a running scan extends it ([ScanController]); starts beyond the limit are refused with
 * [ErgConnState.ScanTooFrequent]. Scanning only; connecting is done by the sources.
 */
@SuppressLint("MissingPermission")
class BleScanner(private val context: Context, private val clock: () -> Long = System::currentTimeMillis) : ScanPort {
    private val handler = Handler(Looper.getMainLooper())
    private val controller = ScanController(clock)
    private val found = LinkedHashMap<String, ScannedDevice>()
    private val _results = MutableStateFlow<List<ScannedDevice>>(emptyList())
    override val results: StateFlow<List<ScannedDevice>> = _results
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state
    private var callback: ScanCallback? = null
    private var stats = ScanStats()
    private val stopRunnable = Runnable { stop() }
    private val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    override fun start(timeoutMs: Long) {
        BlePrerequisites.blocker(context)?.let { _state.value = it; return }
        when (val d = controller.request(timeoutMs)) {
            ScanDecision.Extend -> {
                // keep the running scan, only move its end
                handler.removeCallbacks(stopRunnable)
                handler.postDelayed(stopRunnable, controller.runningUntilMs!! - clock())
                return
            }
            is ScanDecision.TooFrequent -> {
                _state.value = ErgConnState.ScanTooFrequent(((d.retryAfterMs + 999) / 1000).toInt().coerceAtLeast(1))
                return
            }
            ScanDecision.Start -> Unit
        }
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner
        if (scanner == null) { controller.startFailed(); _state.value = ErgConnState.BluetoothOff; return }
        found.clear()
        _results.value = emptyList()
        stats = ScanStats()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val uuids = record?.serviceUuids?.map { it.uuid.toString() } ?: emptyList()
                val kind = BleServices.detectKind(uuids, name)
                stats.seen(kind)
                if (kind == null) return // not ours: dropped, nothing kept
                found[result.device.address] = ScannedDevice(result.device.address, name, kind, result.rssi)
                _results.value = found.values.sortedByDescending { it.rssi }
            }

            override fun onScanFailed(errorCode: Int) {
                stats.errorCode = errorCode
                callback = null
                controller.startFailed()
                handler.removeCallbacks(stopRunnable)
                _state.value = if (ScanFailure.isTooFrequent(errorCode)) ErgConnState.ScanTooFrequent(30)
                else ErgConnState.Failed(str(Res.string.ble_err_scan_failed, errorCode))
                logStats()
            }
        }
        callback = cb
        try {
            // no filters: classify in code. setLegacy(false) also reports extended advertisements.
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setLegacy(false).build(), cb)
            _state.value = ErgConnState.Scanning
            handler.postDelayed(stopRunnable, timeoutMs)
        } catch (e: SecurityException) {
            callback = null
            controller.startFailed()
            _state.value = ErgConnState.NoPermission
        }
    }

    override fun stop() {
        handler.removeCallbacks(stopRunnable)
        val cb = callback
        controller.stopped()
        if (cb == null) {
            if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
            return
        }
        callback = null
        try { (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
        logStats()
    }

    /** Debug builds only: counts, no names or addresses. */
    private fun logStats() {
        if (debuggable) Log.d(TAG, "scan ended: ${stats.summary()}")
    }

    private companion object { const val TAG = "BleScanner" }
}
