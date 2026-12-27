package nl.ergobuddy.explore

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.ergobuddy.ble.RawLogWriter
import nl.ergobuddy.core.ble.RawLogFormat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Debug builds only. Finds the devices in range (a scan without a filter: names and signal strength, the address is kept inside and never shown) and explores
 * one with an [ExploreSession] over a [BluetoothGatt]. The link only connects, discovers, reads, enables notifications (the descriptor of the subscription is the
 * only thing ever written) and disconnects. Everything goes into a raw log `explore-raw-...` that "Deel ruwe logs" shares. All callbacks are moved to the main thread.
 */
@SuppressLint("MissingPermission")
class AndroidDeviceExplorer(private val context: Context, private val logDir: File) : DeviceExplorer {
    private val handler = Handler(Looper.getMainLooper())
    private val _ui = MutableStateFlow(ExploreUi())
    override val ui: StateFlow<ExploreUi> = _ui.asStateFlow()

    private class Seen(val device: BluetoothDevice, val name: String?, var rssi: Int, val services: List<String>)

    private val seen = LinkedHashMap<String, Seen>()
    private var scanCallback: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var session: ExploreSession? = null
    private var log: RawLogWriter? = null
    private val chars = HashMap<String, BluetoothGattCharacteristic>()
    private val ticker = object : Runnable {
        override fun run() {
            val s = session ?: return
            act(s.tick(now()))
            publish()
            if (s.phase != ExplorePhase.DONE && s.phase != ExplorePhase.FAILED) handler.postDelayed(this, 250)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun nanos() = SystemClock.elapsedRealtimeNanos()

    private val formats = object : ExploreLogLines {
        override fun note(now: Long, text: String) = RawLogFormat.note(nanos(), text)
        override fun characteristic(service: String, uuid: String, properties: List<String>) = RawLogFormat.characteristic(service, uuid, properties)
        override fun read(now: Long, uuid: String, bytes: ByteArray?) = RawLogFormat.readValue(nanos(), uuid, bytes)
        override fun notification(now: Long, uuid: String, bytes: ByteArray) = RawLogFormat.notification(nanos(), uuid, bytes)
    }

    override fun scan() {
        cancel()
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner
        if (scanner == null) { _ui.value = ExploreUi(ExploreStage.LIST); return }
        seen.clear()
        _ui.value = ExploreUi(ExploreStage.SCANNING)
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val services = record?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
                val key = result.device.address
                val s = seen[key]
                if (s == null) seen[key] = Seen(result.device, name, result.rssi, services) else s.rssi = result.rssi
            }
        }
        scanCallback = cb
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: Exception) {
            scanCallback = null
            _ui.value = ExploreUi(ExploreStage.LIST)
            return
        }
        handler.postDelayed({ endScan(scanner, cb) }, SCAN_MS)
    }

    private fun endScan(scanner: android.bluetooth.le.BluetoothLeScanner, cb: ScanCallback) {
        if (scanCallback !== cb) return
        scanCallback = null
        runCatching { scanner.stopScan(cb) }
        // the strongest first; the address is only the key inside this class
        val list = seen.entries.sortedByDescending { it.value.rssi }.take(MAX_LIST).map { ExploreDeviceUi(it.key, it.value.name, it.value.rssi) }
        _ui.value = ExploreUi(ExploreStage.LIST, devices = list)
    }

    override fun explore(id: String) {
        val s = seen[id] ?: return
        val file = File(logDir, "explore-raw-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".jsonl.gz")
        val w = RawLogWriter(file, RawLogFormat.header(s.name ?: "unknown", "EXPLORE", id, nanos(), System.currentTimeMillis(), nl.ergobuddy.ble.appVersion(context)))
        w.note(nanos(), "info phone=${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT}")
        w.line(RawLogFormat.advertisement(nanos(), s.name, s.rssi, s.services))
        log = w
        val session = ExploreSession({ w.line(it) }, formats)
        this.session = session
        chars.clear()
        connecting = s.device
        _ui.value = ExploreUi(ExploreStage.CONNECTING)
        act(session.start(now()))
        handler.postDelayed(ticker, 250)
    }

    override fun cancel() {
        scanCallback?.let { cb -> runCatching { (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner?.stopScan(cb) } }
        scanCallback = null
        val s = session
        if (s != null) act(s.cancel(now()))
        publish()
        closeAll()
    }

    override fun reset() {
        closeAll()
        _ui.value = ExploreUi(ExploreStage.IDLE)
    }

    private fun closeAll() {
        handler.removeCallbacks(ticker)
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        log?.close()
        log = null
        session = null
    }

    private fun publish() {
        val s = session ?: return
        val stage = when (s.phase) {
            ExplorePhase.CONNECTING, ExplorePhase.DISCOVERING, ExplorePhase.READING, ExplorePhase.SUBSCRIBING -> ExploreStage.CONNECTING
            ExplorePhase.LISTENING -> ExploreStage.LISTENING
            ExplorePhase.DONE -> ExploreStage.DONE
            ExplorePhase.FAILED -> ExploreStage.FAILED
        }
        _ui.value = ExploreUi(stage, secondsLeft = s.secondsLeft(now()), notifications = s.notifications)
        if (stage == ExploreStage.DONE || stage == ExploreStage.FAILED) {
            handler.removeCallbacks(ticker)
            runCatching { gatt?.disconnect() }
            runCatching { gatt?.close() }
            gatt = null
            log?.close()
            log = null
        }
    }

    /** Carries out what the session asked for. */
    private fun act(actions: List<ExploreAction>) {
        for (a in actions) when (a) {
            ExploreAction.Connect -> {
                val device = connecting ?: return
                gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            }
            ExploreAction.Discover -> gatt?.discoverServices()
            is ExploreAction.Read -> {
                val c = chars[a.char.uuid + "|" + a.char.service]
                if (c == null || gatt?.readCharacteristic(c) != true) feed { session?.onRead(now(), a.char, null) }
            }
            is ExploreAction.Subscribe -> {
                val c = chars[a.char.uuid + "|" + a.char.service]
                val g = gatt
                val ok = c != null && g != null && g.setCharacteristicNotification(c, true) && writeSubscription(g, c)
                if (!ok) feed { session?.onSubscribed(now(), a.char, false) }
            }
            ExploreAction.Disconnect -> runCatching { gatt?.disconnect() }
        }
    }

    private var connecting: BluetoothDevice? = null

    /** The one write of the whole exploration: the descriptor that switches notifications (or indications) on. */
    @Suppress("DEPRECATION")
    private fun writeSubscription(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        val d = c.getDescriptor(CCCD) ?: return false
        val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, value) == 0 else { d.value = value; g.writeDescriptor(d) }
    }

    private fun feed(block: () -> List<ExploreAction>?) {
        val next = block().orEmpty()
        act(next)
        publish()
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) feed { session?.onConnected(now()) }
                else if (newState == BluetoothProfile.STATE_DISCONNECTED) feed { session?.onDisconnected(now(), status) }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                val found = if (status == BluetoothGatt.GATT_SUCCESS) {
                    chars.clear()
                    g.services.flatMap { svc -> svc.characteristics.map { c -> chars[c.uuid.toString() + "|" + svc.uuid] = c; ExploreChar(svc.uuid.toString(), c.uuid.toString(), c.properties) } }
                } else null
                feed { session?.onServices(now(), found) }
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = read(c, if (status == BluetoothGatt.GATT_SUCCESS) c.value else null)

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) = read(c, if (status == BluetoothGatt.GATT_SUCCESS) value else null)

        private fun read(c: BluetoothGattCharacteristic, bytes: ByteArray?) {
            handler.post {
                val e = session?.characteristics?.firstOrNull { it.uuid == c.uuid.toString() && it.service == c.service.uuid.toString() } ?: return@post
                feed { session?.onRead(now(), e, bytes) }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post {
                val c = d.characteristic
                val e = session?.characteristics?.firstOrNull { it.uuid == c.uuid.toString() && it.service == c.service.uuid.toString() } ?: return@post
                feed { session?.onSubscribed(now(), e, status == BluetoothGatt.GATT_SUCCESS) }
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) = changed(c, c.value ?: ByteArray(0))

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = changed(c, value)

        private fun changed(c: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            handler.post {
                val e = session?.characteristics?.firstOrNull { it.uuid == c.uuid.toString() && it.service == c.service.uuid.toString() } ?: return@post
                session?.onNotification(now(), e, copy)
            }
        }
    }

    private companion object {
        const val SCAN_MS = 8_000L
        const val MAX_LIST = 25
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
