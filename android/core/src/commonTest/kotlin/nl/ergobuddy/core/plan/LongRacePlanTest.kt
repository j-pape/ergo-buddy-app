package nl.ergobuddy.core.plan

import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A race of 100 km, twenty weeks ahead: strength on Wednesday, easy on Saturday, long on Sunday. */
class LongRacePlanTest {
    private val start = 20_815L
    private val raceDay = start + 19 * 7 + 2
    private val generator = PlanGenerator(PlanCatalog.forFtp(200))
    private fun request(race: Long = raceDay, days: List<Int> = listOf(3, 6, 7), longDay: Int = 7, longMinutes: Int = 60) = PlanRequest(
        PlanGoal.RACE, null, days.size, 60, Level.ONCE_OR_TWICE, start, days, Race(race, 100_000, Turns()), longDay, longMinutes,
    )

    private val plan = generator.generate(request())

    private fun isSpell(w: PlannedWorkout) = w.workoutId.startsWith("lang-blok-")
    private fun PlanWeek.spell() = workouts.firstOrNull(::isSpell)?.workoutId?.substringAfterLast('-')?.toInt()
    private fun minutes(w: PlannedWorkout) = WorkoutLibrary.byId(w.workoutId)!!.totalDurationSec / 60
    private fun PlanWeek.easy() = workouts.filter { !it.stimulus.hard && !isSpell(it) }
    private fun day(week: PlanWeek, w: PlannedWorkout) = week.monday + w.weekday!! - 1

    @Test
    fun theLongDayBuildsUpToTwoHoursWithLighterWeeks() {
        assertEquals(20, plan.weeks.size)
        val expected = listOf(25, 25, 30, 20, 35, 40, 45, 30, 50, 55, 60, 40, 60, 60, 60, 40, 60, 45, null, null)
        assertEquals(expected, plan.weeks.map { it.spell() })
        for (week in plan.weeks.take(18)) assertEquals(listOf(7, 7), week.workouts.filter(::isSpell).map { it.weekday })
        assertEquals(listOf(4, 8, 12, 16), plan.weeks.filter { it.kind == WeekKind.LIGHT }.map { it.number })
        // the first session is on the first Wednesday
        assertEquals(start + 2, plan.weeks.first().let { day(it, it.workouts.first()) })
    }

    @Test
    fun theLastWeekAndAHalfLeaveHimFresh() {
        // the week before the race week: an easy Wednesday, nothing on Saturday, one short easy session on Sunday
        val week = plan.weeks[18]
        assertEquals(listOf(3, 7), week.workouts.map { it.weekday })
        assertTrue(week.workouts.none { it.stimulus.hard || isSpell(it) })
        assertTrue(minutes(week.workouts.last()) in 25..30)
        assertTrue(plan.weeks[19].workouts.isEmpty())
    }

    @Test
    fun oneHeavySessionAWeekOnWednesdayStepsUp() {
        val heavy = plan.weeks.map { week -> week.workouts.filter { it.stimulus.hard } }
        assertTrue(heavy.all { it.size <= 1 && it.all { w -> w.weekday == 3 } })
        assertEquals(
            listOf("4x4", "4x4", "4x4", "4x4", "5x5", "5x5", "5x5", "4x4", "4x8", "4x8", "4x8", "5x5", "3x12", "3x12", "3x12", "4x8", "3x12", "4x4", null, null),
            heavy.map { it.singleOrNull()?.workoutId?.removePrefix("kracht-") },
        )
    }

    @Test
    fun theSaturdayBeforeTheLongDayIsShortestInTheLightWeeksAndFullInWeeks13And15() {
        for (week in plan.weeks.take(18)) {
            val saturday = week.easy().single { it.weekday == 6 }
            val range = when {
                week.number == 13 || week.number == 15 -> 55..60
                week.kind == WeekKind.LIGHT -> 25..30
                week.kind == WeekKind.TAPER -> 30..45
                else -> 40..45
            }
            assertTrue(minutes(saturday) in range, "week ${week.number}: ${minutes(saturday)}")
        }
    }

    @Test
    fun withoutAnEasyDayNextToTheLongDayOneMovesThereInTheTiredWeeks() {
        val saturday = generator.generate(request(days = listOf(1, 3, 6), longDay = 6))
        assertEquals(listOf(13, 15), saturday.weeks.filter { w -> w.easy().any { it.weekday == 7 } }.map { it.number })
        assertTrue(saturday.weeks[0].easy().single().let { it.weekday == 1 && minutes(it) in 45..60 })
        val sunday = generator.generate(request(days = listOf(2, 4, 7), longDay = 7))
        assertEquals(listOf(13, 15), sunday.weeks.filter { w -> w.easy().any { it.weekday == 6 } }.map { it.number })
    }

