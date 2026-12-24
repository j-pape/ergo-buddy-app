package nl.ergobuddy.ios

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.ble.BleServices
import nl.ergobuddy.core.ble.ScanController
import nl.ergobuddy.core.ble.ScanDecision
import nl.ergobuddy.device.ScanPort
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ErgConnState
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * BLE scan for ergometers and heart rate straps on iOS, the same rules as `BleScanner` on Android: no service filter, every advertisement is classified in code (service
 * UUIDs from the advertisement, else a conservative name match, see [BleServices.detectKind]); only recognised devices are kept, everything else is dropped at once.
 * The address is the identifier CoreBluetooth gives (a UUID per phone, not a hardware address). iOS has no limit on scan starts like Android; the [ScanController]
 * is used for its "a request during a running scan extends it" rule.
 */
internal class IosScanner(private val clock: () -> Long = { (NSDate().timeIntervalSince1970 * 1000).toLong() }) : ScanPort {
    private val controller = ScanController(clock)
    private val found = LinkedHashMap<String, ScannedDevice>()
    private val _results = MutableStateFlow<List<ScannedDevice>>(emptyList())
    override val results: StateFlow<List<ScannedDevice>> = _results
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state
    private var cancelStop: (() -> Unit)? = null
    private var running = false

    override fun start(timeoutMs: Long) {
        IosBle.blocker()?.let { _state.value = it; return }
        when (val d = controller.request(timeoutMs)) {
            ScanDecision.Extend -> {
                cancelStop?.invoke()
                cancelStop = postDelayed(controller.runningUntilMs!! - clock()) { stop() }
                return
            }
            is ScanDecision.TooFrequent -> { _state.value = ErgConnState.ScanTooFrequent(((d.retryAfterMs + 999) / 1000).toInt().coerceAtLeast(1)); return }
            ScanDecision.Start -> Unit
        }
        found.clear()
        _results.value = emptyList()
        running = true
        _state.value = ErgConnState.Scanning
        IosBle.startScan(object : IosScanListener {
            override fun onResult(address: String, name: String?, rssi: Int, services: List<String>) {
                val kind = BleServices.detectKind(services, name) ?: return // not ours: dropped, nothing kept
                found[address] = ScannedDevice(address, name, kind, rssi)
                _results.value = found.values.sortedByDescending { it.rssi }
            }

            override fun onBlocked(state: ErgConnState) {
                running = false
                controller.startFailed()
                cancelStop?.invoke(); cancelStop = null
                _state.value = state
            }
        })
        cancelStop?.invoke()
        cancelStop = postDelayed(timeoutMs) { stop() }
    }

    override fun stop() {
        cancelStop?.invoke(); cancelStop = null
        controller.stopped()
        if (running) { running = false; IosBle.stopScan() }
        if (_state.value == ErgConnState.Scanning) _state.value = ErgConnState.Idle
    }
}
