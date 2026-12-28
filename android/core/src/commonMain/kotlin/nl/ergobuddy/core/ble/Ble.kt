package nl.ergobuddy.core.ble

import nl.ergobuddy.core.erg.Ftms
import nl.ergobuddy.core.erg.Pm5

/** What kind of Bluetooth device it is, as far as the app is concerned. */
enum class BleDeviceKind { FTMS_ROWER, PM5, HEART_RATE }

/** Service UUIDs (lowercase, 128-bit form) and the detection of the device kind from what a device advertises. */
object BleServices {
    const val HEART_RATE_SERVICE = 0x180D
    const val HEART_RATE_MEASUREMENT = 0x2A37

    private fun standard(id: Int) = "0000" + id.toString(16).padStart(4, '0') + "-0000-1000-8000-00805f9b34fb"

    val FTMS: String = standard(Ftms.SERVICE)
    val HEART_RATE: String = standard(HEART_RATE_SERVICE)

    /** The PM5 advertises its base UUID (in the scan response) and exposes the rowing service CE060030. */
    val PM5_BASE: String = Pm5.uuid(0x0000).lowercase()
    val PM5_ROWING: String = Pm5.uuid(Pm5.ROWING_SERVICE).lowercase()

    /** Normalises "1826", "0x1826" or a full UUID to the lowercase 128-bit form. */
    fun normalize(uuid: String): String {
        val u = uuid.trim().lowercase().removePrefix("0x")
        return if (u.length <= 4) standard(u.toInt(16)) else u
    }

    private fun isPm5(u: String) = u.startsWith("ce06") && u.endsWith(Pm5.BASE_UUID_SUFFIX.lowercase())

    /**
     * Device kind from the advertised service UUIDs, with the device name as a hint when no (known) service is advertised.
     * A Concept2 PM5 comes first, by its own service, or by its name when it advertises FTMS: the PM5 may offer the standard FTMS next to its own services, but only its own give the data of
     * every stroke. FTMS wins over heart rate (some machines advertise both); null for devices we do not care about.
     */
    fun detectKind(serviceUuids: Collection<String>, name: String? = null): BleDeviceKind? {
        val uuids = serviceUuids.map { normalize(it) }
        return when {
            uuids.any { isPm5(it) } -> BleDeviceKind.PM5
            uuids.any { it == FTMS } -> if (name != null && pm5Name.containsMatchIn(name)) BleDeviceKind.PM5 else BleDeviceKind.FTMS_ROWER
            uuids.any { it == HEART_RATE } -> BleDeviceKind.HEART_RATE
            name != null -> detectKindByName(name)
            else -> null
        }
    }

    // Names are only a fallback for devices that do not advertise (or whose cached record lacks) their service; the patterns are deliberately narrow.
    private val rowerName = Regex("^(S[0-9]+ ?comms|waterrower)", RegexOption.IGNORE_CASE)
    private val pm5Name = Regex("^PM5( |$)", RegexOption.IGNORE_CASE)

    /** Garmin "HRM600:123456", "HRM-Pro", "HRM-Dual", "HRM-Run", ...; Polar H9/H10/OH1/Verity Sense; Wahoo TICKR. */
    private val strapName = Regex("^(HRM[-: ]?([0-9]|pro|dual|run|tri|fit|swim)|polar (h[0-9]+|oh1|verity)|tickr)", RegexOption.IGNORE_CASE)

    /** The device kind from the advertised name alone, or null. */
    fun detectKindByName(name: String): BleDeviceKind? = when {
        pm5Name.containsMatchIn(name) -> BleDeviceKind.PM5
        rowerName.containsMatchIn(name) -> BleDeviceKind.FTMS_ROWER
        strapName.containsMatchIn(name) -> BleDeviceKind.HEART_RATE
        else -> null
    }
}

/** One decoded Heart Rate Measurement (characteristic 0x2A37). */
data class HeartRateMeasurement(
    val bpm: Int,
    /** True when the strap reports whether it touches the skin; [contact] is then meaningful. */
    val contactSupported: Boolean,
    val contact: Boolean?,
    val energyKj: Int?,
    /** R-R intervals in milliseconds (the device sends 1/1024 s units). */
    val rrMs: List<Int>,
) {
    /** A usable heart rate: plausible value and, if the strap says so, with skin contact. */
    val valid: Boolean get() = bpm in 30..250 && contact != false
}

/** Parser for the standard Heart Rate Measurement characteristic. */
object HeartRateParser {
    fun parse(b: ByteArray): HeartRateMeasurement? {
        if (b.size < 2) return null
        val flags = b[0].toInt() and 0xFF
        val wide = flags and 0x01 != 0
        val contactSupported = flags and 0x04 != 0
        val contact = if (contactSupported) flags and 0x02 != 0 else null
        var pos = 1
        fun u8(): Int? = if (pos + 1 <= b.size) (b[pos].toInt() and 0xFF).also { pos += 1 } else null
        fun u16(): Int? = if (pos + 2 <= b.size) ((b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8)).also { pos += 2 } else null
        val bpm = (if (wide) u16() else u8()) ?: return null
        val energy = if (flags and 0x08 != 0) u16() else null
        val rr = ArrayList<Int>()
        if (flags and 0x10 != 0) {
            while (true) {
                val v = u16() ?: break
                rr.add((v * 1000 + 512) / 1024)
            }
        }
        return HeartRateMeasurement(bpm, contactSupported, contact, energy, rr)
    }
}

/** How often and how quickly to reconnect after a lost connection (a WaterRower falls asleep, a PM5 or strap goes out of range). */
data class ReconnectPolicy(val maxAttempts: Int, val baseDelayMs: Long, val maxDelayMs: Long) {
    /** Delay before attempt number [attempt] (1-based): exponential from [baseDelayMs], capped at [maxDelayMs]. */
    fun delayMs(attempt: Int): Long = minOf(maxDelayMs, baseDelayMs * (1L shl minOf(maxOf(attempt, 1) - 1, 10)))

    companion object {
        /** For devices used during a workout: keep trying for several minutes. */
        val WORKOUT = ReconnectPolicy(maxAttempts = 40, baseDelayMs = 1_000, maxDelayMs = 10_000)
    }
}

/** The Android runtime permissions needed to scan for and connect to BLE devices (pure rules; the host asks for them). */
object BlePermissions {
    const val SCAN = "android.permission.BLUETOOTH_SCAN"
    const val CONNECT = "android.permission.BLUETOOTH_CONNECT"
    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"

    /** API 31+: scan and connect (the scan permission is declared `neverForLocation`); API 29 and 30: location, needed for scanning only. */
    fun required(sdk: Int): List<String> = if (sdk >= 31) listOf(SCAN, CONNECT) else listOf(FINE_LOCATION)
}

/**
 * Keeps the latest heart rate of a separate strap and tells whether it is still fresh. A strap reading wins over the heart rate of the ergometer;
 * when the strap goes quiet for longer than [maxAgeMs] the ergometer's value is used again.
 */
class HeartRateMerger(private val maxAgeMs: Long = 5_000) {
    private var bpm: Int? = null
    private var atMs = Long.MIN_VALUE

    fun onStrapReading(timeMs: Long, bpm: Int) {
        this.bpm = bpm
        atMs = timeMs
    }

    /** The strap's heart rate at [timeMs], or null if there is none or it is too old. */
    fun strapAt(timeMs: Long): Int? = bpm?.takeIf { timeMs - atMs in -1_000..maxAgeMs }
}
