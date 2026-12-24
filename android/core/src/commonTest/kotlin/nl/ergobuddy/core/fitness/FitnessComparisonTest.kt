package nl.ergobuddy.core.fitness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FitnessComparisonTest {
    private fun compared(list: List<FitnessMeasurement>, since: Long? = null) =
        FitnessComparer.compare(list, null, since) as FitnessComparison.Compared

    private fun missing(list: List<FitnessMeasurement>, since: Long? = null) =
        FitnessComparer.compare(list, null, since) as FitnessComparison.NotEnoughData

    @Test
    fun indexUsesRestingHeartRatePlus20Or80() {
        assertEquals(80, hr0(null))
        assertEquals(75, hr0(55))
        assertEquals(2.0, fitnessIndex(measurement(0.0, 120.0), null))
        assertNull(fitnessIndex(measurement(0.0, 120.0, heart = 80.0), null))
    }

    @Test
    fun tellsHowManyMeasurementsAreStillNeeded() {
        val data = missing(history(150.0).take(2))
        assertEquals(NotComparableReason.TOO_FEW_MEASUREMENTS, data.reason)
        assertEquals(2, data.collected)
        assertEquals(9, data.stillNeeded)
        assertEquals(11, missing(emptyList()).stillNeeded)
    }

    @Test
    fun sameWattsIsNoChange() {
        val r = compared(history(150.0, 150.0, 151.0, 149.0, 150.0, 150.0))
        assertEquals(FitnessVerdict.NO_CHANGE, r.verdict)
        assertEquals(140, r.referenceHr)
        assertEquals(150.0, r.baselineW, 1e-9)
        assertEquals(150.0, r.recentW, 1e-9)
    }

    @Test
    fun betterNeedsThreeWorkoutsInARow() {
        val two = history(150.0, *DoubleArray(6) { 168.0 })
        assertEquals(FitnessVerdict.NO_CHANGE, compared(two).verdict)
        val r = compared(two + measurement(36.0, 168.0))
        assertEquals(FitnessVerdict.BETTER, r.verdict)
        assertEquals(0.12, r.change, 1e-9)
        assertEquals(168.0, r.recentW, 1e-9)
    }

    @Test
    fun lowerNeedsFourWorkoutsInARow() {
        val three = history(150.0, *DoubleArray(7) { 132.0 })
        assertEquals(FitnessVerdict.NO_CHANGE, compared(three).verdict)
        assertEquals(FitnessVerdict.LOWER, compared(three + measurement(39.0, 132.0)).verdict)
    }

    @Test
    fun aChangeBelowTenPercentIsNoChange() {
        fun verdict(factor: Double) = compared(history(150.0, *DoubleArray(10) { 150.0 * factor })).verdict
        assertEquals(FitnessVerdict.NO_CHANGE, verdict(1.099))
        assertEquals(FitnessVerdict.BETTER, verdict(1.101))
        assertEquals(FitnessVerdict.NO_CHANGE, verdict(0.901))
        assertEquals(FitnessVerdict.LOWER, verdict(0.899))
    }

    @Test
    fun noisyDataNeedsABiggerChange() {
        val noisy = history(150.0, 185.0, 140.0, 185.0, 140.0, 185.0, 140.0, 185.0)
        val r = compared(noisy)
        assertTrue(r.change > FitnessConfig.UP_MIN_CHANGE)
        assertTrue(r.change < FitnessConfig.UP_SE_FACTOR * r.standardError)
        assertEquals(FitnessVerdict.NO_CHANGE, r.verdict)
    }

    @Test
    fun theBaselineStaysTheFirstSix() {
        val list = history(150.0, *DoubleArray(20) { 165.0 })
        assertEquals(150.0, compared(list).baselineW, 1e-9)
    }

    @Test
    fun onlyMeasurementsAfterTheLastTestCount() {
        val list = history(150.0, *DoubleArray(12) { 165.0 })
        val data = missing(list, since = 21 * DAY)
        assertEquals(10, data.collected)
    }

    @Test
    fun conditionsOnSpreadAndIntensity() {
        fun at(days: List<Double>, ftp: (Int) -> Int = { 200 }) = days.mapIndexed { i, d -> measurement(d, 150.0, ftp = ftp(i)) }
        val base = listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(NotComparableReason.RECENT_TOO_CLOSE_TOGETHER, missing(at(base + listOf(20.0, 22.0, 24.0, 26.0, 29.0))).reason)
        assertEquals(NotComparableReason.RECENT_TOO_SPREAD_OUT, missing(at(base + listOf(20.0, 30.0, 40.0, 45.0, 49.0))).reason)
        assertEquals(NotComparableReason.PERIODS_TOO_CLOSE, missing(at(base + listOf(6.0, 9.0, 12.0, 15.0, 16.0))).reason)
        val data = missing(at(history(150.0, 150.0, 150.0, 150.0, 150.0, 150.0).map { it.timeMs / DAY.toDouble() }) { if (it < 6) 200 else 250 })
        assertEquals(NotComparableReason.INTENSITY_DIFFERS, data.reason)
        assertEquals(0, data.stillNeeded)
    }

    @Test
    fun strangeStrokeRatesAreLeftOut() {
        val list = history(150.0, 150.0, 150.0, 150.0, 150.0, 150.0) + measurement(33.0, 190.0, spm = 27.0) + measurement(36.0, 150.0, spm = null)
        val used = FitnessComparer.comparisonMeasurements(list)
        assertEquals(12, used.size)
        assertTrue(used.none { it.avgSpm == 27.0 })
    }

    @Test
    fun anotherMachineOrHeartRateSourceStartsOver() {
        val old = history(150.0, 150.0, 150.0, 150.0, 150.0, 150.0)
        for (next in listOf(measurement(33.0, 170.0, machine = "pm5"), measurement(33.0, 170.0, source = HeartRateSource.ERGOMETER))) {
            assertEquals(1, missing(old + next).collected)
        }
        // switching back does not reuse the earlier series
        val back = old + measurement(33.0, 170.0, machine = "pm5") + measurement(36.0, 150.0)
        assertEquals(1, missing(back).collected)
    }

    @Test
    fun aRestingHeartRateShiftsBothPeriodsTheSameWay() {
        val r = FitnessComparer.compare(history(150.0, *DoubleArray(6) { 165.0 }), 50) as FitnessComparison.Compared
        assertEquals(0.10, r.change, 1e-9)
        assertEquals(150.0, r.baselineW, 1e-9)
    }

    @Test
    fun trendDoesNotBridgeGaps() {
        val list = history(150.0, *DoubleArray(6) { 165.0 }) + measurement(70.0, 170.0) + measurement(73.0, 172.0) + measurement(100.0, 171.0)
        val trend = FitnessTrends.build(list, null, nowMs = 101 * DAY)
        assertEquals(140, trend.referenceHr)
        assertEquals(15, trend.points.size)
        assertEquals(listOf(12, 2), trend.line.map { it.size }, "the single last point gets no line")
        assertEquals(171.0, trend.line[1][1].watts, 1e-9)
        assertEquals(false, trend.noRecentMeasurements)
    }

    @Test
    fun trendShowsBothAveragesOnceThereIsAComparison() {
        val trend = FitnessTrends.build(history(150.0, *DoubleArray(6) { 165.0 }), null, nowMs = 34 * DAY)
        assertEquals(150.0, assertNotNull(trend.baselineW), 1e-9)
        assertEquals(165.0, assertNotNull(trend.recentW), 1e-9)
    }

    @Test
    fun trendReportsThatThereAreNoRecentMeasurements() {
        val list = history(150.0).take(3)
        assertEquals(false, FitnessTrends.build(list, null, nowMs = (6 + 28) * DAY).noRecentMeasurements)
        val old = FitnessTrends.build(list, null, nowMs = (6 + 29) * DAY)
        assertEquals(true, old.noRecentMeasurements)
        assertEquals(6 * DAY, old.lastMeasurementMs)
        assertNull(old.baselineW)
        val empty = FitnessTrends.build(emptyList(), null, nowMs = 0)
        assertNull(empty.referenceHr)
        assertEquals(false, empty.noRecentMeasurements)
    }
}
