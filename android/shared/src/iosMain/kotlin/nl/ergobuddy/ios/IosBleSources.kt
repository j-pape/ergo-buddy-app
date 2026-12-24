package nl.ergobuddy.ios

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.ergobuddy.core.ble.GattPlans
import nl.ergobuddy.device.shortId
import nl.ergobuddy.core.ble.HeartRateParser
import nl.ergobuddy.core.ble.ReconnectPolicy
import nl.ergobuddy.core.ble.SetupError
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.erg.RawErgPacket
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgProcessor
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.HeartRateCapabilities
import nl.ergobuddy.erg.HeartRateReading
import nl.ergobuddy.erg.HeartRateSource
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_no_heart_rate
import nl.ergobuddy.shared.resources.ble_err_no_rower_data
import nl.ergobuddy.shared.resources.ble_err_not_pm5

private fun setupErrorText(e: SetupError?): String = when (e) {
    SetupError.NOT_PM5 -> str(Res.string.ble_err_not_pm5)
    SetupError.NO_ROWER_DATA -> str(Res.string.ble_err_no_rower_data)
    SetupError.NO_HEART_RATE -> str(Res.string.ble_err_no_heart_rate)
    null -> ""
}

/**
 * An ergometer over Bluetooth on iOS: WaterRower/ComModule or another FTMS rower or a Concept2 PM5. The same as `BleErgometerSource` on Android: the bytes go through the
 * parsers in :core. There is no raw log file on iOS yet (see docs/ios.md).
 */
internal class IosErgometerSource(
    private val address: String,
    private val deviceName: String,
    override val kind: ErgDeviceKind,
    policy: ReconnectPolicy = ReconnectPolicy.WORKOUT,
) : ErgometerSource {
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val baseCaps = ErgCapabilities.of(kind)
    private val _caps = MutableStateFlow(baseCaps)
    override val capabilities: StateFlow<ErgCapabilities> = _caps.asStateFlow()
    private val _events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 8192)
    override val events: Flow<ErgEvent> = _events.asSharedFlow()
    private var forceCurve = false

    private val processor = ErgProcessor(kind)

    private val link = IosGattLink(
        address = address, deviceName = deviceName, policy = policy,
        plan = { has -> (if (kind == ErgDeviceKind.PM5) GattPlans.pm5(has) else GattPlans.ftms(has)).also { forceCurve = it.forceCurve } },
        planError = { setupErrorText(it.error) },
        onState = { _state.value = it },
        onValue = ::onValue,
        onLinkDown = { t -> emit(processor.flush(t)) },
        onNote = { _, _ -> },
    )

    override fun connect() = link.connect()

    override fun disconnect() = link.disconnect()

    private fun onValue(uuid: String, value: ByteArray, t: Long, isRead: Boolean) {
        if (isRead && uuid == GattPlans.PM5_FIRMWARE) return // only logged on Android
        emit(processor.feed(RawErgPacket(shortId(uuid), value, t)))
        val caps = processor.capabilities(baseCaps.copy(forceCurve = forceCurve))
        if (caps != _caps.value) _caps.value = caps
    }

    private fun emit(events: List<ErgEvent>) {
        for (e in events) _events.tryEmit(e)
    }
}

/** A heart rate strap (Heart Rate Service 0x180D): notifications on Heart Rate Measurement. Only plausible values with skin contact become readings. */
internal class IosHeartRateSource(
    private val address: String,
    private val deviceName: String,
    policy: ReconnectPolicy = ReconnectPolicy.WORKOUT,
) : HeartRateSource {
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _caps = MutableStateFlow(HeartRateCapabilities(sensorContact = false, rrIntervals = false))
    override val capabilities: StateFlow<HeartRateCapabilities> = _caps.asStateFlow()
    private val _readings = MutableSharedFlow<HeartRateReading>(extraBufferCapacity = 256)
    override val readings: Flow<HeartRateReading> = _readings.asSharedFlow()

    private val link = IosGattLink(
        address = address, deviceName = deviceName, policy = policy,
        plan = { has -> GattPlans.heartRate(has) },
        planError = { setupErrorText(it.error) },
        onState = { _state.value = it },
        onValue = ::onValue,
        onLinkDown = {},
        onNote = { _, _ -> },
    )

    override fun connect() = link.connect()

    override fun disconnect() = link.disconnect()

    private fun onValue(uuid: String, value: ByteArray, t: Long, isRead: Boolean) {
        val m = HeartRateParser.parse(value) ?: return
        val caps = HeartRateCapabilities(sensorContact = m.contactSupported || _caps.value.sensorContact, rrIntervals = m.rrMs.isNotEmpty() || _caps.value.rrIntervals)
        if (caps != _caps.value) _caps.value = caps
        if (m.valid) _readings.tryEmit(HeartRateReading(timeMs = t / 1_000_000, bpm = m.bpm, contact = m.contact))
    }
}
