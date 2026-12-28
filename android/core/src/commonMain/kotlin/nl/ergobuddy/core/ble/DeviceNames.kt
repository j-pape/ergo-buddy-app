package nl.ergobuddy.core.ble

/** What a device is called to the rower. Only the display depends on this; the stored name, the address and the raw logs keep the device's own name. */
enum class DeviceType { PM5, WATERROWER, RP3, MACHINE, STRAP }

/**
 * How to show a device.
 *
 * - [title]: the fixed name of a known machine type ("Concept2 PM5", "WaterRower", "RP3"), or the device's own name for an unknown machine or a strap; null when there is no usable name.
 * - [number]: the number printed on the monitor (PM5) or the machine (RP3) when it can be read from the name.
 * - [detailName]: the device's own name, shown on the line below when no number could be read (and for a WaterRower, whose own name says which model it is); never invented.
 */
data class DeviceLabel(val type: DeviceType, val title: String?, val number: String?, val detailName: String?)

object DeviceNames {
    const val TITLE_PM5 = "Concept2 PM5"
    const val TITLE_WATERROWER = "WaterRower"
    const val TITLE_RP3 = "RP3"

    private val pm5 = Regex("^pm5( |$)")
    private val rp3 = Regex("^rp3")
    private val waterRower = Regex("^(s[0-9]+ ?comms|waterrower)")
    private val digits = Regex("[0-9]+")

    /** Collapses runs of white space, trims, and lowercases: the form used for matching. */
    private fun key(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()

    /** The monitor number of a PM5: the longest run of at least six digits ("PM5 430012345 Row" gives 430012345). */
    private fun pm5Number(name: String): String? = digits.findAll(name).map { it.value }.filter { it.length >= 6 }.maxByOrNull { it.length }

    /** The number of an RP3: the last run of 3 to 8 digits after the "RP3" prefix ("RP3S-BLE_4172" gives 4172). */
    private fun rp3Number(name: String): String? = digits.findAll(name.trim().drop(3)).map { it.value }.filter { it.length in 3..8 }.lastOrNull()

    /** Decides the type and the number from the device's own [rawName] and the [kind] found when it was scanned. Straps are decided by the kind alone. */
    fun label(rawName: String?, kind: BleDeviceKind): DeviceLabel {
        val own = rawName?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
        if (kind == BleDeviceKind.HEART_RATE) return DeviceLabel(DeviceType.STRAP, own, null, null)
        val k = own?.let(::key)
        return when {
            k != null && rp3.containsMatchIn(k) -> numbered(DeviceType.RP3, TITLE_RP3, own, rp3Number(own))
            (k != null && pm5.containsMatchIn(k)) || kind == BleDeviceKind.PM5 -> numbered(DeviceType.PM5, TITLE_PM5, own, own?.let(::pm5Number))
            k != null && waterRower.containsMatchIn(k) -> DeviceLabel(DeviceType.WATERROWER, TITLE_WATERROWER, null, own.takeUnless { key(it) == "waterrower" })
            else -> DeviceLabel(DeviceType.MACHINE, own, null, null)
        }
    }

    private fun numbered(type: DeviceType, title: String, own: String?, number: String?) =
        DeviceLabel(type, title, number, if (number == null) own else null)
}
