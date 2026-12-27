package nl.ergobuddy.ble

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.ble.GattPlans
import nl.ergobuddy.core.ble.HeartRateParser
import nl.ergobuddy.core.ble.RawLogFormat
import nl.ergobuddy.core.ble.ReconnectPolicy
import nl.ergobuddy.core.ble.SetupError
import nl.ergobuddy.core.ble.SetupPlan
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
import nl.ergobuddy.shared.resources.ble_err_not_pm5
import nl.ergobuddy.shared.resources.ble_err_no_rower_data
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 16-bit id of a characteristic: `xxxx` from CE06xxxx-43E5-... (PM5) or from 0000xxxx-0000-1000-8000-00805f9b34fb (standard). */
internal fun shortId(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFF).toInt()

internal fun appVersion(ctx: Context): String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

private fun logFile(dir: File, prefix: String, deviceName: String): File {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    val safe = deviceName.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "device" }
    return File(dir, "$prefix-$stamp-$safe.jsonl.gz")
}

private fun setupErrorText(e: SetupError?): String = when (e) {
    SetupError.NOT_PM5 -> str(Res.string.ble_err_not_pm5)
    SetupError.NO_ROWER_DATA -> str(Res.string.ble_err_no_rower_data)
    SetupError.NO_HEART_RATE -> str(Res.string.ble_err_no_heart_rate)
    null -> ""
}

/**
 * An ergometer over Bluetooth: WaterRower/ComModule or another FTMS rower ([ErgDeviceKind.FTMS_ROWER]) or a Concept2 PM5 ([ErgDeviceKind.PM5]).
 * The bytes go through the parsers in :core; every packet is also written to a raw log file for later analysis. Connecting is idempotent and reconnects
 * with backoff; [disconnect] ends it and closes the log.
 */
class BleErgometerSource(
    context: Context,
    private val address: String,
    private val deviceName: String,
    override val kind: ErgDeviceKind,
    private val logDir: File,
    policy: ReconnectPolicy = ReconnectPolicy.WORKOUT,
    autoConnect: Boolean = false,
) : ErgometerSource {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val baseCaps = ErgCapabilities.of(kind)
    private val _caps = MutableStateFlow(baseCaps)
    override val capabilities: StateFlow<ErgCapabilities> = _caps.asStateFlow()
    private val _events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 8192)
    override val events: Flow<ErgEvent> = _events.asSharedFlow()
    private var log: RawLogWriter? = null
    private var forceCurve = false

    private val processor = ErgProcessor(kind) { t, text -> log?.note(t, text) }

    private val link = GattLink(
        context = appContext, address = address, deviceName = deviceName, policy = policy,
        plan = { has -> (if (kind == ErgDeviceKind.PM5) GattPlans.pm5(has) else GattPlans.ftms(has)).also { forceCurve = it.forceCurve } },
        planError = { setupErrorText(it.error) },
        onState = { s ->
            _state.value = s
            log?.note(SystemClock.elapsedRealtimeNanos(), "state $s")
        },
        onValue = ::onValue,
        onLinkDown = { t -> emit(processor.flush(t)) },
        onNote = { t, text -> log?.note(t, text) },
        autoConnect = autoConnect,
    )

    override fun connect() {
        if (log == null) {
            val kindName = if (kind == ErgDeviceKind.PM5) BleDeviceKind.PM5.name else BleDeviceKind.FTMS_ROWER.name
            log = RawLogWriter(
                logFile(logDir, "erg-raw", deviceName),
                RawLogFormat.header(deviceName, kindName, address, SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), appVersion(appContext)),
            )
            // what the maker needs to read a log from a phone: which phone and system; nothing of the owner (no account, no name, no heart rate device)
            log?.note(SystemClock.elapsedRealtimeNanos(), "info phone=${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT}")
        }
        link.connect()
    }

    override fun disconnect() {
        link.disconnect()
        log?.close()
        log = null
    }

    private fun onValue(uuid: UUID, value: ByteArray, t: Long, isRead: Boolean) {
        val packet = RawErgPacket(shortId(uuid), value, t)
        log?.packet(packet)
        if (isRead && uuid.toString() == GattPlans.PM5_FIRMWARE) return // only logged
        emit(processor.feed(packet))
        val caps = processor.capabilities(baseCaps.copy(forceCurve = forceCurve))
        if (caps != _caps.value) _caps.value = caps
    }

    private fun emit(events: List<ErgEvent>) {
        for (e in events) _events.tryEmit(e)
    }
}

/** A heart rate strap (Heart Rate Service 0x180D): notifications on Heart Rate Measurement. Only plausible values with skin contact become readings. */
class BleHeartRateSource(
    context: Context,
    private val address: String,
    private val deviceName: String,
    private val logDir: File,
    policy: ReconnectPolicy = ReconnectPolicy.WORKOUT,
    autoConnect: Boolean = false,
) : HeartRateSource {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _caps = MutableStateFlow(HeartRateCapabilities(sensorContact = false, rrIntervals = false))
    override val capabilities: StateFlow<HeartRateCapabilities> = _caps.asStateFlow()
    private val _readings = MutableSharedFlow<HeartRateReading>(extraBufferCapacity = 256)
    override val readings: Flow<HeartRateReading> = _readings.asSharedFlow()
    private var log: RawLogWriter? = null

    private val link = GattLink(
        context = appContext, address = address, deviceName = deviceName, policy = policy,
        plan = { has -> GattPlans.heartRate(has) },
        planError = { setupErrorText(it.error) },
        onState = { s -> _state.value = s; log?.note(SystemClock.elapsedRealtimeNanos(), "state $s") },
        onValue = ::onValue,
        onLinkDown = {},
        onNote = { t, text -> log?.note(t, text) },
        autoConnect = autoConnect,
    )

    override fun connect() {
        if (log == null) {
            log = RawLogWriter(
                logFile(logDir, "hr-raw", deviceName),
                RawLogFormat.header(deviceName, BleDeviceKind.HEART_RATE.name, address, SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), appVersion(appContext)),
            )
        }
        link.connect()
    }

    override fun disconnect() {
        link.disconnect()
        log?.close()
        log = null
    }

    private fun onValue(uuid: UUID, value: ByteArray, t: Long, isRead: Boolean) {
        log?.packet(RawErgPacket(shortId(uuid), value, t))
        val m = HeartRateParser.parse(value)
        if (m == null) {
            Log.d(TAG, "Unreadable heart rate packet (${value.size} bytes)")
            return
        }
        val caps = HeartRateCapabilities(sensorContact = m.contactSupported || _caps.value.sensorContact, rrIntervals = m.rrMs.isNotEmpty() || _caps.value.rrIntervals)
        if (caps != _caps.value) _caps.value = caps
        if (m.valid) _readings.tryEmit(HeartRateReading(timeMs = t / 1_000_000, bpm = m.bpm, contact = m.contact))
    }

    private companion object { const val TAG = "BleHeartRateSource" }
}
