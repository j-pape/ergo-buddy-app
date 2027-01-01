package nl.ergobuddy.core.session

/**
 * How long a point of the 1 Hz series holds until the next one. The clock stands still in a pause, but points can be missing (a lost connection): a
 * point never holds longer than [MAX_HOLD_SEC] seconds, and the last point holds one second. Distance (`SampleFile.distanceFromWatts`) and energy
 * ([nl.ergobuddy.core.energy.Energy]) share this rule, so both read the same series the same way.
 */
object SampleHold {
    const val MAX_HOLD_SEC = 5

    /** Seconds that point [i] of [samples] holds. */
    fun holdSec(samples: List<SamplePoint>, i: Int): Int =
        if (i + 1 < samples.size) (samples[i + 1].tSec - samples[i].tSec).coerceIn(0, MAX_HOLD_SEC) else 1
}
