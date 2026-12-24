package nl.ergobuddy.core.plan

import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Races 2, 4, 9, 12 and 30 weeks ahead, on different weekdays: days ahead to distance in metres. */
internal val RACES = listOf(12L to 500, 26L to 2000, 61L to 5000, 84L to 2000, 205L to 6000)

internal fun planDaySets(perWeek: Int): List<List<Int>> = listOf(
    emptyList(),
    (1..perWeek).toList(), // all in a row: the worst case
    (8 - perWeek..7).toList(),
    listOf(1, 3, 5, 7, 2, 4).take(perWeek).sorted(), // spread
    listOf(7, 1, 2, 4, 6, 3).take(perWeek).sorted(), // Sunday and Monday together
)

/** Every combination of answers the wizard can give (over 5000). */
internal fun planRequests(): Sequence<PlanRequest> = sequence {
    for (goal in PlanGoal.entries) for (perWeek in PlanRequest.PER_WEEK) for (max in PlanRequest.MAX_MINUTES) {
        for (level in Level.entries) for (days in planDaySets(perWeek)) {
            if (goal != PlanGoal.RACE) {
                for (weeks in PlanRequest.LENGTHS) yield(request(goal, weeks, perWeek, max, level, days))
            } else {
                for ((ahead, distance) in RACES) {
                    yield(raceRequest(MONDAY + ahead, distance, perWeek, max, level, days))
                }
            }
        }
    }
}

/** The rules every plan must keep. */
internal fun checkPlan(plan: TrainingPlan, byId: Map<String, PlanWorkout>) {
    val r = plan.request
    val race = r.race
    val why = "$r"
    assertEquals((1..plan.weeks.size).toList(), plan.weeks.map { it.number }, why)
    if (race == null) assertEquals(r.weeks, plan.weeks.size, why) else assertEquals(mondayOf(race.epochDay), plan.weeks.last().monday, why)
    assertEquals(plan.weeks.indices.map { MONDAY + 7 * it }, plan.weeks.map { it.monday }, why)
    assertEquals(plan.weeks.flatMap { it.workouts }.size, plan.weeks.flatMap { it.workouts }.map { it.key }.toSet().size, why)

    var lastBuild: Int? = null
    var sinceEasy = 0
    for (week in plan.weeks) {
        val where = "$why week ${week.number}"
        val workouts = week.workouts.map { byId[it.workoutId] ?: error("unknown id ${it.workoutId}: $where") }
        workouts.forEach {
            assertTrue(it.fits(r.maxMinutes), "too long ${it.id}: $where")
            if (it.timeTrial) {
                assertTrue(r.goal == PlanGoal.FASTER_2K && week.number == plan.weeks.size && it.trialDistanceM == 2000, "time trial: $where")
            }
            if (r.goal == PlanGoal.WEIGHT_HEALTH) {
                assertTrue(!it.hiit && it.stimulus != Stimulus.INTERVAL && it.stimulus != Stimulus.SPRINT, "heavy ${it.id}: $where")
                assertTrue(!it.stimulus.hard || it.intensity <= PlanRules.GENTLE_INTENSITY, "not gentle ${it.id}: $where")
            }
        }

        val hard = week.workouts.filter { it.stimulus.hard }
        assertEquals(hard.size, hard.map { it.workoutId }.toSet().size, "a hard workout twice: $where")
        week.workouts.groupBy { it.workoutId }.forEach { (id, same) -> assertTrue(same.size <= 2, "${same.size} times $id: $where") }
        workouts.forEach { assertTrue(r.level >= it.minLevel, "${it.id} needs more experience: $where") }
        if (r.level == Level.HARDLY && week.number <= 8) {
            workouts.filter { it.stimulus == Stimulus.THRESHOLD && !it.timeTrial }.forEach {
                assertTrue(it.intensity <= 0.901, "threshold for a beginner ${it.id}: $where")
            }
        }
        assertTrue(hard.size <= if (r.perWeek == 2) 1 else 2, "${hard.size} hard: $where")
        if (r.level == Level.HARDLY && week.number <= 2) {
            workouts.filter { it.stimulus.hard && !it.timeTrial }.forEach {
                assertTrue(it.intensity <= PlanRules.GENTLE_INTENSITY && it.workSec <= 16 * 60, "too hard to begin with ${it.id}: $where")
            }
        }

        // the number of workouts: as asked, fewer only where the race leaves no days
        val raceMonday = race?.let { mondayOf(it.epochDay) }
        if (raceMonday == null || week.monday < raceMonday) {
            assertEquals(r.perWeek, week.workouts.size, where)
        } else {
            val daysBefore = (1..7).count { week.monday + it - 1 < race.epochDay && (r.fixedDays.isEmpty() || it in r.fixedDays) }
            assertTrue(week.workouts.size <= minOf(r.perWeek, daysBefore), where)
        }

        if (r.fixedDays.isEmpty()) {
            assertTrue(week.workouts.all { it.weekday == null }, where)
        } else {
            val days = week.workouts.map { it.weekday!! }
            assertEquals(days.size, days.toSet().size, "two on a day: $where")
            assertTrue(days.all { it in r.fixedDays }, where)
        }
        if (race != null) {
            week.workouts.filter { it.stimulus.hard && it.weekday != null }.forEach {
                assertTrue(race.epochDay - (week.monday + it.weekday!! - 1) >= PlanRules.NO_HARD_DAYS_BEFORE_RACE, where)
            }
        }

        when (week.kind) {
            WeekKind.BUILD -> {
                lastBuild?.let {
                    val max = maxOf((it * 1.15).toInt(), it + PlanRules.MIN_ALLOWED_STEP)
                    assertTrue(week.load <= max, "${week.load} after $it: $where")
                }
                lastBuild = week.load
                sinceEasy++
                assertTrue(sinceEasy <= PlanRules.LIGHT_EVERY - 1 || race != null && sinceEasy <= PlanRules.LIGHT_EVERY, where)
            }
            WeekKind.LIGHT, WeekKind.TAPER -> {
                val max = if (week.kind == WeekKind.LIGHT) PlanRules.LIGHT_MAX else PlanRules.TAPER_MAX
                // with very few workouts the closing time trial alone can weigh more than a light week; then it is at least not a heavy week
                val bound = if (workouts.any { it.timeTrial }) 1.0 else max
                lastBuild?.let { assertTrue(week.load <= it * bound, "${week.load} after $it: $where") }
                assertTrue(hard.size <= 1, where)
                sinceEasy = 0
            }
        }
    }

    if (race == null) {
        plan.weeks.forEach { assertEquals(it.number % 4 == 0, it.kind == WeekKind.LIGHT, "$why week ${it.number}") }
    } else {
        assertEquals(WeekKind.TAPER, plan.weeks.last().kind, why)
    }

    // no two hard days in a row, also from Sunday to Monday
    val hardDates = plan.weeks.flatMap { w -> w.workouts.filter { it.stimulus.hard && it.weekday != null }.map { w.monday + it.weekday!! - 1 } }
    hardDates.sorted().zipWithNext().forEach { (a, b) -> assertTrue(b - a > 1, "hard days in a row: $why") }
}
