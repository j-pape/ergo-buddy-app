package nl.ergobuddy.core.plan.schedule

import java.io.File
import nl.ergobuddy.core.plan.CompletedSession
import nl.ergobuddy.core.plan.Importance
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanStatus
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.Stimulus
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.profile.daysFromCivil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** An uploaded schedule becomes a plan that runs like any other: anchoring, own workouts, today, moving, pausing, rest weeks, the FTP test. */
class UploadedScheduleTest {
    private val contracts: File = listOf("../../contracts", "/contracts").map { File(it) }.firstOrNull { File(it, "schedule-limits.json").exists() } ?: error("contracts not found")

    private fun document(name: String): ScheduleDocument =
        (ScheduleReader.read(File(contracts, "schedule-examples/$name").readText()) as ScheduleResult.Readable).document

    private fun day(y: Int, m: Int, d: Int) = daysFromCivil(y, m, d)

    private fun start(name: String, startDay: Long): UploadedStart.Started =
        UploadedSchedule.start(document(name), startDay, "0123456789abcdef", ftpW = 200) as UploadedStart.Started

    private val progress = PlanProgress()

    // ---- anchoring

    @Test
    fun withoutARaceTheFirstWeekIsTheWeekOfTheStartDay() {
        val started = start("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        val plan = started.plan.plan
        assertEquals(6, plan.weeks.size)
        assertEquals(List(6) { day(2027, 1, 4) + 7L * it }, plan.weeks.map { it.monday })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), plan.weeks.map { it.number })
        assertEquals(0, started.droppedWeeks)
        assertTrue(plan.request.uploaded)
        assertEquals(listOf(2, 4, 6), plan.request.fixedDays)
        // a week of rest is a light week without trainings; the week before the end is easy
        assertEquals(WeekKind.LIGHT, plan.weeks[3].kind)
        assertEquals(emptyList<Any>(), plan.weeks[3].workouts)
        assertEquals(WeekKind.TAPER, plan.weeks[5].kind)
        assertEquals(listOf("u1-0", "u1-1", "u1-2"), plan.weeks[0].workouts.map { it.key })
        assertEquals(listOf("duur-45", "drempel-2x8", "lange-duur-60"), plan.weeks[0].workouts.map { it.workoutId })
    }

    @Test
    fun aStartInTheMiddleOfAWeekLeavesOutTheDaysBeforeIt() {
        // Wednesday 6 January: the Tuesday of week 1 is over, Thursday and Saturday are left
        val plan = start("valid/fixed-days-with-rest-week.json", day(2027, 1, 6)).plan.plan
        assertEquals(listOf("drempel-2x8", "lange-duur-60"), plan.weeks[0].workouts.map { it.workoutId })
        assertEquals(day(2027, 1, 4), plan.weeks[0].monday)
        assertEquals(3, plan.weeks[1].workouts.size)
    }

    @Test
    fun withARaceTheScheduleCountsBackFromTheRaceWeek() {
        // 6 weeks, the race on Saturday 13 March: the weeks begin on 1 February
        val early = start("valid/race-anchored.json", day(2027, 1, 20))
        assertEquals(List(6) { day(2027, 2, 1) + 7L * it }, early.plan.plan.weeks.map { it.monday }, "starting before the first week: it begins on its own first Monday")
        assertEquals(0, early.droppedWeeks)
        assertEquals(day(2027, 2, 1), early.plan.plan.request.startEpochDay)
        assertEquals(day(2027, 3, 13), early.plan.plan.request.race!!.epochDay)
    }

    @Test
    fun whoStartsLaterLosesTheFirstWeeks() {
        val late = start("valid/race-anchored.json", day(2027, 2, 16))
        // weeks of 1 and 8 February are over: four are left, numbered again from 1, the last one is the race week
        assertEquals(2, late.droppedWeeks)
        assertEquals(listOf(day(2027, 2, 15), day(2027, 2, 22), day(2027, 3, 1), day(2027, 3, 8)), late.plan.plan.weeks.map { it.monday })
        assertEquals(listOf(1, 2, 3, 4), late.plan.plan.weeks.map { it.number })
        assertEquals(4, late.plan.plan.request.weeks)
        // the week of the race itself: its Monday holds the race
        assertTrue(late.plan.plan.weeks.last().let { day(2027, 3, 13) in it.monday..it.sunday })
        // the key stays that of the document, so a training keeps its identity whatever was dropped
        assertEquals("u3-0", late.plan.plan.weeks[0].workouts.first().key)
        // starting in the race week leaves that week only
        val last = start("valid/race-anchored.json", day(2027, 3, 10))
        assertEquals(5, last.droppedWeeks)
        assertEquals(1, last.plan.plan.weeks.size)
    }

    @Test
    fun aRaceThatIsOverCannotBeStarted() {
        val doc = document("valid/race-anchored.json")
        assertEquals(UploadedStart.RacePassed, UploadedSchedule.start(doc, day(2027, 3, 13), "k", 200))
        assertEquals(UploadedStart.RacePassed, UploadedSchedule.start(doc, day(2027, 4, 1), "k", 200))
    }

    @Test
    fun aScheduleWithoutAnyDayKeepsItsTrainingsFlexible() {
        val plan = start("valid/library-flexible-4-weeks.json", day(2027, 1, 4)).plan.plan
        assertEquals(emptyList<Int>(), plan.request.fixedDays)
        assertTrue(plan.weeks.all { w -> w.workouts.all { it.weekday == null } })
        assertEquals(3, plan.request.perWeek)
    }

    // ---- own workouts and the figures of a training

    @Test
    fun ownWorkoutsComeWithTheirDocumentsAndFiguresOfTheirOwn() {
        val started = start("valid/own-workouts-and-notes.json", day(2027, 1, 4))
        assertEquals(setOf("s:01234567:drempel-s1", "s:01234567:techniek-s2"), started.ownWorkouts.keys)
        val first = started.plan.plan.weeks[0].workouts
        assertEquals("s:01234567:techniek-s2", first[0].workoutId)
        assertEquals("s:01234567:drempel-s1", first[1].workoutId)
        assertEquals(UploadedSchedule.parseOwnWorkoutId(first[1].workoutId), "01234567" to "drempel-s1")
        assertEquals(null, UploadedSchedule.parseOwnWorkoutId("duur-45"))
        // 3 x 8 minutes at 92 to 100 percent is hard work, written as "key" in the file; the technique workout is easy and the planner decides
        assertEquals(Stimulus.THRESHOLD, first[1].stimulus)
        assertEquals(Importance.KEY, first[1].importance)
        assertEquals(Stimulus.ENDURANCE, first[0].stimulus)
        assertEquals(Importance.NORMAL, first[0].importance)
        assertTrue(first[1].load > first[0].load)
        // a library training gets the figures of the planner
        assertEquals(Stimulus.ENDURANCE, first[2].stimulus)
    }

    // ---- running it

    private fun plan(name: String, startDay: Long): RunningPlan = start(name, startDay).plan

    @Test
    fun todayIsTheTrainingOfTheDay() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        val today = progress.today(running, emptyList(), day(2027, 1, 5)) // Tuesday
        val training = assertInstanceOf(PlanToday.TrainingDay::class.java, today)
        assertEquals("duur-45", training.workout.workoutId)
        assertEquals(1, training.week)
        // Wednesday: the Tuesday training that was not rowed has moved to today; once rowed, the day is free
        assertEquals("duur-45", assertInstanceOf(PlanToday.TrainingDay::class.java, progress.today(running, emptyList(), day(2027, 1, 6))).workout.workoutId)
        val rowed = listOf(CompletedSession("duur-45", day(2027, 1, 5), 2700))
        assertInstanceOf(PlanToday.RestDay::class.java, progress.today(running, rowed, day(2027, 1, 6)))
    }

    @Test
    fun aMissedTrainingMovesToAFreeDayAndWhatIsRowedCounts() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        // the Tuesday training was missed: on Wednesday it is open again, from Tuesday
        val view = progress.weekView(running, running.plan.weeks[0], emptyList(), day(2027, 1, 6))
        val moved = view.items.first { it.workout.workoutId == "duur-45" }
        assertEquals(PlanStatus.OPEN, moved.status)
        assertEquals(2, moved.movedFrom)
        assertEquals(day(2027, 1, 6), moved.day)
        // rowing it counts for the training
        val sessions = listOf(CompletedSession("duur-45", day(2027, 1, 6), 2700))
        val after = progress.weekView(running, running.plan.weeks[0], sessions, day(2027, 1, 6))
        assertEquals(PlanStatus.DONE, after.items.first { it.workout.workoutId == "duur-45" }.status)
    }

    @Test
    fun anOwnWorkoutOfTheScheduleCountsWhenItIsRowed() {
        val running = plan("valid/own-workouts-and-notes.json", day(2027, 1, 4))
        val id = running.plan.weeks[0].workouts[1].workoutId
        val view = progress.weekView(running, running.plan.weeks[0], listOf(CompletedSession(id, day(2027, 1, 7), 2700)), day(2027, 1, 7))
        assertEquals(PlanStatus.DONE, view.items.first { it.workout.workoutId == id }.status)
    }

    @Test
    fun aRestWeekIsNotAMissedWeekButAMissedWeekStillIs() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        val rowedWeek3 = listOf(CompletedSession("duurinterval-4x5", day(2027, 1, 19), 1800))
        // in the rest week (week 4) and in week 5 nobody asks "continue where you were": the week of rest was meant
        assertTrue(progress.today(running, rowedWeek3, day(2027, 1, 27)) !is PlanToday.WeekMissed, "rest week")
        assertTrue(progress.today(running, rowedWeek3, day(2027, 2, 2)) !is PlanToday.WeekMissed, "the week after the rest")
        // nothing rowed at all for weeks that had trainings is asked about
        assertInstanceOf(PlanToday.WeekMissed::class.java, progress.today(running, emptyList(), day(2027, 1, 20)))
    }

    @Test
    fun anFtpTestCountsForOneHardTrainingOfTheWeek() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        val hard = running.plan.weeks[0].workouts.first { it.stimulus.hard }
        val view = progress.weekView(running, running.plan.weeks[0], listOf(CompletedSession("ftp-test-20", day(2027, 1, 7), 2700)), day(2027, 1, 7))
        assertEquals(PlanStatus.DONE, view.items.first { it.workout.key == hard.key }.status)
    }

    @Test
    fun pausingAndResumingShiftsTheWeeksAndKeepsTheTrainingsAsTheyWere() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        val paused = progress.pause(running, day(2027, 1, 12))
        assertEquals(day(2027, 1, 12), paused.pausedSince)
        assertInstanceOf(PlanToday.Paused::class.java, progress.today(paused, emptyList(), day(2027, 1, 14)))
        // back after three weeks: later than a week, where a generated plan would be made lighter; an uploaded one stays as it was
        val resumed = progress.resume(paused, emptyList(), day(2027, 2, 2))
        assertEquals(null, resumed.pausedSince)
        assertEquals(running.plan.weeks.flatMap { w -> w.workouts.map { it.workoutId } }, resumed.plan.weeks.flatMap { w -> w.workouts.map { it.workoutId } })
        assertEquals(running.plan.weeks[1].monday + 21, resumed.plan.weeks[1].monday)
        assertNotNull(resumed.plan.weeks.firstOrNull { it.monday >= day(2027, 2, 1) })
    }

    @Test
    fun anUploadedScheduleIsNeverPlannedAgain() {
        val running = plan("valid/fixed-days-with-rest-week.json", day(2027, 1, 4))
        assertThrows(IllegalArgumentException::class.java) { progress.change(running, 3, listOf(1, 3, 5), 60, emptyList(), day(2027, 1, 5)) }
        val raced = plan("valid/race-anchored.json", day(2027, 2, 1))
        assertThrows(IllegalArgumentException::class.java) { progress.moveRace(raced, day(2027, 3, 20), emptyList(), day(2027, 2, 2)) }
    }

    @Test
    fun theRaceWeekEndsOnTheRaceDay() {
        val running = plan("valid/race-anchored.json", day(2027, 2, 1))
        assertInstanceOf(PlanToday.RaceDay::class.java, progress.today(running, emptyList(), day(2027, 3, 13)))
        assertInstanceOf(PlanToday.Completed::class.java, progress.today(running, emptyList(), day(2027, 3, 14)))
    }
}
