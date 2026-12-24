package nl.ergobuddy.core.plan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MON = 0
private const val TUE = 1
private const val WED = 2
private const val THU = 3
private const val SAT = 5
private const val SUN = 6

class PlanProgressTest {
    private val progress = PlanProgress()
    private val fixed = progress.start(request(days = listOf(1, 4, 6)), ftpW = 200)
    private val flexible = progress.start(request())

    private fun day(week: Int, offset: Int) = MONDAY + 7L * (week - 1) + offset

    private fun rowed(w: PlannedWorkout, day: Long) = CompletedSession(w.workoutId, day, 2400)

    private fun RunningPlan.week(number: Int) = plan.weeks[number - 1]

    private fun view(running: RunningPlan, week: Int, sessions: List<CompletedSession>, today: Long) =
        progress.weekView(running, running.week(week), sessions, today)

    private fun allOf(running: RunningPlan, week: Int) = running.week(week).workouts.map { rowed(it, day(week, (it.weekday ?: 1) - 1)) }

    @Test
    fun todayOnATrainingDayAndARestDay() {
        val monday = assertIs<PlanToday.TrainingDay>(progress.today(fixed, emptyList(), MONDAY))
        assertEquals(1, monday.week)
        assertEquals(8, monday.weeks)
        assertEquals(1, monday.workout.weekday)
        assertEquals(3, monday.total)
        val tuesday = assertIs<PlanToday.RestDay>(progress.today(fixed, listOf(rowed(monday.workout, MONDAY)), day(1, TUE)))
        assertEquals(day(1, THU), tuesday.next!!.day)
        assertEquals(1, tuesday.done)
        val done = assertIs<PlanToday.RestDay>(progress.today(fixed, listOf(rowed(monday.workout, MONDAY)), MONDAY))
        assertTrue(done.doneToday)
    }

    @Test
    fun beforeTheStartTheFirstWorkoutIsNext() {
        val today = assertIs<PlanToday.RestDay>(progress.today(fixed, emptyList(), MONDAY - 3))
        assertEquals(MONDAY, today.next!!.day)
    }

    @Test
    fun freeStoppedAndOtherWorkoutsDoNotCount() {
        val planned = fixed.week(1).workouts.first()
        val sessions = listOf(
            CompletedSession(null, MONDAY, 1800),
            CompletedSession(planned.workoutId, MONDAY, 600, completed = false),
            CompletedSession("losroeien-15", MONDAY, 900),
            CompletedSession(planned.workoutId, MONDAY - 1, 1800),
        )
        assertEquals(0, view(fixed, 1, sessions, MONDAY).done)
    }

    @Test
    fun anFtpTestTakesThePlaceOfOneHardWorkout() {
        val hard = fixed.week(1).workouts.filter { it.stimulus.hard }
        val test = CompletedSession("ramp-test", day(1, THU), 1800)
        val view = view(fixed, 1, listOf(test), day(1, THU))
        assertEquals(1, view.done)
        assertEquals(hard.single { it.weekday == 4 }.key, view.items.single { it.status == PlanStatus.DONE }.workout.key)
        // the planned workout itself still counts first, the test then takes the other hard one
        val both = view(fixed, 1, listOf(rowed(hard[1], day(1, THU)), test), day(1, THU))
        assertEquals(2, both.done)
        assertTrue(both.items.filter { it.status == PlanStatus.DONE }.all { it.workout.stimulus.hard })
        // a stopped test does not count
        assertEquals(0, view(fixed, 1, listOf(test.copy(completed = false)), day(1, THU)).done)
    }

    @Test
    fun aMissedWorkoutMovesWithinTheWeek() {
        val view = view(fixed, 1, emptyList(), day(1, TUE))
        assertEquals(3, view.left)
        val moved = view.items.first { it.movedFrom == 1 }
        assertEquals(day(1, TUE), moved.day)
        val today = assertIs<PlanToday.TrainingDay>(progress.today(fixed, emptyList(), day(1, TUE)))
        assertEquals(1, today.movedFrom)
        // rowed on Tuesday: done, shown as moved from Monday
        val done = view(fixed, 1, listOf(rowed(moved.workout, day(1, TUE))), day(1, WED)).items.first { it.status == PlanStatus.DONE }
        assertEquals(1, done.movedFrom)
    }

    @Test
    fun whatDoesNotFitIsDroppedLeastImportantFirst() {
        // Saturday: two days left for three workouts
        val view = view(fixed, 1, emptyList(), day(1, SAT))
        assertEquals(2, view.left)
        assertEquals(1, view.dropped)
        val dropped = view.items.single { it.status == PlanStatus.DROPPED }.workout
        assertTrue(view.items.all { it.workout.importance.ordinal <= dropped.importance.ordinal })
        assertEquals(2, view.items.mapNotNull { it.day }.toSet().size)
        // on Sunday only the most important one is left
        val sunday = view(fixed, 1, emptyList(), day(1, SUN))
        assertEquals(Importance.KEY, sunday.items.single { it.status == PlanStatus.OPEN }.workout.importance)
    }

