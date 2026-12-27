package nl.ergobuddy.core.sim

import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** One simulated stroke. */
data class SimStroke(val timeMs: Long, val strokeCount: Int, val powerW: Double, val splitSec: Double, val spm: Double, val heartRate: Double)

/** Output of one simulation step: the strokes that happened during the step and the status sample at the end of it. */
data class SimStep(val strokes: List<SimStroke>, val sample: WorkoutSample)

/** Concept2 pace formula: watts = 2.80 / pace^3 with pace in seconds per metre. */
object RowingPhysics {
    /** Split in seconds per 500 m for a power in watts; null for no power. */
    fun splitFromPower(watts: Double): Double? = if (watts <= 0.0) null else 500.0 * (2.80 / watts).pow(1.0 / 3.0)

    /** Power in watts for a split in seconds per 500 m. */
    fun powerFromSplit(splitSec: Double): Double = 2.80 / (splitSec / 500.0).pow(3.0)

    /** Boat speed in metres per second for a power in watts. */
    /** The power at which the Concept2 formula gives [mps] metres a second (the inverse of [speedFromPower]). */
    fun powerFromSpeed(mps: Double): Double = if (mps <= 0.0) 0.0 else 2.80 * mps * mps * mps

    fun speedFromPower(watts: Double): Double = if (watts <= 0.0) 0.0 else (watts / 2.80).pow(1.0 / 3.0)
}

/**
 * Deterministic, steppable rower simulation (no clock, no coroutines): used by the demo ergometer source and by tests.
 *
 * - Power follows the commanded effort ([targetPowerW]) with a first-order lag plus small noise; split follows from power through [RowingPhysics].
 * - Stroke rate follows power (or [targetSpm] when set); a stroke is emitted every 60 / spm seconds, only while power is above 0.
 * - Heart rate follows power with a slow first-order response (time constant [hrTauSec]) towards a steady state value.
 * - Distance is integrated from boat speed.
 *
 * Simulated time starts at 0; [advance] moves it forward. Time acceleration is therefore just calling [advance] more often.
 */
class RowerSimulator(
    seed: Int = 7,
    startHeartRate: Double = 70.0,
    private val powerTauSec: Double = 2.0,
    private val hrTauSec: Double = 25.0,
    private val noise: Double = 0.02,
) {
    private val random = Random(seed)

    /** Commanded power (W). Set to 0 to stop rowing. */
    var targetPowerW: Double = 0.0

    /** Optional fixed stroke rate; null derives it from power. */
    var targetSpm: Double? = null

    /** Wander of the stroke rate around [targetSpm] in strokes per minute (a slow wave); 0 = exactly the target. */
    var spmVariation: Double = 0.0

    /** Optional fixed steady-state heart rate (bpm); null derives it from power. */
    var heartRateOverride: Double? = null

    var timeMs: Long = 0
        private set
    var powerW: Double = 0.0
        private set
    var heartRate: Double = startHeartRate
        private set
    var distanceM: Double = 0.0
        private set
    var strokeCount: Int = 0
        private set

    private var strokePhaseSec = 0.0

    /** Steady-state heart rate for a power. */
    fun steadyHeartRate(watts: Double): Double = heartRateOverride ?: (if (watts <= 0.0) 70.0 else 85.0 + 0.4 * watts)

    /** Stroke rate for a power. */
    fun spmFor(watts: Double): Double = targetSpm?.let { it + spmVariation * sin(timeMs / 1000.0 * 0.45) } ?: (16.0 + (watts - 100.0) * 0.06).coerceIn(14.0, 36.0)

    /** Advances simulated time by [dtSec] seconds (in small internal steps) and reports what happened. */
    fun advance(dtSec: Double): SimStep {
        val strokes = ArrayList<SimStroke>()
        var remaining = dtSec
        while (remaining > 1e-9) {
            val dt = minOf(0.1, remaining)
            remaining -= dt
            step(dt, strokes)
        }
        return SimStep(strokes, sample())
    }

    private fun step(dt: Double, strokes: MutableList<SimStroke>) {
        timeMs += (dt * 1000).toLong()
        val wobble = 1.0 + noise * sin(timeMs / 1000.0 * 1.7) + noise * 0.5 * (random.nextDouble() * 2 - 1)
        powerW += (targetPowerW * wobble - powerW) * (dt / powerTauSec).coerceAtMost(1.0)
        if (targetPowerW <= 0.0 && powerW < 1.0) powerW = 0.0
        heartRate += (steadyHeartRate(powerW) - heartRate) * (dt / hrTauSec)
        distanceM += RowingPhysics.speedFromPower(powerW) * dt
        if (powerW > 0.0) {
            val spm = spmFor(powerW)
            strokePhaseSec += dt
            val period = 60.0 / spm
            if (strokePhaseSec >= period) {
                strokePhaseSec -= period
                strokeCount++
                strokes.add(SimStroke(timeMs, strokeCount, powerW, RowingPhysics.splitFromPower(powerW) ?: 0.0, spm, heartRate))
            }
        } else {
            strokePhaseSec = 0.0
        }
    }

    /** The current values as a sample; SPM is 0 when the rower is not rowing. */
    fun sample(): WorkoutSample {
        val rowing = powerW > 0.0
        return WorkoutSample(
            timeMs = timeMs,
            powerW = powerW,
            spm = if (rowing) spmFor(powerW) else 0.0,
            heartRate = heartRate,
            distanceM = distanceM,
            strokeCount = strokeCount,
        )
    }
}
