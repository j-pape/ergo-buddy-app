package nl.ergobuddy.core.plan

import nl.ergobuddy.core.profile.daysFromCivil

/** Monday 4 January 2027. */
val MONDAY = daysFromCivil(2027, 1, 4)

fun request(
    goal: PlanGoal = PlanGoal.FASTER_2K,
    weeks: Int = 8,
    perWeek: Int = 3,
    maxMinutes: Int = 45,
    level: Level = Level.ONCE_OR_TWICE,
    days: List<Int> = emptyList(),
    start: Long = MONDAY,
) = PlanRequest(goal, weeks, perWeek, maxMinutes, level, start, days)

fun raceRequest(
    raceDay: Long, distanceM: Int = 2000, perWeek: Int = 3, maxMinutes: Int = 45, level: Level = Level.ONCE_OR_TWICE,
    days: List<Int> = emptyList(), start: Long = MONDAY,
) = PlanRequest(PlanGoal.RACE, null, perWeek, maxMinutes, level, start, days, Race(raceDay, distanceM))

/**
 * A library of the size that is planned (about 54 workouts), described by properties only: every kind of stimulus at many durations,
 * HIIT, distances and time trials.
 */
val EXTENDED_CATALOG: List<PlanWorkout> = PlanCatalog.standard + buildList {
    fun add(
        id: String, stimulus: Stimulus, difficulty: Int, minutes: Int, load: Int, intensity: Double,
        hiit: Boolean = false, distance: Boolean = false, timeTrial: Boolean = false, trialDistanceM: Int? = null,
    ) = add(PlanWorkout(id, stimulus, difficulty, minutes * 60, load, intensity, hiit, distance, timeTrial, minutes * 30, trialDistanceM))
    for ((n, minutes) in listOf(25, 40, 55, 70, 75, 90).withIndex()) {
        add("x-endurance-$minutes", Stimulus.ENDURANCE, minOf(3, 1 + n / 2), minutes, minutes * 2 / 3, 0.66)
        add("x-threshold-$minutes", Stimulus.THRESHOLD, minOf(3, 1 + n / 2), minutes, minutes, 0.95)
    }
    for (minutes in listOf(28, 30, 40, 50, 62, 74)) {
        add("x-interval-$minutes", Stimulus.INTERVAL, 2, minutes, minutes, 1.08)
        add("x-hiit-$minutes", Stimulus.INTERVAL, if (minutes < 45) 2 else 3, minutes, minutes + 2, 1.2, hiit = true)
        add("x-distance-$minutes", Stimulus.INTERVAL, 2, minutes, minutes, 1.02, distance = true)
        add("x-long-distance-$minutes", Stimulus.THRESHOLD, 2, minutes, minutes - 3, 0.92, distance = true)
    }
    add("x-gentle-30", Stimulus.THRESHOLD, 1, 30, 29, 0.88)
    add("x-trial-2000", Stimulus.INTERVAL, 1, 25, 25, 1.0, distance = true, timeTrial = true, trialDistanceM = 2000)
    add("x-trial-5000", Stimulus.THRESHOLD, 1, 40, 40, 1.0, distance = true, timeTrial = true, trialDistanceM = 5000)
}
