package nl.ergobuddy.erg

import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.FtmsEvent
import nl.ergobuddy.core.erg.FtmsRowerSession
import nl.ergobuddy.core.erg.Pm5Assembler
import nl.ergobuddy.core.erg.Pm5Event
import nl.ergobuddy.core.erg.RawErgPacket

/**
 * Turns raw Bluetooth messages into [ErgEvent]s with the parsers from :core (PM5: [Pm5Assembler]; FTMS rower: [FtmsRowerSession]) and tracks which
 * fields really arrive, for the capabilities. Pure: no Android, no clock; the time comes from the packets. Anomalies and undecodable packets are
 * reported through [onNote] (for the raw log), not as events.
 */
class ErgProcessor(val kind: ErgDeviceKind, private val onNote: (phoneNanos: Long, text: String) -> Unit = { _, _ -> }) {
    private val pm5 = if (kind == ErgDeviceKind.PM5 || kind == ErgDeviceKind.DEMO_PM5) Pm5Assembler() else null
    private val ftms = if (pm5 == null) FtmsRowerSession() else null

    private var samples = 0
    private var seenPower = false
    private var seenSpm = false
    private var seenPace = false
    private var seenHr = false
    private var seenCount = false
    private var seenDrag = false

    /** PM5 firmware revision once read. */
    val firmware: String? get() = pm5?.firmware?.raw

    fun feed(p: RawErgPacket): List<ErgEvent> =
        if (pm5 != null) pm5.accept(p).mapNotNull(::map) else ftms!!.accept(p).mapNotNull(::map)

    /** Hands over what is pending (connection lost, end of workout). */
    fun flush(nowNanos: Long): List<ErgEvent> =
        if (pm5 != null) pm5.flush(nowNanos).mapNotNull(::map) else ftms!!.flush().mapNotNull(::map)

    private fun map(e: Pm5Event): ErgEvent? = when (e) {
        is Pm5Event.Sample -> { observe(e.sample); ErgEvent.Sample(e.sample) }
        is Pm5Event.Stroke -> ErgEvent.Stroke(e.stroke)
        is Pm5Event.CurveDropped -> null
        is Pm5Event.Anomaly -> { onNote(e.phoneNanos, "anomaly ${e.kind}: ${e.detail}"); null }
        is Pm5Event.Undecoded -> { onNote(e.phoneNanos, "undecoded 0x${e.characteristic.toString(16)}: ${e.reason}"); null }
    }

    private fun map(e: FtmsEvent): ErgEvent? = when (e) {
        is FtmsEvent.Sample -> { observe(e.sample); ErgEvent.Sample(e.sample) }
        is FtmsEvent.Stroke -> ErgEvent.Stroke(e.stroke)
        is FtmsEvent.Anomaly -> { onNote(e.phoneNanos, "anomaly ${e.kind}: ${e.detail}"); null }
        is FtmsEvent.Undecoded -> { onNote(e.phoneNanos, "undecoded: ${e.reason}"); null }
    }

    private fun observe(s: nl.ergobuddy.core.erg.ErgSample) {
        samples++
        if (s.powerW != null) seenPower = true
        if (s.strokeRateSpm != null) seenSpm = true
        if (s.paceSec500 != null) seenPace = true
        if (s.heartRate != null) seenHr = true
        if (s.strokeCount != null) seenCount = true
        if (s.dragFactor != null) seenDrag = true
    }

    /**
     * Capabilities given the [base] (from the service discovery) and what has actually arrived. FTMS: after the first message a field is switched off
     * if it did not arrive. PM5: heart rate only if a valid value arrived (255 = no strap), drag factor only if it arrived.
     */
    fun capabilities(base: ErgCapabilities): ErgCapabilities {
        if (samples == 0) return base
        return if (pm5 == null) base.copy(power = seenPower, strokeRate = seenSpm, splitPace = seenPace, heartRate = seenHr, strokeEvents = seenCount)
        else base.copy(heartRate = seenHr, dragFactor = seenDrag || (base.dragFactor && samples < 4))
    }
}