    @Test
    fun theRulesHoldForEveryChoiceOfDaysAndARaceOnAnyWeekday() {
        val choices = listOf(listOf(3, 6, 7) to 7, listOf(1, 3, 6) to 6, listOf(1, 4, 7) to 7, listOf(2, 5, 6) to 6, listOf(1, 3, 5) to 3,
            listOf(2, 7) to 7, listOf(1, 2, 4, 6) to 6, listOf(1, 3, 4, 5, 7) to 1)
        for ((days, longDay) in choices) for (weekday in 0..6) {
            val race = start + 19 * 7 + weekday
            val p = generator.generate(request(race, days, longDay))
            val name = "days $days long $longDay race ${weekday + 1}"
            val sessions = p.weeks.flatMap { week -> week.workouts.map { race - day(week, it) to it } }
            assertTrue(sessions.all { it.first > 2 }, "$name: nothing in the last two days")
            assertTrue(sessions.filter { it.first <= 4 }.let { it.size <= 1 && it.all { s -> !s.second.stimulus.hard && minutes(s.second) <= 30 } }, "$name: ${sessions.filter { it.first <= 4 }}")
            assertTrue(sessions.none { it.second.stimulus.hard && it.first <= 10 }, "$name: no heavy work in the last ten days")
            val longs = sessions.filter { isSpell(it.second) }
            val last = longs.minByOrNull { it.first }!!
            assertTrue(minutes(last.second) <= if (last.first > 7) 48 else 33, "$name: last long day $last")
            assertTrue(longs.all { it.first > 4 }, name)
            for (week in p.weeks) for (w in week.workouts.filter { it.stimulus.hard }) {
                assertTrue(minOf((w.weekday!! - longDay + 7) % 7, (longDay - w.weekday!! + 7) % 7) > 1, "$name: heavy next to the long day")
            }
            assertTrue(p.weeks.count { it.spell() == 60 } >= 4, name)
        }
    }

    @Test
    fun aShorterLongDayCanBeChosen() {
        assertEquals(45, generator.generate(request(longMinutes = 45)).weeks.mapNotNull { it.spell() }.max())
    }

    @Test
    fun aShorterPlanKeepsTheSteps() {
        val short = generator.generate(request(race = start + 11 * 7 + 2))
        assertEquals(listOf(25, 25, 30, 20, 35, 40, 45, 30, 50, 35, null, null), short.weeks.map { it.spell() })
        assertEquals(LongRaceReadiness.GOOD, LongRaceReadiness.of(20, Level.ONCE_OR_TWICE))
        assertEquals(LongRaceReadiness.SHORTENED, LongRaceReadiness.of(12, Level.ONCE_OR_TWICE))
        assertEquals(LongRaceReadiness.TOO_SHORT, LongRaceReadiness.of(11, Level.THREE_OR_MORE))
        assertEquals(LongRaceReadiness.TOO_SHORT_FOR_A_BEGINNER, LongRaceReadiness.of(20, Level.HARDLY))
    }

    @Test
    fun theLongSpellsCountRowingMinutesAndStandHalfwayFromFortyOn() {
        for (min in WorkoutLibrary.longSpellMinutes) {
            val t = WorkoutLibrary.byId(WorkoutLibrary.longSpellId(min))!!
            assertEquals(min * 60, t.blocks.filter { it.kind != BlockKind.REST }.sumOf { it.durationSec })
            assertEquals(if (min < 40) 0 else 1, t.blocks.count { it.kind == BlockKind.REST })
        }
    }

    @Test
    fun otherPlansDoNotGetTheseWorkoutsAndALongDayMustBeATrainingDay() {
        assertTrue(PlanCatalog.standard.none { it.id.startsWith("lang-blok-") || it.id.startsWith("kracht-") })
        assertFailsWith<IllegalArgumentException> { request(days = listOf(1, 3, 5), longDay = 7) }
    }

    @Test
    fun theRacePaceDropsWithTheDistance() {
        assertEquals(0.95..1.05, PlanRules.racePace(5000))
        assertEquals(0.88..0.98, PlanRules.racePace(10_000))
        assertEquals(0.80..0.90, PlanRules.racePace(21_097))
        assertEquals(0.70..0.80, PlanRules.racePace(42_195))
        assertEquals(0.60..0.70, PlanRules.racePace(100_000))
        assertEquals(0.55..0.65, PlanRules.raceEffort(Race(raceDay, 100_000, Turns())))
        assertEquals(0.60..0.70, PlanRules.raceEffort(Race(raceDay, 100_000)))
    }
}
