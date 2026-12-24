package nl.ergobuddy.core.sim

import nl.ergobuddy.core.erg.ErgSample
import nl.ergobuddy.core.erg.ErgStroke
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.roundToInt

private const val NANOS_PER_MS = 1_000_000L

/** The simulated status sample as the device layer would deliver it (rounded like a real monitor: whole watts, whole seconds of split). */
fun WorkoutSample.toErgSample(): ErgSample = ErgSample(
    phoneNanos = timeMs * NANOS_PER_MS,
    distanceM = distanceM,
    strokeRateSpm = spm,
    heartRate = heartRate?.roundToInt(),
    paceSec500 = powerW?.let { RowingPhysics.splitFromPower(it) }, // what a machine would report for this power
    powerW = powerW?.roundToInt(),
    strokeCount = strokeCount,
    elapsedSec = (timeMs / 1000).toInt(),
)

fun SimStroke.toErgStroke(): ErgStroke = ErgStroke(
    phoneNanos = timeMs * NANOS_PER_MS,
    strokeCount = strokeCount,
    powerW = powerW.roundToInt(),
    splitSec500 = splitSec,
    spm = spm,
    heartRate = heartRate.roundToInt(),
)
