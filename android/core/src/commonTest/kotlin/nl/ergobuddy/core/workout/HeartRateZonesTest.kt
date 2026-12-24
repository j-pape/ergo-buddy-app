package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HeartRateZonesTest {
    private val zones = HeartRateZones(185)

    @Test
    fun boundariesMatchTheDesigns() {
        assertEquals(listOf(111, 130, 148, 167), zones.lowerBounds)
    }

    @Test
    fun zoneOfValues() {
        assertEquals(1, zones.zoneOf(60))
        assertEquals(1, zones.zoneOf(110))
        assertEquals(2, zones.zoneOf(111))
        assertEquals(2, zones.zoneOf(129))
        assertEquals(3, zones.zoneOf(130))
        assertEquals(3, zones.zoneOf(147.9))
        assertEquals(4, zones.zoneOf(148))
        assertEquals(4, zones.zoneOf(166))
        assertEquals(5, zones.zoneOf(167))
        assertEquals(5, zones.zoneOf(200))
    }

    @Test
    fun otherMaxHeartRate() {
        assertEquals(listOf(120, 140, 160, 180), HeartRateZones(200).lowerBounds)
    }

    @Test
    fun zoneRanges() {
        assertEquals(0, zones.lowerBound(1))
        assertEquals(111, zones.upperBound(1))
        assertEquals(148, zones.lowerBound(4))
        assertNull(zones.upperBound(5))
    }

    @Test
    fun invalidInputIsRejected() {
        assertFailsWith<IllegalArgumentException> { HeartRateZones(0) }
        assertFailsWith<IllegalArgumentException> { HeartRateZones(185, listOf(60, 70, 70, 90)) }
    }
}
