package nl.ergobuddy.core.session

import nl.ergobuddy.core.erg.ErgDeviceKind

/**
 * What recorded a session.
 *
 * @property demo true = the simulated rower; null = not known. Only sessions that are known not to be a demo are ever sent to the server.
 * @property machineKind name of the [ErgDeviceKind]
 * @property machineId stable identifier of the machine where known; never leaves the device
 * @property heartRateSource `STRAP`, `ERGOMETER` (relayed by the machine) or `NONE`
 */
data class RecordingSource(
    val demo: Boolean?,
    val machineKind: String? = null,
    val machineId: String? = null,
    val heartRateSource: String? = null,
) {
    companion object {
        const val STRAP = "STRAP"
        const val ERGOMETER = "ERGOMETER"
        const val NONE = "NONE"

        fun of(simulated: Boolean, kind: ErgDeviceKind?, strapUsed: Boolean, hasHeartRate: Boolean) = RecordingSource(
            demo = simulated || kind == ErgDeviceKind.DEMO_PM5 || kind == ErgDeviceKind.DEMO_WATERROWER,
            machineKind = kind?.name,
            heartRateSource = if (strapUsed) STRAP else if (hasHeartRate) ERGOMETER else NONE,
        )
    }
}
