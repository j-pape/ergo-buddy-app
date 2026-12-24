package nl.ergobuddy.core.profile

import nl.ergobuddy.core.workout.HeartRateZones
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {
    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 172, maxHr = 185, ftpW = 200)

    @Test
    fun ageAndEstimatedMaxHr() {
        assertEquals(40, ageInYears(1986, 2026))
        assertEquals(180, estimatedMaxHr(1986, 2026))
        assertEquals(0, ageInYears(2030, 2026))
    }

    @Test
    fun ownMaxHrWinsOverEstimate() {
        assertEquals(EffectiveMaxHr(185, estimated = false), sanne.effectiveMaxHr(2026))
        assertEquals(EffectiveMaxHr(180, estimated = true), sanne.copy(maxHr = null).effectiveMaxHr(2026))
    }

    @Test
    fun percentMaxZonesMatchTheDesigns() {
        assertEquals(listOf(111, 130, 148, 167), sanne.heartRateZones(2026).lowerBounds)
    }

    @Test
    fun karvonenUsesTheHeartRateReserve() {
        val zones = HeartRateZones(185, restHr = 55)
        // 55 + 0.6 * 130 = 133, 55 + 0.7 * 130 = 146, 159, 172
        assertEquals(listOf(133, 146, 159, 172), zones.lowerBounds)
        val viaProfile = sanne.copy(hrZoneMethod = HrZoneMethod.KARVONEN, restHr = 55).heartRateZones(2026)
        assertEquals(zones.lowerBounds, viaProfile.lowerBounds)
    }

    @Test
    fun karvonenWithoutRestHrFallsBackToPercentMax() {
        val zones = sanne.copy(hrZoneMethod = HrZoneMethod.KARVONEN, restHr = null).heartRateZones(2026)
        assertEquals(listOf(111, 130, 148, 167), zones.lowerBounds)
    }

    @Test
    fun customHrBoundsOverrideTheMethod() {
        val zones = sanne.copy(hrZoneBounds = listOf(120, 135, 150, 170)).heartRateZones(2026)
        assertEquals(listOf(120, 135, 150, 170), zones.lowerBounds)
        assertEquals(185, zones.maxHr)
    }

    @Test
    fun ownFtpIsNotEstimated() {
        assertEquals(EffectiveFtp(200, estimated = false), sanne.effectiveFtp())
    }

    @Test
    fun estimatedFtpFollowsSexAndWeight() {
        assertEquals(EffectiveFtp(125, estimated = true), sanne.copy(ftpW = null).effectiveFtp()) // 120 + 3 = 123 -> 125
        assertEquals(150, FtpEstimator.estimate(Sex.MAN, 75.0))
        assertEquals(140, FtpEstimator.estimate(Sex.ONBEKEND, 75.0))
        assertEquals(140, FtpEstimator.estimate(null, 75.0))
        assertEquals(170, FtpEstimator.estimate(Sex.MAN, 95.0))
        assertEquals(130, FtpEstimator.estimate(Sex.MAN, 55.0))
    }

    @Test
    fun estimatedFtpIsClamped() {
        assertEquals(FtpEstimator.MIN_W, FtpEstimator.estimate(Sex.VROUW, 30.0))
        assertEquals(FtpEstimator.MAX_W, FtpEstimator.estimate(Sex.MAN, 300.0))
    }

    @Test
    fun estimatedFtpRoundsToFiveWatts() {
        assertEquals(155, FtpEstimator.estimate(Sex.MAN, 78.0)) // 153 -> 155
        assertEquals(150, FtpEstimator.estimate(Sex.MAN, 76.0)) // 151 -> 150
        assertEquals(155, FtpEstimator.estimate(Sex.MAN, 77.5)) // 152.5 -> 155 (half up)
    }

    @Test
    fun wattsPerKg() {
        assertEquals(200.0 / 78.0, sanne.ftpWattsPerKg(), 1e-9)
    }
}

class PowerZonesTest {
    private val zones = PowerZones(200)

    @Test
    fun boundsMatchTheDesigns() {
        assertEquals(listOf(110, 150, 180, 210, 240), zones.lowerBoundsW)
        assertEquals(0, zones.lowerBound(1))
        assertEquals(150, zones.upperBound(2))
        assertNull(zones.upperBound(6))
    }

    @Test
    fun zoneOfWatts() {
        assertEquals(1, zones.zoneOf(109.0))
        assertEquals(2, zones.zoneOf(110.0))
        assertEquals(4, zones.zoneOf(209.9))
        assertEquals(5, zones.zoneOf(210.0))
        assertEquals(6, zones.zoneOf(500.0))
    }

    @Test
    fun customBoundsAreUsed() {
        val z = PowerZones(200, listOf(50, 70, 85, 100, 115))
        assertEquals(listOf(100, 140, 170, 200, 230), z.lowerBoundsW)
    }

    @Test
    fun splitRangesHaveOpenEnds() {
        assertNull(zones.splitRange(1).slowestSec)
        assertNull(zones.splitRange(6).fastestSec)
        val z4 = zones.splitRange(4)
        assertTrue(z4.fastestSec!! < z4.slowestSec!!)
    }

    @Test
    fun splitAndWattsRoundTrip() {
        // 2:00 split is about 203 W with the Concept2 formula
        assertEquals(203, Pace.watts(120.0))
        assertEquals(120, Pace.splitSec(203.0))
        assertNull(Pace.splitSec(0.0))
    }

    @Test
    fun splitIsWholeSeconds() {
        // 500 * (2.8 / 200)^(1/3) = 120.5...: whole seconds, never decimals
        val s = Pace.splitSec(200.0)!!
        assertTrue(s == 120 || s == 121)
    }

    @Test
    fun invalidBoundsAreRejected() {
        kotlin.test.assertFailsWith<IllegalArgumentException> { PowerZones(200, listOf(55, 55, 90, 105, 120)) }
        kotlin.test.assertFailsWith<IllegalArgumentException> { PowerZones(0) }
    }
}

class FtpTestEvaluationTest {
    @Test
    fun ftpIsNinetyFivePercentOfTheAverage() {
        val r = FtpTest.evaluate(20 * 60, 210.0)!!
        assertEquals(200, r.ftpW) // 199.5 -> 200
        assertEquals(210.0, r.avgPowerW)
        assertEquals(190, FtpTest.evaluate(1200, 200.0)!!.ftpW)
    }

    @Test
    fun exactlyEighteenMinutesIsEnough() {
        assertEquals(190, FtpTest.evaluate(18 * 60, 200.0)!!.ftpW)
        assertNull(FtpTest.evaluate(18 * 60 - 1, 200.0))
    }

    @Test
    fun noPowerIsNoResult() {
        assertNull(FtpTest.evaluate(1200, null))
        assertNull(FtpTest.evaluate(1200, 0.0))
        assertNull(FtpTest.evaluate(1200, -5.0))
        assertFalse(FtpTest.evaluate(1200, 100.0) == null)
    }
}
