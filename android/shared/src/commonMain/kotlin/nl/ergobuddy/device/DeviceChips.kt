package nl.ergobuddy.device

import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.ble.DeviceNames
import nl.ergobuddy.core.ble.DeviceType
import nl.ergobuddy.erg.ErgConnState

/** FTMS is a machine without a known type (shown as "Roeimachine"). */
enum class ChipLabel { DEMO, FTMS, PM5, WATERROWER, RP3, STRAP }

/** [connected] = the device is connected now; otherwise it is remembered or still connecting ("zoeken"). */
data class DeviceChip(val label: ChipLabel, val connected: Boolean)

/**
 * The devices a workout started now would use, mirroring [SourceSelection]: a connected or connecting ergometer, else a remembered one, else the demo;
 * plus the heart rate strap if one is connected or remembered.
 */
fun deviceChips(connections: Map<String, DeviceConnection>, known: List<KnownDevice>): List<DeviceChip> {
    fun labelOf(name: String, kind: BleDeviceKind) = when (DeviceNames.label(name, kind).type) { DeviceType.PM5 -> ChipLabel.PM5; DeviceType.WATERROWER -> ChipLabel.WATERROWER; DeviceType.RP3 -> ChipLabel.RP3; DeviceType.STRAP -> ChipLabel.STRAP; DeviceType.MACHINE -> ChipLabel.FTMS }
    val chips = ArrayList<DeviceChip>()
    val ergConn = connections.values.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }
    val ergKnown = known.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }
    when {
        ergConn != null -> chips += DeviceChip(labelOf(ergConn.name, ergConn.kind), ergConn.state is ErgConnState.Connected)
        ergKnown != null -> chips += DeviceChip(labelOf(ergKnown.name, ergKnown.kind), false)
        else -> chips += DeviceChip(ChipLabel.DEMO, true)
    }
    val hrConn = connections.values.firstOrNull { it.kind == BleDeviceKind.HEART_RATE }
    val hrKnown = known.firstOrNull { it.kind == BleDeviceKind.HEART_RATE }
    if (hrConn != null) chips += DeviceChip(ChipLabel.STRAP, hrConn.state is ErgConnState.Connected)
    else if (hrKnown != null && (ergConn != null || ergKnown != null)) chips += DeviceChip(ChipLabel.STRAP, false) // a remembered strap is only brought back with a real ergometer
    return chips
}
