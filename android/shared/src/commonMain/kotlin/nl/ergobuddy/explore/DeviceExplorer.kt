package nl.ergobuddy.explore

import kotlinx.coroutines.flow.StateFlow

enum class ExploreStage { IDLE, SCANNING, LIST, CONNECTING, LISTENING, DONE, FAILED }

/** A device that was heard advertising; [id] is for the explorer only (the address is never shown). */
data class ExploreDeviceUi(val id: String, val name: String?, val rssi: Int)

data class ExploreUi(
    val stage: ExploreStage = ExploreStage.IDLE,
    val devices: List<ExploreDeviceUi> = emptyList(),
    val secondsLeft: Int = 0,
    val notifications: Int = 0,
)

/**
 * Debug builds only (the host gives null in a release build): finds out what an unknown Bluetooth device says. Lists the devices in range, connects to one and writes
 * everything it says to a raw log for a minute: reading and subscribing only, never a write to the device except the subscriptions.
 */
interface DeviceExplorer {
    val ui: StateFlow<ExploreUi>

    /** Looks for devices for a few seconds: [ExploreStage.SCANNING], then [ExploreStage.LIST]. */
    fun scan()

    /** Connects to the device with [id] and explores it. */
    fun explore(id: String)

    /** Stops what is going on and disconnects. */
    fun cancel()

    /** Back to the start (after a result). */
    fun reset()
}
