package nl.ergobuddy.ui.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.ergobuddy.core.ble.HeartRateMerger
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.toWorkoutSample
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.erg.toDot
import nl.ergobuddy.ui.workout.ErgLabel
import kotlin.time.TimeSource

/** What the screen of a game shows of the devices. */
data class GameDevicesState(
    val ergLabel: ErgLabel = ErgLabel.DEMO,
    val ergDot: ConnectionDot = ConnectionDot.SEARCHING,
    /** The state of the heart rate strap; null = no strap in use. */
    val hrDot: ConnectionDot? = null,
    /** A real device was not found in time and nothing has started: the screen offers "Opnieuw zoeken" and "Demo gebruiken". */
    val notFound: Boolean = false,
)

/**
 * The rowing machine and the heart rate strap (or the simulated rower) of a game: connects them, turns what they send into [WorkoutSample]s on the clock
 * of the source (the simulated time for the demo), merges the strap's heart rate into them, and offers the search again and the demo when a machine is
 * not found. Nothing here is specific to a game; a view model owns one and gives it a scope and what to do with a sample.
 */
class GameDevices(
    private val scope: CoroutineScope,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources,
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    private val notFoundAfterMs: Long = 10_000,
    /** True while nothing has started, so that "not found" is only said then. */
    private val notStartedYet: () -> Boolean = { true },
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val onSample: (WorkoutSample) -> Unit,
) {
    private val _state = MutableStateFlow(GameDevicesState())
    val state: StateFlow<GameDevicesState> = _state.asStateFlow()

    private val hrMerger = HeartRateMerger()
    private var attachJob: Job? = null
    private var watchJob: Job? = null
    private var realErg: ErgometerSource? = null
    private var lastSourceMs = 0L
    private var lastRealMark = timeSource.markNow()

    /** The simulated rower, when it is the one in use. */
    var demo: DemoErgometerSource? = null
        private set
    var ergKind: ErgDeviceKind? = null
        private set

    /** The name the rowing machine advertises; null for the simulated one or when it is not known. */
    var ergName: String? = null
        private set
    var strapUsed = false
        private set

    fun start() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { attach(sourcesProvider(scope)) }
    }

    private fun attach(sources: WorkoutSources) {
        attachJob?.cancel()
        attachJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            demo = sources.demo
            realErg = if (sources.demo == null) sources.ergometer else null
            val erg = sources.ergometer
            ergKind = erg.kind
            ergName = sources.ergometerName
            val label = when (erg.kind) {
                ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> ErgLabel.PM5
                ErgDeviceKind.FTMS_ROWER -> ErgLabel.FTMS
                ErgDeviceKind.DEMO_WATERROWER -> if (sources.demo != null) ErgLabel.DEMO else ErgLabel.FTMS
            }
            _state.update { it.copy(ergLabel = label, hrDot = if (sources.heartRate != null) ConnectionDot.SEARCHING else if (sources.demo != null) ConnectionDot.CONNECTED else null) }
            // start collecting before connecting: the sources have no replay
            launch(start = CoroutineStart.UNDISPATCHED) {
                erg.events.collect {
                    when (it) {
                        is ErgEvent.Sample -> sample(it.sample.toWorkoutSample(hrFor(it.sample.phoneNanos / 1_000_000)))
                        is ErgEvent.Stroke -> sample(it.stroke.toWorkoutSample(hrFor(it.stroke.phoneNanos / 1_000_000)))
                    }
                }
            }
            launch { erg.state.collect { st -> _state.update { it.copy(ergDot = st.toDot(), notFound = if (st is ErgConnState.Connected) false else it.notFound) } } }
            sources.heartRate?.let { hr ->
                launch(start = CoroutineStart.UNDISPATCHED) { hr.readings.collect { hrMerger.onStrapReading(it.timeMs, it.bpm) } }
                launch { hr.state.collect { st -> _state.update { it.copy(hrDot = st.toDot()) } } }
                hr.connect()
            }
            erg.connect()
            if (sources.demo == null) watchForNotFound(erg)
        }
    }

    private fun sample(ws: WorkoutSample) {
        lastSourceMs = maxOf(lastSourceMs, ws.timeMs)
        lastRealMark = timeSource.markNow()
        onSample(ws)
    }

    /** The strap's heart rate (if fresh) wins over the one of the machine. */
    private fun hrFor(timeMs: Long): Int? = hrMerger.strapAt(timeMs).also { if (it != null) strapUsed = true }

    /** The strap's heart rate at the clock of the source now, or null without a fresh one. */
    fun strapHeartRate(): Int? = hrMerger.strapAt(lastSourceMs)

    /**
     * The clock of the source now: the time of the last sample plus what went by since, at most a second (a rower that sends nothing does not move the
     * clock on); null before the first sample.
     */
    fun sourceNow(): Long? {
        if (lastSourceMs == 0L) return null
        val ahead = (lastRealMark.elapsedNow().inWholeMilliseconds * (demo?.timeScale ?: 1.0)).toLong().coerceAtMost(1000)
        return lastSourceMs + ahead
    }

    /**
     * The clock of the source for the countdown: like [sourceNow], but it runs on while a machine sends nothing (the samples of a real machine are stamped
     * with the phone's clock). The simulated rower sends every second and waits with the app, so there it is [sourceNow].
     */
    fun countdownClock(): Long? {
        if (lastSourceMs == 0L) return null
        if (demo != null) return sourceNow()
        return lastSourceMs + lastRealMark.elapsedNow().inWholeMilliseconds
    }

    /** The time of the last sample. */
    val lastSampleMs: Long get() = lastSourceMs

    private fun watchForNotFound(erg: ErgometerSource) {
        watchJob?.cancel()
        watchJob = scope.launch {
            delay(notFoundAfterMs)
            if (notStartedYet() && erg.state.value !is ErgConnState.Connected) _state.update { it.copy(notFound = true) }
        }
    }

    /** "Opnieuw zoeken": try the real device again for another while. */
    fun retrySearch() {
        val erg = realErg ?: return
        _state.update { it.copy(notFound = false) }
        erg.disconnect()
        erg.connect()
        watchForNotFound(erg)
    }

    /** "Demo gebruiken": give up on the real device and use the simulated one. */
    fun useDemo() {
        realErg?.disconnect()
        watchJob?.cancel()
        _state.update { it.copy(notFound = false) }
        val d = demoFactory(scope)
        attach(WorkoutSources(d, null, d))
    }

    /** The app went out of sight or came back: the simulated rower waits (nothing is rowed unseen). */
    fun setInForeground(shown: Boolean) {
        demo?.paused = !shown
        if (shown && demo != null) lastRealMark = timeSource.markNow()
    }

    /** Ends the connections' collectors and the search; the sources themselves are released by whoever made them. */
    fun stop() {
        demo?.disconnect()
        attachJob?.cancel()
        watchJob?.cancel()
    }
}
