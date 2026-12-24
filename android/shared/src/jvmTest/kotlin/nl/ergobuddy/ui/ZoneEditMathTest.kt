package nl.ergobuddy.ui

import nl.ergobuddy.ui.settings.hrBoundFromPct
import nl.ergobuddy.ui.settings.hrBoundPct
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ZoneEditMathTest {
    @Test fun percentOfMax() {
        assertEquals(111, hrBoundFromPct(60, 185, 0))
        assertEquals(60, hrBoundPct(111, 185, 0))
        assertEquals(167, hrBoundFromPct(90, 185, 0))
    }

    @Test fun percentOfReserveWithKarvonen() {
        assertEquals(133, hrBoundFromPct(60, 185, 55))
        assertEquals(60, hrBoundPct(133, 185, 55))
    }
}

class ValidHrPctTest {
    // max 185 without reserve: lower bounds of zones 2 to 5 are 111, 130, 148, 167
    private val bounds = listOf(111, 130, 148, 167)

    @Test fun anAcceptablePercentageIsReturned() {
        assertEquals(65, nl.ergobuddy.ui.settings.validHrPct("65", 2, bounds, 185, 0))
        assertEquals(65, nl.ergobuddy.ui.settings.validHrPct(" 65 ", 2, bounds, 185, 0))
        assertEquals(95, nl.ergobuddy.ui.settings.validHrPct("95", 5, bounds, 185, 0))
    }

    @Test fun mustStayBetweenTheNeighbours() {
        assertNull(nl.ergobuddy.ui.settings.validHrPct("75", 2, bounds, 185, 0), "75 % = 139 bpm is above the bound of zone 3 (130)")
        assertNull(nl.ergobuddy.ui.settings.validHrPct("60", 3, bounds, 185, 0), "60 % = 111 bpm equals the bound of zone 2")
        assertNull(nl.ergobuddy.ui.settings.validHrPct("80", 3, bounds, 185, 0), "80 % = 148 bpm equals the bound of zone 4")
        assertEquals(71, nl.ergobuddy.ui.settings.validHrPct("71", 3, bounds, 185, 0))
        assertNull(nl.ergobuddy.ui.settings.validHrPct("80", 5, bounds, 185, 0), "below the bound of zone 4")
    }

    @Test fun invalidText() {
        for (t in listOf("", "x", "0", "100", "-5", "6,5")) assertNull(nl.ergobuddy.ui.settings.validHrPct(t, 3, bounds, 185, 0), t)
    }

    @Test fun karvonenUsesTheReserve() {
        val b = listOf(133, 146, 159, 172) // max 185, rest 55
        assertEquals(60, nl.ergobuddy.ui.settings.validHrPct("60", 2, b, 185, 55))
        assertNull(nl.ergobuddy.ui.settings.validHrPct("80", 2, b, 185, 55))
    }
}
