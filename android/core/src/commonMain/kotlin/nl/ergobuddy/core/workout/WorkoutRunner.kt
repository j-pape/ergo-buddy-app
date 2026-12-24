package nl.ergobuddy.core.workout

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionRecorder

/**
 * What the workout view model drives: a fixed workout through the [WorkoutEngine] ([EngineRunner]), or an open-ended one such as the ramp test.
 * [workout] is the workout as far as it is known (it grows during the ramp test).
 */
interface WorkoutRunner {
    val workout: Workout

    /** The workout goes on also before a first sample arrives: its time is set from outside (a group workout). */
    val ticksAlone: Boolean get() = false

    /** Others hear the same lines at the same moments, maybe in the same room: coming lines are made ready and started at an agreed moment. */
    val speaksTogether: Boolean get() = false

    /** How long to wait with the line of an event of [type], so that every phone starts it at the same moment. */
    fun lineDelayMs(type: nl.ergobuddy.core.motivation.MotivationType, state: WorkoutState): Long = 0

    /** How long until the screen looks again, when it wants to look every [everyMs]. */
    fun untilNextLookMs(everyMs: Long): Long = everyMs

    fun start(nowMs: Long): WorkoutState
    fun onSample(sample: WorkoutSample): WorkoutState
    fun tick(nowMs: Long): WorkoutState
    fun buildRecord(completed: Boolean, startedAtMs: Long, state: WorkoutState): SessionRecord
}

/** A fixed workout: the engine for the live state and the [SessionRecorder] for what is stored. Behaviour is exactly what it was before the runner existed. */
class EngineRunner(
    override val workout: Workout,
    workoutId: String? = null,
    ftp: EffectiveFtp? = null,
    config: EngineConfig = EngineConfig(),
) : WorkoutRunner {
    private val engine = WorkoutEngine(workout, config)
    private val recorder = SessionRecorder(workout, workoutId, ftp)

    override fun start(nowMs: Long): WorkoutState = engine.start(nowMs)

    /** For a workout that began [goneMs] ago without this phone, see [WorkoutEngine.startLate]. */
    fun startLate(goneMs: Long): WorkoutState = engine.startLate(goneMs)

    override fun onSample(sample: WorkoutSample): WorkoutState = engine.onSample(sample).also { recorder.onSample(sample, it) }

    override fun tick(nowMs: Long): WorkoutState = engine.tick(nowMs)

    override fun buildRecord(completed: Boolean, startedAtMs: Long, state: WorkoutState): SessionRecord =
        recorder.build(completed, startedAtMs, state.totalElapsedMs, state.blockResults)
}
