package nl.ergobuddy.core.race

import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.ble.BleServices
import nl.ergobuddy.core.erg.ErgDeviceKind

/**
 * Which kind of machine a race was rowed on, as the scoreboard tells them apart: a PM5, a WaterRower, or anything else. A WaterRower is only said when the
 * device is recognisably one by its name (the same names the app uses to find one: "S4 comms", "waterrower"); another machine on FTMS (an RP3, say) is OTHER,
 * and so is a machine whose name is not known.
 */
object RaceMachine {
    const val PM5 = "PM5"
    const val WATERROWER = "WATERROWER"
    const val OTHER = "OTHER"
    val ALL = setOf(PM5, WATERROWER, OTHER)

    fun of(kind: ErgDeviceKind?, deviceName: String?): String = when {
        kind == ErgDeviceKind.PM5 -> PM5
        kind == ErgDeviceKind.FTMS_ROWER && deviceName != null && BleServices.detectKindByName(deviceName) == BleDeviceKind.FTMS_ROWER -> WATERROWER
        else -> OTHER
    }
}
