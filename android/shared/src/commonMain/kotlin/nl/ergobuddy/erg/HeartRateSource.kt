package nl.ergobuddy.erg

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What a heart rate band supplies (Heart Rate Service 0x180D). */
data class HeartRateCapabilities(val sensorContact: Boolean, val rrIntervals: Boolean)

/** One heart rate measurement with the phone receipt time (monotonic, milliseconds). */
data class HeartRateReading(val timeMs: Long, val bpm: Int, val contact: Boolean? = null)

/** A separate heart rate source: ergometers such as the WaterRower ComModule often supply no heart rate. A band reading wins over the ergometer's. */
interface HeartRateSource {
    val state: StateFlow<ErgConnState>
    val capabilities: StateFlow<HeartRateCapabilities>
    val readings: Flow<HeartRateReading>
    fun connect()
    fun disconnect()
}