    @Test
    fun aMovedHardWorkoutStaysAwayFromAnotherHardDayIfItCan() {
        val hard = fixed.week(1).workouts.filter { it.stimulus.hard }
        assertEquals(2, hard.size)
        // the first hard one done, on Thursday the second (planned for Thursday) is missed on Friday
        val sessions = listOf(rowed(hard[0], day(1, THU)))
        val open = view(fixed, 1, sessions, day(1, THU) + 1).items.single { it.status == PlanStatus.OPEN && it.workout.stimulus.hard }
        assertTrue(open.day!! - day(1, THU) > 1, "hard on ${open.day!! - MONDAY}")
    }

    @Test
    fun withoutFixedDaysThereIsANextWorkoutAndANumberLeft() {
        val first = assertIs<PlanToday.Flexible>(progress.today(flexible, emptyList(), MONDAY))
        assertEquals(3, first.left)
        assertEquals(flexible.week(1).workouts.first(), first.next)
        val after = listOf(rowed(first.next!!, MONDAY))
        val second = assertIs<PlanToday.Flexible>(progress.today(flexible, after, day(1, TUE)))
        assertEquals(2, second.left)
        assertEquals(1, second.done)
        assertTrue(!second.next!!.stimulus.hard, "an easy one the day after a hard one")
        val all = assertIs<PlanToday.Flexible>(progress.today(flexible, allOf(flexible, 1), day(1, SUN)))
        assertEquals(0, all.left)
        assertEquals("w2-1", all.next!!.key)
    }

    @Test
    fun afterAMissedWeekTheUserIsAsked() {
        val sessions = allOf(fixed, 1)
        val asked = assertIs<PlanToday.WeekMissed>(progress.today(fixed, sessions, day(3, MON)))
        assertEquals(2, asked.week)

        val on = progress.runOn(fixed, day(3, MON))
        assertEquals(3, assertIs<PlanToday.TrainingDay>(progress.today(on, sessions, day(3, MON))).week)

        val back = progress.continueWhereLeft(fixed, sessions, day(3, MON))
        assertEquals(day(3, MON), back.week(2).monday)
        assertEquals(day(4, MON), back.week(3).monday)
        assertEquals(WeekKind.LIGHT, back.week(2).kind)
        assertTrue(back.week(2).load < fixed.week(2).load)
        assertEquals(2, assertIs<PlanToday.TrainingDay>(progress.today(back, sessions, day(3, MON))).week)
        assertEquals(fixed.week(1), back.week(1))
    }

    @Test
    fun twoMissedWeeksResumeAtTheFirst() {
        val sessions = allOf(fixed, 1)
        assertEquals(2, assertIs<PlanToday.WeekMissed>(progress.today(fixed, sessions, day(4, TUE))).week)
        val back = progress.continueWhereLeft(fixed, sessions, day(4, TUE))
        assertEquals(day(4, MON), back.week(2).monday)
    }

    @Test
    fun aRaceKeepsItsDateAfterAMissedWeek() {
        val race = progress.start(raceRequest(day(9, SAT)))
        val back = progress.continueWhereLeft(race, allOf(race, 1), day(3, MON))
        assertEquals(race.plan.weeks.map { it.monday }, back.plan.weeks.map { it.monday })
        assertEquals(WeekKind.LIGHT, back.week(3).kind)
        assertEquals(WeekKind.TAPER, back.plan.weeks.last().kind)
    }

    @Test
    fun aPauseShiftsEverything() {
        val sessions = allOf(fixed, 1) + rowed(fixed.week(2).workouts.first(), day(2, MON))
        val paused = progress.pause(fixed, day(2, TUE))
        assertIs<PlanToday.Paused>(progress.today(paused, sessions, day(4, MON)))
        val back = progress.resume(paused, sessions, day(5, WED))
        assertNull(back.pausedSince)
        assertEquals(listOf(day(2, MON), day(5, MON)), back.week(2).mondays)
        assertEquals(day(6, MON), back.week(3).monday)
        assertEquals(day(11, MON), back.week(8).monday)
        // what was rowed before the pause still counts, the rest of the week is lighter
        val view = view(back, 2, sessions, day(5, WED))
        assertEquals(1, view.done)
        assertEquals(WeekKind.LIGHT, back.week(2).kind)
        assertEquals(fixed.week(2).workouts.first(), back.week(2).workouts.first())
        assertIs<PlanToday.TrainingDay>(progress.today(back, sessions, day(5, THU)))
    }

