package nl.ergobuddy.core.energy

import nl.ergobuddy.core.profile.daysFromCivil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeriodsTest {
    private fun ms(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) = (daysFromCivil(y, m, d) * 24 + h) * 3_600_000L + min * 60_000L
    private fun entry(y: Int, m: Int, d: Int, wh: Double = 100.0, h: Int = 12, demo: Boolean = false) = EnergyEntry(ms(y, m, d, h), wh, demo)
    private fun season(y: Int, m: Int, d: Int) = EnergyPeriods.periodOf(PeriodType.SEASON, ms(y, m, d), 0)

    @Test
    fun `31 August and 1 September are different seasons`() {
        assertNotEquals(season(2026, 8, 31), season(2026, 9, 1))
        assertEquals(season(2026, 9, 1), season(2027, 8, 31))
        assertEquals(2025, season(2026, 8, 31).seasonStartYear)
        assertEquals(2026, season(2026, 12, 31).seasonStartYear)
        assertEquals(2026, season(2027, 1, 1).seasonStartYear)
    }

    @Test
    fun `a week starts on Monday`() {
        // 2026-12-14 is a Monday
        val monday = EnergyPeriods.periodOf(PeriodType.WEEK, ms(2026, 12, 14, 0, 0), 0)
        assertEquals(monday, EnergyPeriods.periodOf(PeriodType.WEEK, ms(2026, 12, 20, 23, 59), 0))
        assertNotEquals(monday, EnergyPeriods.periodOf(PeriodType.WEEK, ms(2026, 12, 21, 0, 0), 0))
        assertNotEquals(monday, EnergyPeriods.periodOf(PeriodType.WEEK, ms(2026, 12, 13, 23, 59), 0))
        assertEquals(14, monday.start!!.day)
        assertEquals(12, monday.start!!.month)
        assertEquals(1, monday.start!!.weekday)
    }

    @Test
    fun `a week over the new year`() {
        val p = EnergyPeriods.periodOf(PeriodType.WEEK, ms(2027, 1, 1), 0)
        assertEquals(2026, p.start!!.year)
        assertEquals(28, p.start!!.day)
    }

    @Test
    fun `the local time zone decides`() {
        // 23:30 UTC on Sunday 31 August is already 1 September in +120 minutes
        val utc = ms(2026, 8, 31, 23, 30)
        assertNotEquals(EnergyPeriods.periodOf(PeriodType.SEASON, utc, 0), EnergyPeriods.periodOf(PeriodType.SEASON, utc, 120))
        assertEquals(PeriodType.MONTH, EnergyPeriods.periodOf(PeriodType.MONTH, utc, 120).type)
        assertEquals(9, EnergyPeriods.periodOf(PeriodType.MONTH, utc, 120).start!!.month)
        assertEquals(8, EnergyPeriods.periodOf(PeriodType.MONTH, utc, 0).start!!.month)
    }

    @Test
    fun `the total of the current period`() {
        val entries = listOf(entry(2026, 12, 14, 100.0), entry(2026, 12, 15, 250.0), entry(2026, 12, 1, 400.0), entry(2026, 10, 1, 1000.0))
        val now = ms(2026, 12, 16)
        assertEquals(PeriodTotal(EnergyPeriods.periodOf(PeriodType.WEEK, now, 0), true, 350.0, 2), EnergyPeriods.total(entries, PeriodType.WEEK, now, 0))
        assertEquals(750.0, EnergyPeriods.total(entries, PeriodType.MONTH, now, 0)!!.totalWh)
        assertEquals(1750.0, EnergyPeriods.total(entries, PeriodType.SEASON, now, 0)!!.totalWh)
        assertEquals(4, EnergyPeriods.total(entries, PeriodType.ALL, now, 0)!!.workouts)
    }

    @Test
    fun `an empty period falls back to the latest one of that type with workouts`() {
        val entries = listOf(entry(2026, 11, 3, 100.0), entry(2026, 11, 20, 200.0), entry(2026, 5, 1, 999.0), entry(2025, 12, 1, 50.0))
        val now = ms(2027, 1, 12)
        val week = EnergyPeriods.total(entries, PeriodType.WEEK, now, 0)!!
        assertFalse(week.current)
        assertEquals(16, week.id.start!!.day) // the week of Monday 16 November
        assertEquals(200.0, week.totalWh)
        val month = EnergyPeriods.total(entries, PeriodType.MONTH, now, 0)!!
        assertFalse(month.current)
        assertEquals(11, month.id.start!!.month)
        assertEquals(300.0, month.totalWh)
        assertEquals(2, month.workouts)
        val s = EnergyPeriods.total(entries, PeriodType.SEASON, now, 0)!!
        assertTrue(s.current) // January 2027 is in season 2026/2027, which has the November workouts
        assertEquals(300.0, s.totalWh)
        val later = ms(2027, 9, 10)
        val next = EnergyPeriods.total(entries, PeriodType.SEASON, later, 0)!!
        assertFalse(next.current)
        assertEquals(2026, next.id.seasonStartYear)
        assertTrue(EnergyPeriods.total(entries, PeriodType.ALL, later, 0)!!.current)
    }

    @Test
    fun `demo sessions and sessions without energy never count`() {
        val entries = listOf(entry(2026, 12, 14, 100.0, demo = true), EnergyEntry(ms(2026, 12, 15), null, false))
        assertNull(EnergyPeriods.total(entries, PeriodType.ALL, ms(2026, 12, 16), 0))
        val more = entries + entry(2026, 12, 16, 70.0)
        val t = EnergyPeriods.total(more, PeriodType.ALL, ms(2026, 12, 16), 0)!!
        assertEquals(70.0, t.totalWh)
        assertEquals(1, t.workouts)
    }

    @Test
    fun `no sessions no total`() {
        assertNull(EnergyPeriods.total(emptyList(), PeriodType.SEASON, ms(2026, 12, 16), 0))
    }
}
