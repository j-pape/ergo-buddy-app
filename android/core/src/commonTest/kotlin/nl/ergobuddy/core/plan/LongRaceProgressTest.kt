package nl.ergobuddy.core.plan

import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Two blocks on one day, lightening, moving the race and the swap schedule. */
class LongRaceProgressTest {
    private val start = 20_815L // Monday 28 December 2026
    private val raceDay = start + 19 * 7 + 2
    private val progress = PlanProgress(PlanCatalog.forFtp(200))
    private val request = PlanRequest(
        PlanGoal.RACE, null, 3, 60, Level.ONCE_OR_TWICE, start, listOf(3, 6, 7), Race(raceDay, 100_000, Turns()), longDay = 7,
    )
    private val plan = progress.start(request, ftpW = 200)
    private val sunday = start + 6
    private fun rowed(id: String, day: Long) = CompletedSession(id, day, 1500)
    private val block = "lang-blok-25"

    private fun week(sessions: List<CompletedSession>, today: Long) = progress.weekView(plan, plan.plan.weeks[0], sessions, today)
    private fun WeekView.spells() = items.filter { it.workout.workoutId == block }

    @Test
    fun theSecondBlockFollowsOnTheSameDayAndEachCountsOnItsOwn() {
        val before = progress.today(plan, emptyList(), sunday) as PlanToday.TrainingDay
        assertEquals(1 to 2, before.block to before.blocks)
        val after = progress.today(plan, listOf(rowed(block, sunday)), sunday) as PlanToday.TrainingDay
        assertEquals(2 to 2, after.block to after.blocks)
        assertEquals(block, after.workout.workoutId)
        val view = week(listOf(rowed(block, sunday)), sunday)
        assertEquals(listOf(PlanStatus.DONE, PlanStatus.OPEN), view.spells().map { it.status })
        assertEquals(listOf(sunday, sunday), view.spells().map { it.day })
    }

    @Test
    fun bothBlocksMoveTogetherAndOneRowedStaysOne() {
        // the week of 28 December: Sunday is gone, so in the next week nothing of it is left to move to
        val missed = week(emptyList(), sunday)
        assertEquals(listOf(sunday, sunday), missed.spells().map { it.day })
        // the long day done in halves: the other one is dropped once the week is over, never counted
        val half = week(listOf(rowed(block, sunday)), sunday + 1)
        assertEquals(1, half.spells().count { it.status == PlanStatus.DONE })
        assertTrue(half.spells().none { it.status == PlanStatus.OPEN })
    }

    @Test
    fun aLongDayOnAWednesdayMovesAsAPairAndHeavyWorkStaysAwayFromIt() {
        val midweek = progress.start(request.copy(fixedDays = listOf(1, 3, 6), longDay = 3), ftpW = 200)
        val view = progress.weekView(midweek, midweek.plan.weeks[0], emptyList(), start + 3)
        val spells = view.items.filter { it.workout.workoutId.startsWith("lang-blok-") }
        assertEquals(1, spells.map { it.day }.distinct().size)
        val long = spells.first().day!!
        for (item in view.items.filter { it.workout.stimulus.hard && it.status == PlanStatus.OPEN }) {
            assertTrue(kotlin.math.abs(item.day!! - long) > 1, "heavy next to the long day")
        }
    }

    @Test
    fun aMovedWorkoutStandsOnItsNewDayInTheWeek() {
        // Thursday of the second week: Wednesday's strength has moved on
        val today = start + 10
        val view = progress.weekView(plan, plan.plan.weeks[1], emptyList(), today)
        val dayOf = view.items.map { it.day ?: (view.week.monday + it.workout.weekday!! - 1) }
        assertEquals(dayOf.sorted(), dayOf)
        assertTrue(view.items.any { it.movedFrom != null }, "nothing moved")
        // the two blocks stay together and in order
        assertEquals(view.week.workouts.filter { it.workoutId.startsWith("lang-blok-") }.map { it.key }, view.items.map { it.workout.key }.filter { key -> view.week.workouts.any { it.key == key && it.workoutId.startsWith("lang-blok-") } })
        val next = progress.today(plan.copy(missedAnsweredThrough = start), emptyList(), start + 7 + 1) as PlanToday.RestDay
        assertEquals(view.week.monday + 2, next.next!!.day)
    }

    @Test
    fun aLighterWeekHasShorterBlocks() {
        val paused = progress.pause(plan, start + 1)
        val resumed = progress.resume(paused, emptyList(), start + 9 * 7)
        val lighter = resumed.plan.weeks.first { !it.skipped && it.sunday >= start + 9 * 7 }
        val minutes = lighter.workouts.mapNotNull { WorkoutLibrary.longSpellMinutesOf(it.workoutId) }
        assertEquals(2, minutes.size)
        assertTrue(minutes.all { it < 55 }, "$minutes")
    }

    @Test
    fun theRaceCanMoveToTheReserveDateAndWhatPassedStays() {
        val today = raceDay - 2
        val moved = progress.moveRace(plan, raceDay + 14, emptyList(), today)
        assertEquals(raceDay + 14, moved.plan.request.race!!.epochDay)
        assertEquals(22, moved.plan.weeks.size)
        assertEquals(plan.plan.weeks.filter { it.sunday < today }, moved.plan.weeks.filter { it.sunday < today })
        assertEquals(moved.plan.weeks.flatMap { it.workouts }.size, moved.plan.weeks.flatMap { it.workouts }.map { it.key }.distinct().size)
    }

    @Test
    fun theSwapScheduleAndTheEffortOfRaceDay() {
        val turns = RaceDaySchedule.turns(request.race!!, 6 * 60)
        assertEquals(RaceTurn(360, 420, true), turns[0])
        assertEquals(RaceTurn(420, 480, false), turns[1])
        assertEquals(15, turns.size)
        assertEquals(110..130, RaceDaySchedule.watts(request.race!!, 200))
    }
}
