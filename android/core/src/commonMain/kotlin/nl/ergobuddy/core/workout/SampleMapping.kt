package nl.ergobuddy.core.workout

import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.erg.ErgStroke

/**
 * Maps a device sample to the engine's input. The sample time is the phone receipt time (never the device clock, which can jump).
 * A heart rate from a separate band overrides the one of the device ([heartRateOverride]).
 */
fun ErgSample.toWorkoutSample(heartRateOverride: Int? = null): WorkoutSample = WorkoutSample(
    timeMs = phoneNanos / 1_000_000,
    powerW = powerW?.toDouble(),
    spm = strokeRateSpm,
    heartRate = (heartRateOverride ?: heartRate)?.toDouble(),
    distanceM = distanceM,
    strokeCount = strokeCount,
)

/** A stroke as engine input: carries the stroke counter, so it also counts as activity for the auto-pause (PM5 reports strokes separately). */
fun ErgStroke.toWorkoutSample(heartRateOverride: Int? = null): WorkoutSample = WorkoutSample(
    timeMs = phoneNanos / 1_000_000,
    powerW = powerW?.toDouble(),
    spm = spm,
    heartRate = (heartRateOverride ?: heartRate)?.toDouble(),
    strokeCount = strokeCount,
)
