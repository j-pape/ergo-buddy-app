package nl.ergobuddy.core.workout

import kotlin.math.floor

/**
 * Five heart rate zones derived from the maximum heart rate. Lower bounds are 60/70/80/90 % of [maxHr], rounded half up; a bound belongs to the
 * zone above it. For max 185: Z1 below 111, Z2 111-129, Z3 130-147, Z4 148-166, Z5 167 and up (matches the designs).
 */
class HeartRateZones private constructor(val lowerBounds: List<Int>, val maxHr: Int, val restHr: Int) {
    /**
     * Zones from percentages. With [restHr] 0 the bounds are plain percentages of [maxHr]; with a resting heart rate they follow Karvonen (heart rate
     * reserve): `rest + percent * (max - rest)`.
     */
    constructor(maxHr: Int = DEFAULT_MAX_HR, boundaryPercents: List<Int> = DEFAULT_PERCENTS, restHr: Int = 0) :
        this(boundsFromPercents(maxHr, boundaryPercents, restHr), maxHr, restHr)

    init {
        require(maxHr > 0) { "maxHr must be positive" }
        require(restHr in 0 until maxHr) { "restHr must be below maxHr" }
        require(lowerBounds.size == 4 && lowerBounds.zipWithNext().all { (a, b) -> a < b }) { "Need 4 increasing zone bounds" }
    }

    /** Zone 1..5 for a heart rate. */
    fun zoneOf(bpm: Double): Int {
        var zone = 1
        for (bound in lowerBounds) if (bpm >= bound) zone++
        return zone
    }

    fun zoneOf(bpm: Int): Int = zoneOf(bpm.toDouble())

    /** Lower bound (inclusive) of a zone; zone 1 starts at 0. */
    fun lowerBound(zone: Int): Int {
        require(zone in 1..5)
        return if (zone == 1) 0 else lowerBounds[zone - 2]
    }

    /** Upper bound (exclusive) of a zone; null for zone 5 (open ended). */
    fun upperBound(zone: Int): Int? {
        require(zone in 1..5)
        return if (zone == 5) null else lowerBounds[zone - 1]
    }

    companion object {
        const val DEFAULT_MAX_HR = 185
        val DEFAULT_PERCENTS = listOf(60, 70, 80, 90)

        /** Zones with custom lower bounds (bpm) for zones 2 to 5, e.g. from a lab test or a watch. */
        fun fromLowerBounds(maxHr: Int, lowerBounds: List<Int>): HeartRateZones = HeartRateZones(lowerBounds, maxHr, 0)

        private fun boundsFromPercents(maxHr: Int, percents: List<Int>, restHr: Int): List<Int> {
            require(maxHr > 0) { "maxHr must be positive" }
            require(restHr in 0 until maxHr) { "restHr must be below maxHr" }
            require(percents.size == 4 && percents.zipWithNext().all { (a, b) -> a < b }) { "Need 4 increasing boundary percentages" }
            return percents.map { floor(restHr + (maxHr - restHr) * it / 100.0 + 0.5).toInt() }
        }
    }
}
