package nl.ergobuddy.core.history

import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.workout.HeartRateZones
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val DAY = 86_400_000L

private fun at(y: Int, m: Int, d: Int, hour: Int = 10) = daysFromCivil(y, m, d) * DAY + hour * 3_600_000L

class HistoryStatsTest {
    private val now = at(2026, 12, 21) // a Monday

    private fun s(ms: Long, min: Int, km: Int? = null, id: String? = "duur-45") = SessionBrief(ms, min * 60, km, id)

    @Test
    fun last7DaysUsesARollingWindow() {
        val l = HistoryStats.last7Days(listOf(s(at(2026, 12, 20), 32, 8000), s(at(2026, 12, 15), 44, 9000), s(at(2026, 12, 13), 20), s(now + 1000, 5)), now)
        assertEquals(Last7Days(2, 76 * 60, 17000), l)
    }

    @Test
    fun weeklyMinutesCountsPerMondayWeekOldestFirst() {
        val sessions = listOf(s(at(2026, 12, 20), 30), s(at(2026, 12, 21), 20), s(at(2026, 12, 14), 40), s(at(2026, 12, 15), 20), s(at(2026, 10, 1), 99))
        val w = HistoryStats.weeklyMinutes(sessions, now, 0, weeks = 4)
        // 21 Dec is a Monday: the current week has 20 min; the week of 14-20 Dec has 30 + 40 + 20 = 90
        assertEquals(listOf(0, 0, 90, 20), w)
    }

    @Test
    fun theChangeComparesRollingSevenDayWindows() {
        val sessions = listOf(s(at(2026, 12, 20), 56), s(at(2026, 12, 12), 50)) // 56 min in the last 7 days, 50 min in the 7 days before
        assertEquals(12, HistoryStats.last7DaysChangePercent(sessions, now))
        assertEquals(-100, HistoryStats.last7DaysChangePercent(listOf(s(at(2026, 12, 12), 50)), now))
        assertNull(HistoryStats.last7DaysChangePercent(listOf(s(at(2026, 12, 20), 56)), now))
    }

    @Test
    fun zoneSharesAddUpToOneHundred() {
        val zones = HeartRateZones(185)
        val samples = List(10) { SamplePoint(it, 100, 100, 20, 140) } + List(10) { SamplePoint(it, 100, 120, 20, 140) } + List(10) { SamplePoint(it, 100, 140, 20, 140) } +
            listOf(SamplePoint(1, 100, null, 20, 140))
        val shares = HistoryStats.hrZoneShares(samples, zones)
        assertEquals(listOf(34, 33, 33, 0, 0), shares.sortedDescending())
        assertEquals(100, shares.sum())
        assertEquals(List(5) { 0 }, HistoryStats.hrZoneShares(emptyList(), zones))
    }

    @Test
    fun powerBandParsing() {
        assertEquals(210..230, HistoryStats.powerBand("210–230 W"))
        assertNull(HistoryStats.powerBand("140–150 bpm"))
        assertNull(HistoryStats.powerBand("1:55–1:59 /500m"))
        assertNull(HistoryStats.powerBand(""))
    }
}

class WorkoutSuggestionTest {
    private val now = at(2026, 12, 21)

    private fun s(daysAgo: Int, id: String) = SessionBrief(now - daysAgo * DAY, 1800, null, id)

    private fun suggest(sessions: List<SessionBrief>, ftp: Boolean = true) = WorkoutSuggestion.suggest(sessions, ftp, now, 0)

    @Test fun firstWorkoutIsEasy() = assertEquals("rustig-duur-30", suggest(emptyList()))

    @Test fun afterAHardSessionYesterdayRecover() = assertEquals("duurtraining-3x10", suggest(listOf(s(1, "drempel-3x8"))))

    @Test fun afterAHardSessionToday() = assertEquals("herstelroeien-20", suggest(listOf(s(0, "sprint-8x30"))))

    @Test fun afterAnEasySessionDoThreshold() = assertEquals("drempel-3x8", suggest(listOf(s(2, "duur-45"))))

    @Test fun thresholdAlreadyThisWeekGivesIntervals() = assertEquals("interval-6x3", suggest(listOf(s(2, "duur-45"), s(4, "drempel-2x15"))))

    @Test fun suggestsAnFtpTestOnceEveryTwoMonths() {
        // no test ever: counted from the first session
        assertEquals("drempel-3x8", suggest(listOf(s(30, "duur-45"), s(2, "duur-45")), ftp = false), "first session 30 days ago: not yet")
        assertEquals("ramp-test", suggest(listOf(s(70, "duur-45"), s(2, "duur-45"))), "first session 70 days ago, no test since")
        // counted from the last test, whichever test it was
        assertEquals("drempel-3x8", suggest(listOf(s(80, "duur-45"), s(40, "ramp-test"), s(2, "duur-45"))), "tested 40 days ago")
        assertEquals("ramp-test", suggest(listOf(s(80, "ftp-test-20"), s(65, "ramp-test"), s(2, "duur-45"))), "last test 65 days ago")
        assertEquals("drempel-3x8", suggest(listOf(s(62, "duur-45"), s(60, "ramp-test"), s(2, "duur-45"))), "60 days is still inside two months")
        assertEquals("drempel-3x8", suggest(listOf(s(80, "duur-45"), s(40, "ftp-test-8"), s(2, "duur-45"))), "the 2 x 8 minute test resets the two months too")
        assertEquals("ramp-test", suggest(listOf(s(80, "ftp-test-8"), s(65, "duur-45"), s(2, "duur-45"))), "and is the one that is counted from; the suggestion is still the ramp test")
    }

    @Test fun demoSessionsNeverCountForSuggestions() {
        val demo = SessionBrief(now - 70 * DAY, 1800, null, "duur-45", demo = true)
        assertEquals("rustig-duur-30", suggest(listOf(demo)), "only demo rows: nothing rowed yet")
        assertEquals("drempel-3x8", suggest(listOf(demo, s(2, "duur-45"))), "a demo session 70 days ago does not start the two months")
    }

    @Test fun demoSessionsDoNotCountInTheTotals() {
        val real = SessionBrief(now - DAY, 1800, 6000, "duur-45")
        val demo = SessionBrief(now - DAY, 3600, 9000, "duur-45", demo = true)
        val week = HistoryStats.last7Days(listOf(real, demo), now)
        assertEquals(1, week.workouts)
        assertEquals(1800, week.seconds)
        assertEquals(6000, week.distanceM)
        assertEquals(30, HistoryStats.weeklyMinutes(listOf(real, demo), now, 0).sum())
    }

    @Test fun everySuggestionExists() {
        val ids = listOf("rustig-duur-30", "ramp-test", "ftp-test-20", "herstelroeien-20", "duurtraining-3x10", "drempel-3x8", "interval-6x3")
        for (id in ids) assertEquals(id, nl.ergobuddy.core.workout.library.WorkoutLibrary.byId(id)?.id)
    }
}
