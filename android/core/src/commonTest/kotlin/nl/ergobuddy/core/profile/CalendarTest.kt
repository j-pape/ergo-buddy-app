package nl.ergobuddy.core.profile

import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarTest {
    @Test
    fun epochStartIsAThursday() {
        assertEquals(CivilDate(1970, 1, 1, 4), civilDateOf(0))
    }

    @Test
    fun knownDates() {
        // 21 December 2026 is a Monday (the date of the designs)
        val ms = daysFromCivil(2026, 12, 21) * 86_400_000L + 3_600_000L
        assertEquals(CivilDate(2026, 12, 21, 1), civilDateOf(ms))
        assertEquals(CivilDate(2024, 2, 29, 4), civilDateOf(daysFromCivil(2024, 2, 29) * 86_400_000L))
        assertEquals(CivilDate(1969, 12, 31, 3), civilDateOf(-1))
    }

    @Test
    fun offsetMovesTheDate() {
        val ms = daysFromCivil(2026, 12, 21) * 86_400_000L + 23 * 3_600_000L // 23:00 UTC
        assertEquals(21, civilDateOf(ms, 0).day)
        assertEquals(22, civilDateOf(ms, 60).day) // 00:00 next day in CET
    }

    @Test
    fun roundTrip() {
        for (d in listOf(-1000L, 0L, 12345L, 20000L)) {
            val c = civilDateOf(d * 86_400_000L)
            assertEquals(d, c.epochDay)
        }
    }
}
