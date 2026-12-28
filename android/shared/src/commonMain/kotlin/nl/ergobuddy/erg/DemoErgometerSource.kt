package nl.ergobuddy.erg

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.ergobuddy.core.erg.ErgCapabilities
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.sim.RowerSimulator
import nl.ergobuddy.core.sim.toErgSample
import nl.ergobuddy.core.sim.toErgStroke
import kotlin.time.TimeSource

/** What the simulated rower is asked to do: [powerW] 0 means stop rowing; [spm] null derives the stroke rate from the power. */
data class DemoEffort(val powerW: Double, val spm: Double? = null, val spmVariation: Double = 0.0)

/**
 * A simulated WaterRower-like ergometer: realistic data at about 1 Hz plus a stroke event per stroke (see [RowerSimulator] for the model).
 *
 * - [setEffort] is the hook for a debug panel (push the rower too low, in range or too high).
 * - [timeScale] speeds up simulated time (2 = twice as fast): the event timestamps are simulated time, so an engine fed by them runs accelerated too.
 *   For tests, drive [RowerSimulator] directly instead of this class.
 * - With a [realTime] (the app: [live]) simulated time follows real time: a step that comes late covers the time that went by, so that late timers do not add
 *   up. Without one every step is exactly a second, which keeps tests on virtual time deterministic.
 */
class DemoErgometerSource(
    private val scope: CoroutineScope,
    timeScale: Double = 1.0,
    private val simulator: RowerSimulator = RowerSimulator(),
    private val realTime: TimeSource? = null,
) : ErgometerSource {
    override val kind: ErgDeviceKind = ErgDeviceKind.DEMO_WATERROWER

    private val _state = MutableStateFlow<ErgConnState>(ErgConnState.Idle)
    override val state: StateFlow<ErgConnState> = _state.asStateFlow()
    private val _capabilities = MutableStateFlow(ErgCapabilities.of(ErgDeviceKind.DEMO_WATERROWER).copy(heartRate = true))
    override val capabilities: StateFlow<ErgCapabilities> = _capabilities.asStateFlow()
    private val _events = MutableSharedFlow<ErgEvent>(extraBufferCapacity = 1024)
    override val events: Flow<ErgEvent> = _events.asSharedFlow()

    private val effort = MutableStateFlow(DemoEffort(0.0))
    private val scale = MutableStateFlow(timeScale)
    private var job: Job? = null

    /** The simulated rower stops and its clock with it: nothing is sent until this is false again. */
    var paused = false

    /** Current time acceleration factor. */
    val timeScale: Double get() = scale.value

    fun setEffort(powerW: Double, spm: Double? = null, spmVariation: Double = 0.0) {
        effort.value = DemoEffort(powerW, spm, spmVariation)
    }

    fun setTimeScale(scale: Double) {
        require(scale > 0.0) { "timeScale must be positive" }
        this.scale.value = scale
    }

    override fun connect() {
        if (job?.isActive == true) return
        _state.value = ErgConnState.Connecting
        job = scope.launch {
            delay(300)
            _state.value = ErgConnState.Connected("Demo-roeimachine")
            var mark = realTime?.markNow()
            var behindMs = 0.0
            while (isActive) {
                // one simulated second per step; at timeScale 10 that is 100 ms of real time
                val speed = scale.value
                delay((1000.0 / speed).toLong().coerceAtLeast(1))
                val passed = mark?.elapsedNow()?.inWholeMicroseconds
                mark = realTime?.markNow()
                if (paused) { behindMs = 0.0; continue }
                // how far the simulated time is behind the real time; never ahead of it
                val before = simulator.timeMs
                if (passed != null) behindMs = (behindMs + passed / 1000.0 * speed).coerceAtMost(MAX_CATCH_UP_MS)
                val e = effort.value
                simulator.targetPowerW = e.powerW
                simulator.targetSpm = e.spm
                simulator.spmVariation = e.spmVariation
                val step = simulator.advance((behindMs / 1000.0).coerceAtLeast(1.0))
                if (passed != null) behindMs = (behindMs - (simulator.timeMs - before)).coerceAtLeast(0.0)
                for (s in step.strokes) _events.tryEmit(ErgEvent.Stroke(s.toErgStroke()))
                _events.tryEmit(ErgEvent.Sample(step.sample.toErgSample()))
            }
        }
    }

    override fun disconnect() {
        job?.cancel()
        job = null
        _state.value = ErgConnState.Idle
    }

    companion object {
        /** The most one step catches up: after a longer standstill the simulated rower just goes on. */
        private const val MAX_CATCH_UP_MS = 10_000.0

        /** The simulated rower of the app: its time follows the real time. */
        fun live(scope: CoroutineScope): DemoErgometerSource = DemoErgometerSource(scope, realTime = TimeSource.Monotonic)
    }
}
