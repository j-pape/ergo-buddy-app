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

/** What the simulated rower is asked to do: [powerW] 0 means stop rowing; [spm] null derives the stroke rate from the power. */
data class DemoEffort(val powerW: Double, val spm: Double? = null, val spmVariation: Double = 0.0)

/**
 * A simulated WaterRower-like ergometer: realistic data at about 1 Hz plus a stroke event per stroke (see [RowerSimulator] for the model).
 *
 * - [setEffort] is the hook for a debug panel (push the rower too low, in range or too high).
 * - [timeScale] speeds up simulated time (2 = twice as fast): the event timestamps are simulated time, so an engine fed by them runs accelerated too.
 *   For tests, drive [RowerSimulator] directly instead of this class.
 */
class DemoErgometerSource(
    private val scope: CoroutineScope,
    timeScale: Double = 1.0,
    private val simulator: RowerSimulator = RowerSimulator(),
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
            while (isActive) {
                // one simulated second per step; at timeScale 10 that is 100 ms of real time
                delay((1000.0 / scale.value).toLong().coerceAtLeast(1))
                if (paused) continue
                val e = effort.value
                simulator.targetPowerW = e.powerW
                simulator.targetSpm = e.spm
                simulator.spmVariation = e.spmVariation
                val step = simulator.advance(1.0)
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
}
