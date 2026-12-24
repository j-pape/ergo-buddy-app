package nl.ergobuddy.core.workout

import nl.ergobuddy.core.present.roundHalfUpInt

/**
 * Light target for rest blocks ("blijven bewegen houdt de spieren soepel"): 30 to 50 percent of FTP, for the gauge only.
 * The rest stays silent, standing still is never wrong and it never counts in the time on target (the engine takes care of both).
 * Rests shorter than [MIN_REST_SEC] (Tabata's 10 s) get no target.
 */
object RestTargets {
    const val MIN_PCT = 30
    const val MAX_PCT = 50
    const val MIN_REST_SEC = 60

    /** [workout] with a light power target on every long enough rest block that has none. */
    fun apply(workout: Workout, ftpW: Int): Workout {
        if (ftpW <= 0) return workout
        val lo = roundHalfUpInt(ftpW * MIN_PCT / 100.0)
        val hi = roundHalfUpInt(ftpW * MAX_PCT / 100.0)
        return workout.copy(blocks = workout.blocks.map { b ->
            val seconds = b.durationSec
            if (b.kind == BlockKind.REST && b.target == null && seconds >= MIN_REST_SEC) b.copy(target = Target.Power(lo, hi)) else b
        })
    }
}