    @Test
    fun aShortPauseChangesNothingButTheShift() {
        val back = progress.resume(progress.pause(fixed, day(1, TUE)), emptyList(), day(1, THU))
        assertEquals(fixed.plan, back.plan)
        val week = progress.resume(progress.pause(fixed, day(2, MON)), allOf(fixed, 1), day(3, MON))
        assertEquals(day(3, MON), week.week(2).monday)
        assertEquals(WeekKind.BUILD, week.week(2).kind)
    }

    @Test
    fun aPauseAfterAFinishedWeekStartsTheNextOneOnReturn() {
        val paused = progress.pause(fixed, day(1, SUN))
        val back = progress.resume(paused, allOf(fixed, 1), day(4, MON))
        assertEquals(day(1, MON), back.week(1).monday)
        assertEquals(day(4, MON), back.week(2).monday)
    }

    @Test
    fun aPauseInARacePlanDropsWeeksButKeepsTheTaper() {
        val race = progress.start(raceRequest(day(9, SAT)))
        val back = progress.resume(progress.pause(race, day(2, MON)), allOf(race, 1), day(5, MON))
        assertEquals(race.plan.weeks.map { it.monday }, back.plan.weeks.map { it.monday })
        assertEquals(listOf(3, 4), back.plan.weeks.filter { it.skipped }.map { it.number })
        assertEquals(WeekKind.TAPER, back.plan.weeks.last().kind)
        assertEquals(WeekKind.LIGHT, back.week(5).kind)
        assertEquals(back.plan.weeks.filterNot { it.skipped }.sumOf { it.workouts.size }, progress.summary(back, emptyList()).planned)
        assertIs<PlanToday.Flexible>(progress.today(back, allOf(race, 1), day(5, MON)))
    }

    @Test
    fun changingDaysAndDurationKeepsWhatIsDone() {
        val first = fixed.week(1).workouts.first()
        val sessions = listOf(rowed(first, MONDAY))
        val changed = progress.change(fixed, 4, listOf(2, 4, 6, 7), 60, sessions, day(1, TUE))
        assertEquals(1, changed.revision)
        assertEquals(60, changed.plan.request.maxMinutes)
        val week = changed.week(1)
        assertEquals(first, week.workouts.first())
        assertEquals(4, week.workouts.size)
        assertTrue(week.workouts.drop(1).all { it.weekday in listOf(2, 4, 6, 7) && it.key.startsWith("r1-") })
        assertEquals(1, view(changed, 1, sessions, day(1, TUE)).done)
        assertTrue(changed.plan.weeks.drop(1).all { it.workouts.size == 4 })
        assertEquals(changed.plan.weeks.flatMap { it.workouts }.size, changed.plan.weeks.flatMap { it.workouts }.map { it.key }.toSet().size)

        // weeks that are over stay as they were
        val later = progress.change(fixed, 2, emptyList(), 30, sessions, day(3, TUE))
        assertEquals(fixed.plan.weeks.take(2), later.plan.weeks.take(2))
        assertTrue(later.plan.weeks.drop(3).all { it.workouts.size == 2 })
    }

    @Test
    fun aFinishedPlanHasASummary() {
        val sessions = (1..8).flatMap { allOf(fixed, it) }.drop(2)
        val done = assertIs<PlanToday.Completed>(progress.today(progress.runOn(fixed, day(9, MON)), sessions, day(9, MON), ftpNowW = 209))
        val summary = done.summary
        assertEquals(22, summary.done)
        assertEquals(24, summary.planned)
        assertEquals(22 * 2400, summary.totalSec)
        assertEquals(200, summary.ftpStartW)
        assertEquals(209, summary.ftpEndW)
        assertNotNull(summary.strongestWeek)
        assertEquals(8, summary.load.size)
        assertEquals(MONDAY, summary.firstDay)
        assertEquals(day(8, SUN), summary.lastDay)
        // also as soon as the last workout is rowed
        assertIs<PlanToday.Completed>(progress.today(fixed, sessions, day(8, SAT)))
    }

    @Test
    fun raceDayAndAfter() {
        val race = progress.start(raceRequest(day(4, SAT)))
        assertIs<PlanToday.RaceDay>(progress.today(race, emptyList(), day(4, SAT)))
        assertIs<PlanToday.Completed>(progress.today(race, emptyList(), day(4, SUN)))
    }

    @Test
    fun aRunningPlanKeepsItsWorkoutsWhenTheLibraryGrows() {
        val bigger = PlanProgress(EXTENDED_CATALOG)
        val sessions = allOf(fixed, 1)
        assertEquals(3, bigger.weekView(fixed, fixed.week(1), sessions, day(1, SUN)).done)
        assertEquals(fixed.plan, bigger.resume(bigger.pause(fixed, day(2, MON)), sessions, day(2, TUE)).plan)
    }
}
