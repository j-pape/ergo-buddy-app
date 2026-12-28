package nl.ergobuddy.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import nl.ergobuddy.core.ble.GattQueue
import nl.ergobuddy.core.ble.GattStep
import nl.ergobuddy.core.ble.GattStepKind
import nl.ergobuddy.core.ble.LinkTimeouts
import nl.ergobuddy.core.ble.ReconnectPolicy
import nl.ergobuddy.core.ble.SetupPlan
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_auth
import nl.ergobuddy.shared.resources.ble_err_auth_pm5
import nl.ergobuddy.shared.resources.ble_err_bad_address
import nl.ergobuddy.shared.resources.ble_err_bt_error
import nl.ergobuddy.shared.resources.ble_err_cannot_connect
import nl.ergobuddy.shared.resources.ble_err_connect_start
import nl.ergobuddy.shared.resources.ble_err_discovery
import nl.ergobuddy.shared.resources.ble_err_link_lost
import nl.ergobuddy.shared.resources.ble_err_no_connect_perm
import nl.ergobuddy.shared.resources.ble_err_services_timeout
import java.util.UUID

private const val GATT_INSUFFICIENT_AUTHENTICATION = 5
private const val GATT_INSUFFICIENT_ENCRYPTION = 15
private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

/**
 * The GATT side of one device: connecting, discovering services, one GATT operation at a time ([GattQueue]), automatic reconnecting with backoff and the connection
 * state. All Android callbacks are moved to the main thread (one thread for all logic); the phone time is taken immediately in the callback, though.
 * [plan] decides what happens after discovery (which notifications to enable); values arrive via [onValue]. No network code.
 */
