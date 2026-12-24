package nl.ergobuddy.group

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.EngineRunner
import nl.ergobuddy.core.group.RowingStatus
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutRunner
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState

/** A screen that comes up this soon after the start was there from the start: a slow phone needs a few seconds. */
private const val JOIN_GRACE_MS = 5_000L
/** The line of the first block waits longer: a slow phone needs two seconds to turn and show the workout. */
private const val FIRST_LINE_AFTER_MS = 2_500L
private const val BLOCK_LINE_AFTER_MS = 1_000L
private const val LINE_AFTER_MS = 700L
/** Hardly anything: every phone looks right on the group's second, so the word comes with the number on the screen. */
private const val COUNTDOWN_AFTER_MS = 40L

/**
 * The solo workout, on the group's clock: the same engine and recorder, but time is what the group says ([elapsedMs] since the common start), never
 * the rowing machine's. So every phone is in the same block at the same moment, whoever rows or stands still.
 */
class GroupRunner(
    workout: Workout,
    workoutId: String?,
    ftp: EffectiveFtp?,
    private val elapsedMs: () -> Long,
) : WorkoutRunner {
    private val runner = EngineRunner(workout, workoutId, ftp, EngineConfig(paced = true))

    override val workout: Workout get() = runner.workout
    override val ticksAlone: Boolean get() = true
    override val speaksTogether: Boolean get() = true

    // looks on the group's own quarter seconds, a hair after them: every phone sees a new second at the same moment, however it came in
    override fun untilNextLookMs(everyMs: Long): Long = everyMs - now() % everyMs + 2

    /**
     * Lines everybody gets at the same moment start a fixed time after it, on the group's clock: a phone looks four times a second and a slow one
     * needs a while, and both are within that time. What is about the own rowing is not the same for anybody and is not held back.
     */
    override fun lineDelayMs(type: MotivationType, state: WorkoutState): Long {
        val now = now()
        val second = now / 1000 * 1000
        val at = when (type) {
            MotivationType.BLOCK_START -> state.totalElapsedMs - state.blockElapsedMs + if (state.blockIndex == 0) FIRST_LINE_AFTER_MS else BLOCK_LINE_AFTER_MS
            MotivationType.COUNTDOWN -> second + COUNTDOWN_AFTER_MS
            MotivationType.HALFWAY, MotivationType.NEXT_BLOCK_PREVIEW, MotivationType.LAST_10_SECONDS -> second + LINE_AFTER_MS
            else -> return 0
        }
        return maxOf(0, at - now)
    }

    private fun now() = maxOf(0L, elapsedMs())

    // the engine's clock starts at the group's start, also for a phone that comes in later; what went by before that is not its own
    override fun start(nowMs: Long): WorkoutState {
        val gone = now()
        if (gone > JOIN_GRACE_MS) return runner.startLate(gone)
        runner.start(0)
        return runner.tick(now())
    }

    override fun onSample(sample: WorkoutSample): WorkoutState = runner.onSample(sample.copy(timeMs = now()))

    override fun tick(nowMs: Long): WorkoutState = runner.tick(now())

    override fun buildRecord(completed: Boolean, startedAtMs: Long, state: WorkoutState): SessionRecord =
        runner.buildRecord(completed, startedAtMs, state)
}

/**
 * What counts for the score of this moment: in the own target or not, standing still, or no data from the machine (or the heart rate band for a
 * heart rate target), which the group's 80 % rule counts against being placed.
 */
fun rowingStatus(state: WorkoutState, connected: Boolean): RowingStatus = when {
    !connected -> RowingStatus.NO_DATA
    state.target?.status == TargetStatus.IN_RANGE -> RowingStatus.IN_TARGET
    state.target?.status == TargetStatus.TOO_LOW || state.target?.status == TargetStatus.TOO_HIGH -> RowingStatus.OFF_TARGET
    (state.live.powerW ?: 0.0) <= 0.0 -> RowingStatus.STANDSTILL
    else -> RowingStatus.NO_DATA
}
