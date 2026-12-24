package nl.ergobuddy.core.profile

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.sim.RowingPhysics

/**
 * Six power zones as percent of FTP. Lower bounds of zones 2 to 6 default to 55/75/90/105/120 % (Z1 herstel, Z2 duur, Z3 tempo, Z4 drempel,
 * Z5 VO2max, Z6 anaerobic/sprint); for FTP 200 that is 110/150/180/210/240 W (matches the designs). A bound belongs to the zone above it.
 */
class PowerZones(val ftpW: Int, val boundaryPercents: List<Int> = DEFAULT_PERCENTS) {
    init {
        require(ftpW > 0) { "ftpW must be positive" }
        require(boundaryPercents.size == 5 && boundaryPercents.zipWithNext().all { (a, b) -> a < b } && boundaryPercents.first() > 0) {
            "Need 5 increasing positive boundary percentages"
        }
    }

    /** Lower bounds in watts of zones 2 to 6. */
    val lowerBoundsW: List<Int> = boundaryPercents.map { roundHalfUpInt(ftpW * it / 100.0) }

    /** Zone 1..6 for a power. */
    fun zoneOf(watts: Double): Int {
        var zone = 1
        for (b in lowerBoundsW) if (watts >= b) zone++
        return zone
    }

    /** Lower bound (inclusive) in watts; zone 1 starts at 0. */
    fun lowerBound(zone: Int): Int {
        require(zone in 1..6)
        return if (zone == 1) 0 else lowerBoundsW[zone - 2]
    }

    /** Upper bound (exclusive) in watts; null for zone 6 (open ended). */
    fun upperBound(zone: Int): Int? {
        require(zone in 1..6)
        return if (zone == 6) null else lowerBoundsW[zone - 1]
    }

    /** Split range of a zone as whole seconds per 500 m (fastest, slowest); null ends for the open sides (zone 1 has no slowest, zone 6 no fastest). */
    fun splitRange(zone: Int): SplitRange {
        val lo = lowerBound(zone)
        val hi = upperBound(zone)
        return SplitRange(
            fastestSec = hi?.let { Pace.splitSec(it.toDouble()) },
            slowestSec = if (lo > 0) Pace.splitSec(lo.toDouble()) else null,
        )
    }

    companion object {
        val DEFAULT_PERCENTS = listOf(55, 75, 90, 105, 120)
    }
}

/** Whole-second split bounds of a zone; null = open ended on that side. */
data class SplitRange(val fastestSec: Int?, val slowestSec: Int?)

/** Rowing pace conversions (Concept2 formula, watt = 2.80 / pace^3). Splits are always whole seconds in the app. */
object Pace {
    /** Split in whole seconds per 500 m (rounded half up) for a power; null for no power. */
    fun splitSec(watts: Double): Int? = RowingPhysics.splitFromPower(watts)?.let { roundHalfUpInt(it) }

    /**
     * Unrounded split in seconds per 500 m for a power; null for no power. THE conversion for every live and recorded split in the app:
     * the machine's own split is not used (it is not reliable and differs per device).
     */
    fun splitFromWatts(watts: Double?): Double? = watts?.let { RowingPhysics.splitFromPower(it) }

    /** Power in watts (rounded half up) for a split in seconds per 500 m. */
    fun watts(splitSec: Double): Int = roundHalfUpInt(RowingPhysics.powerFromSplit(splitSec))

    /** Power per kilogram of body weight, one decimal's worth of precision is left to the caller. */
    fun wattsPerKg(watts: Double, weightKg: Double): Double = watts / weightKg
}