@SuppressLint("MissingPermission")
class GattLink(
    private val context: Context,
    private val address: String,
    private val deviceName: String,
    private val policy: ReconnectPolicy,
    private val plan: (has: (String) -> Boolean) -> SetupPlan,
    private val planError: (SetupPlan) -> String,
    private val onState: (ErgConnState) -> Unit,
    private val onValue: (uuid: UUID, value: ByteArray, phoneNanos: Long, isRead: Boolean) -> Unit,
    /** The link went down (before reconnecting): hand over what is pending. */
    private val onLinkDown: (phoneNanos: Long) -> Unit,
    private val onNote: (phoneNanos: Long, text: String) -> Unit,
    /** Connect in the background (`autoConnect`): the phone waits until the device shows up, which suits a device that sleeps (the ComModule). */
    private val autoConnect: Boolean = false,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var wanted = false
    private var attempt = 0
    private var everConnected = false

    private val queue = GattQueue(
        start = ::startStep, timeoutMs = 5000,
        onFailed = { step, why -> onNote(nanos(), "GATT ${step.label}: $why"); stepFailed(step) },
        onDrained = { setupDone() },
    )
    private val ticker = object : Runnable {
        override fun run() { queue.tick(SystemClock.uptimeMillis()); if (wanted) handler.postDelayed(this, 1000) }
    }

    private fun nanos() = SystemClock.elapsedRealtimeNanos()

    // connected, but the services never arrive (one watchdog per connection attempt, see LinkTimeouts)
    private val timeouts = LinkTimeouts(
        schedule = { tag, ms, action -> handler.postAtTime(Runnable { action() }, tag, SystemClock.uptimeMillis() + ms) },
        cancel = { tag -> handler.removeCallbacksAndMessages(tag) },
        onServicesTimeout = { if (wanted) linkDown(nanos(), str(Res.string.ble_err_services_timeout)) },
    )
    private var lastStatus = 0

    fun connect() {
        if (wanted) return
        BlePrerequisites.blocker(context)?.let { onState(it); return }
        wanted = true; attempt = 0; everConnected = false
        onState(ErgConnState.Connecting)
        open()
        handler.postDelayed(ticker, 1000)
    }

    fun disconnect() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        onLinkDown(nanos())
        teardown()
        onState(ErgConnState.Idle)
    }

    private fun fail(reason: String) {
        onState(ErgConnState.Failed(reason))
        teardown()
        wanted = false
    }

    private fun open() {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device: BluetoothDevice = try { adapter.getRemoteDevice(address) } catch (e: IllegalArgumentException) { fail(str(Res.string.ble_err_bad_address)); return }
        gatt = try {
            device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) { fail(str(Res.string.ble_err_no_connect_perm)); return }
        if (gatt == null) linkDown(nanos(), str(Res.string.ble_err_connect_start))
    }

    private fun teardown() {
        timeouts.attemptEnded()
        queue.clear()
        gatt?.let { try { it.disconnect() } catch (_: Exception) {}; try { it.close() } catch (_: Exception) {} }
        gatt = null
    }

    /** Connection lost or failed: hand over what is pending, retry with backoff or give up. */
    private fun linkDown(t: Long, why: String) {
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
        handler.postDelayed({ if (wanted) open() }, policy.delayMs(attempt))
    }

    private fun stepFailed(step: GattStep) {
        // a failed notification is fatal for this link: without it there is no data
        if (step is GattStep.Notify) {
            // insufficient authentication (5) or encryption (15): the device wants a secure, bonded link
            if (lastStatus == GATT_INSUFFICIENT_AUTHENTICATION || lastStatus == GATT_INSUFFICIENT_ENCRYPTION) fail(str(if (nl.ergobuddy.core.ble.BleServices.detectKindByName(deviceName) == nl.ergobuddy.core.ble.BleDeviceKind.PM5) Res.string.ble_err_auth_pm5 else Res.string.ble_err_auth))
            else fail(str(Res.string.ble_err_bt_error, lastStatus))
        }
    }

    private fun setupDone() {
        if (!wanted || gatt == null) return
        attempt = 0
        everConnected = true
        onState(ErgConnState.Connected(deviceName))
    }

    private fun startStep(step: GattStep): Boolean {
        val g = gatt ?: return false
        val uuid = UUID.fromString(step.uuid)
        val ch = findChar(g, uuid) ?: return false
        return when (step) {
            is GattStep.Read -> g.readCharacteristic(ch)
            is GattStep.Write ->
                if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(ch, step.value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") run { ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; ch.value = step.value; g.writeCharacteristic(ch) }
            is GattStep.Notify -> {
                val cccd = ch.getDescriptor(CCCD) ?: return false
                if (!g.setCharacteristicNotification(ch, true)) return false
                val v = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, v) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") run { cccd.value = v; g.writeDescriptor(cccd) }
            }
        }
    }

    private fun findChar(g: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? {
        for (s in g.services) s.getCharacteristic(uuid)?.let { return it }
        return null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val t = SystemClock.elapsedRealtimeNanos()
            handler.post {
                if (g !== gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    // high priority = short connection interval = less jitter on the phone time of the packets
                    g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                    g.discoverServices()
                    timeouts.servicesRequested()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    linkDown(t, if (status == 0) str(Res.string.ble_err_link_lost) else str(Res.string.ble_err_bt_error, status))
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                timeouts.servicesArrived()
                if (status != BluetoothGatt.GATT_SUCCESS) { linkDown(nanos(), str(Res.string.ble_err_discovery, status)); return@post }
                val p = plan { u -> findChar(g, UUID.fromString(u)) != null }
                if (p.error != null) { fail(planError(p)); return@post }
                if (!wanted) return@post
                if (p.steps.isEmpty()) setupDone() else queue.enqueueAll(p.steps, SystemClock.uptimeMillis())
            }
        }

        @Deprecated("Replaced by the variant with a value in API 33")
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION") readDone(g, ch.uuid, ch.value ?: ByteArray(0), status, SystemClock.elapsedRealtimeNanos())
        }

        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
            readDone(g, ch.uuid, value, status, SystemClock.elapsedRealtimeNanos())

        private fun readDone(g: BluetoothGatt, uuid: UUID, value: ByteArray, status: Int, t: Long) {
            val copy = value.copyOf()
            handler.post {
                if (g !== gatt) return@post
                val ok = status == BluetoothGatt.GATT_SUCCESS
                if (ok) onValue(uuid, copy, t, true)
                queue.complete(GattStepKind.READ, uuid.toString(), ok, SystemClock.uptimeMillis())
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            val u = ch.uuid.toString()
            handler.post { if (g === gatt) queue.complete(GattStepKind.WRITE, u, status == BluetoothGatt.GATT_SUCCESS, SystemClock.uptimeMillis()) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            val u = d.characteristic.uuid.toString()
            handler.post { if (g === gatt) { lastStatus = status; queue.complete(GattStepKind.NOTIFY, u, status == BluetoothGatt.GATT_SUCCESS, SystemClock.uptimeMillis()) } }
        }

        @Deprecated("Replaced by the variant with a value in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") changed(g, ch.uuid, ch.value ?: ByteArray(0), SystemClock.elapsedRealtimeNanos())
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) =
            changed(g, ch.uuid, value, SystemClock.elapsedRealtimeNanos())

        private fun changed(g: BluetoothGatt, uuid: UUID, value: ByteArray, t: Long) {
            val copy = value.copyOf()
            handler.post { if (g === gatt) onValue(uuid, copy, t, false) }
        }
    }
}
