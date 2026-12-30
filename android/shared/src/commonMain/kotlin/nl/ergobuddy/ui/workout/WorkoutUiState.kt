package nl.ergobuddy.ui.workout

import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutState

/** Which ergometer the workout runs on (for the label in the status row). */
enum class ErgLabel { DEMO, FTMS, PM5 }

/** Everything the (stateless) workout screen needs. */
data class WorkoutUiState(
    val workout: Workout,
    val engine: WorkoutState,
    val zones: HeartRateZones = HeartRateZones(),
    val ergLabel: ErgLabel = ErgLabel.DEMO,
    val ergDot: ConnectionDot = ConnectionDot.CONNECTED,
    /** State of the heart rate strap; null = no strap in use. */
    val hrDot: ConnectionDot? = ConnectionDot.CONNECTED,
    val voiceOn: Boolean = true,
    /** Set during the ramp test: phase, step, warnings; the screen then shows no total and offers "Ik kan niet meer". */
    val ramp: nl.ergobuddy.core.ramp.RampInfo? = null,
    /** The library id of the workout, when it has one (the screen words an all-out FTP test block differently). */
    val workoutId: String? = null,
)

/** State of the debug panel (demo control). */
data class DebugUiState(
    val visible: Boolean = false,
    /** The demo rower can be steered; with a real device only stop is available. */
    val demoControls: Boolean = true,
    val auto: Boolean = true,
    val powerW: Int = 150,
    val spm: Int = 22,
    val timeScale: Int = 1,
)

/** Everything the user can do on the workout screen. */
interface WorkoutActions {
    fun onToggleVoice()
    fun onRequestStop()
    fun onConfirmStop()
    fun onCancelStop()
    fun onToggleDebug()
    fun onDebugAuto()
    fun onDebugPreset(preset: nl.ergobuddy.core.sim.EffortPreset)
    fun onDebugPower(w: Int)
    fun onDebugSpm(spm: Int)
    fun onDebugTimeScale(scale: Int)
}
