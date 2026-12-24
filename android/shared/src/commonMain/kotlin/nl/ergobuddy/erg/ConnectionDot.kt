package nl.ergobuddy.erg

/** The three states the workout screen shows for a device: green, amber (looking for it) and red (gone). */
enum class ConnectionDot { CONNECTED, SEARCHING, LOST }

fun ErgConnState.toDot(): ConnectionDot = when (this) {
    is ErgConnState.Connected -> ConnectionDot.CONNECTED
    ErgConnState.Idle, ErgConnState.Scanning, ErgConnState.Connecting, is ErgConnState.Reconnecting -> ConnectionDot.SEARCHING
    is ErgConnState.Lost, is ErgConnState.Failed, is ErgConnState.ScanTooFrequent, ErgConnState.BluetoothOff, ErgConnState.NoPermission -> ConnectionDot.LOST
}
