package nl.ergobuddy.core.ble

import nl.ergobuddy.core.erg.Ftms
import nl.ergobuddy.core.erg.Pm5

/** One GATT operation. Android allows only one at a time (the next only after the callback of the previous one), otherwise some are silently lost. */
sealed class GattStep {
    /** Lowercase 128-bit characteristic UUID. */
    abstract val uuid: String
    abstract val kind: GattStepKind
    val label: String get() = "${kind.name.lowercase()} $uuid"

    data class Read(override val uuid: String) : GattStep() { override val kind get() = GattStepKind.READ }
    class Write(override val uuid: String, val value: ByteArray) : GattStep() { override val kind get() = GattStepKind.WRITE }

    /** Enable notifications: `setCharacteristicNotification` plus writing the CCCD (0x2902); done at `onDescriptorWrite`. */
    data class Notify(override val uuid: String) : GattStep() { override val kind get() = GattStepKind.NOTIFY }
}

enum class GattStepKind { READ, WRITE, NOTIFY }

/**
 * Queue for GATT operations, without Android: `start` carries out the operation (false = could not start), the callback comes via [complete]. If there is no
 * callback within `timeoutMs` ([tick] with the clock), the operation counts as failed and the queue moves on. Call everything on one thread.
 */
class GattQueue(
    private val start: (GattStep) -> Boolean,
    private val timeoutMs: Long = 5000,
    private val onFailed: (GattStep, String) -> Unit = { _, _ -> },
    private val onDrained: () -> Unit = {},
) {
    private val queue = ArrayDeque<GattStep>()
    private var current: GattStep? = null
    private var startedAt = 0L
    private var busyEver = false

    val isIdle: Boolean get() = current == null && queue.isEmpty()
    val inFlight: GattStep? get() = current
    val waiting: Int get() = queue.size

    fun enqueueAll(steps: List<GattStep>, nowMs: Long) {
        steps.forEach { queue.addLast(it) }
        if (steps.isNotEmpty()) busyEver = true
        pump(nowMs)
    }

    /** Callback from Android. [kind] must match the running operation, otherwise it is a late or foreign callback and is ignored (returns false). */
    fun complete(kind: GattStepKind, uuid: String?, success: Boolean, nowMs: Long): Boolean {
        val cur = current ?: return false
        if (cur.kind != kind || (uuid != null && uuid != cur.uuid)) return false
        current = null
        if (!success) onFailed(cur, "failed")
        pump(nowMs)
        return true
    }

    fun tick(nowMs: Long) {
        val cur = current ?: return
        if (nowMs - startedAt >= timeoutMs) {
            current = null
            onFailed(cur, "no response")
            pump(nowMs)
        }
    }

    /** Throws everything away (connection lost): nothing lingers for the next connection. */
    fun clear() {
        queue.clear()
        current = null
        busyEver = false
    }

    private fun pump(nowMs: Long) {
        while (current == null && queue.isNotEmpty()) {
            val op = queue.removeFirst()
            if (start(op)) {
                current = op
                startedAt = nowMs
                return
            }
            onFailed(op, "could not start")
        }
        if (current == null && queue.isEmpty() && busyEver) {
            busyEver = false
            onDrained()
        }
    }
}

enum class SetupError { NOT_PM5, NO_ROWER_DATA, NO_HEART_RATE }

/** What to do after the services of a device have been discovered. */
class SetupPlan(val steps: List<GattStep>, val forceCurve: Boolean = false, val error: SetupError? = null)

/** The GATT setup per device type, as pure functions of "which characteristics exist" (testable without Bluetooth). */
object GattPlans {
    private fun std(id: Int) = "0000" + id.toString(16).padStart(4, '0') + "-0000-1000-8000-00805f9b34fb"
    private fun pm5(id: Int) = Pm5.uuid(id).lowercase()

    val ROWER_DATA = std(Ftms.ROWER_DATA)
    val HEART_RATE_MEASUREMENT = std(BleServices.HEART_RATE_MEASUREMENT)
    val PM5_MULTIPLEXED = pm5(Pm5.MULTIPLEXED)
    val PM5_FIRMWARE = pm5(Pm5.FIRMWARE_REVISION)
    val PM5_SAMPLE_RATE = pm5(Pm5.SAMPLE_RATE)

    /** FTMS rower (WaterRower ComModule): notifications on Rower Data only. NOTHING is ever written to the Control Point or any other characteristic. */
    fun ftms(has: (String) -> Boolean): SetupPlan =
        if (!has(ROWER_DATA)) SetupPlan(emptyList(), error = SetupError.NO_ROWER_DATA) else SetupPlan(listOf(GattStep.Notify(ROWER_DATA)))

    /** PM5: read firmware, set the read-out rate to 250 ms (0x0034 = 2) and read it back, notifications on 0x0080 and on the force curve where present. */
    fun pm5(has: (String) -> Boolean): SetupPlan {
        val c3d = has(pm5(Pm5.FORCE_CURVE))
        val c43 = has(pm5(Pm5.FORCE_CURVE_NEW))
        if (!has(PM5_MULTIPLEXED)) return SetupPlan(emptyList(), c3d || c43, error = SetupError.NOT_PM5)
        val steps = ArrayList<GattStep>()
        if (has(PM5_FIRMWARE)) steps += GattStep.Read(PM5_FIRMWARE)
        if (has(PM5_SAMPLE_RATE)) {
            steps += GattStep.Write(PM5_SAMPLE_RATE, byteArrayOf(2))
            steps += GattStep.Read(PM5_SAMPLE_RATE)
        }
        steps += GattStep.Notify(PM5_MULTIPLEXED)
        if (c3d) steps += GattStep.Notify(pm5(Pm5.FORCE_CURVE))
        if (c43) steps += GattStep.Notify(pm5(Pm5.FORCE_CURVE_NEW))
        return SetupPlan(steps, c3d || c43)
    }

    /** Heart rate strap: notifications on Heart Rate Measurement. */
    fun heartRate(has: (String) -> Boolean): SetupPlan =
        if (!has(HEART_RATE_MEASUREMENT)) SetupPlan(emptyList(), error = SetupError.NO_HEART_RATE) else SetupPlan(listOf(GattStep.Notify(HEART_RATE_MEASUREMENT)))
}
