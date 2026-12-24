// Ergometer layer: the common contract of all ergometer sources (WaterRower/FTMS, PM5, demo), the connection state and the events with phone time.
// Real sources run their bytes through the parsers in :core (nl.ergobuddy.core.erg); the demo source produces samples directly.
package nl.ergobuddy.erg

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.erg.ErgStroke

sealed class ErgConnState {
    data object Idle : ErgConnState()
    data object BluetoothOff : ErgConnState()
    data object NoPermission : ErgConnState()
    data object Scanning : ErgConnState()
    data object Connecting : ErgConnState()
    data class Connected(val deviceName: String) : ErgConnState()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : ErgConnState()
    data class Lost(val reason: String) : ErgConnState()
    data class Failed(val reason: String) : ErgConnState()

    /** Android refuses another scan start for now (about 5 starts per 30 s); try again after [retryAfterSec] seconds. */
    data class ScanTooFrequent(val retryAfterSec: Int) : ErgConnState()
}

/** Something an ergometer reports, with the phone receipt time inside the payload. */
sealed interface ErgEvent {
    data class Sample(val sample: ErgSample) : ErgEvent
    data class Stroke(val stroke: ErgStroke) : ErgEvent
}

interface ErgometerSource {
    val kind: ErgDeviceKind
    val state: StateFlow<ErgConnState>

    /** What the device supplies; the screen degrades gracefully for tiles without a source. Can change after the first messages arrive. */
    val capabilities: StateFlow<ErgCapabilities>

    /** Parsed events. Only what arrives after collecting starts (no replay): start collecting before [connect]. */
    val events: Flow<ErgEvent>

    fun connect()
    fun disconnect()
}
