package nl.ergobuddy.core.plan

/** What the rower trains for. */
enum class PlanGoal { FASTER_2K, FITTER, RAISE_FTP, WEIGHT_HEALTH, RACE }

/** How much the rower trains now (decision T5). */
enum class Level { HARDLY, ONCE_OR_TWICE, THREE_OR_MORE }

/** A long race rowed in turns: [onMinutes] rowing, then [offMinutes] off the oars (steering, eating). */
data class Turns(val onMinutes: Int = 60, val offMinutes: Int = 60) {
    init {
        require(onMinutes > 0 && offMinutes > 0) { "Turns must last some time" }
    }
}

/** A race: its date as an epoch day (see `core/profile/Calendar.kt`) and its distance. */
data class Race(val epochDay: Long, val distanceM: Int, val turns: Turns? = null) {
    init {
        require(distanceM > 0) { "Race distance must be positive" }
    }
}

/**
 * The answers of the wizard. [weeks] is 4, 8 or 12 for every goal except [PlanGoal.RACE], which has [race] instead and runs until that date.
 * [fixedDays] is empty (flexible) or holds exactly [perWeek] different weekdays, 1 = Monday .. 7 = Sunday. [startEpochDay] is the first day that may be trained.
 */
data class PlanRequest(
    val goal: PlanGoal,
    val weeks: Int?,
    val perWeek: Int,
    val maxMinutes: Int,
    val level: Level,
    val startEpochDay: Long,
    val fixedDays: List<Int> = emptyList(),
    val race: Race? = null,
    /**
     * The weekday of the long day of a long-distance race: two spells of rowing on one day. One of [fixedDays]. Null = a plan without a long day.
     */
    val longDay: Int? = null,
    /** The longest spell of the long day, in minutes; the long day has two of them. */
    val longDayMinutes: Int = LONG_DAY_MINUTES.last(),
    /**
     * A plan that was made by somebody else (an uploaded schedule), not by [PlanGenerator]: the answers of the wizard do not exist, so [perWeek] is the
     * most trainings in a week, [fixedDays] the weekdays that are used (empty: no days), [weeks] the number of weeks and [race] may go with any goal.
     * Such a plan is never planned again from this request: [PlanProgress.change], [PlanProgress.moveRace] and the lightening of a week do not apply.
     */
    val uploaded: Boolean = false,
) {
    init {
        if (uploaded) {
            require(perWeek in 1..7) { "Between 1 and 7 trainings a week, not $perWeek" }
            require(fixedDays.size <= 7 && fixedDays.toSet().size == fixedDays.size && fixedDays.all { it in 1..7 }) { "Weekdays: $fixedDays" }
            require(weeks == null || weeks > 0) { "A schedule has weeks" }
            require(longDay == null) { "A long day belongs to a generated plan" }
            require(race == null || race.epochDay > startEpochDay) { "The race must be after the start date" }
        } else {
            require(perWeek in PER_WEEK) { "Between 2 and 6 workouts a week, not $perWeek" }
            require(maxMinutes in MAX_MINUTES) { "Maximum duration must be one of $MAX_MINUTES" }
            require(fixedDays.isEmpty() || (fixedDays.size == perWeek && fixedDays.toSet().size == perWeek && fixedDays.all { it in 1..7 })) {
                "Fixed days must be empty or $perWeek different weekdays: $fixedDays"
            }
            require(longDay == null || (goal == PlanGoal.RACE && longDay in fixedDays)) { "A long day belongs to a race plan and is one of its days" }
            require(longDayMinutes in LONG_DAY_MINUTES) { "A spell of the long day lasts one of $LONG_DAY_MINUTES minutes" }
            if (goal == PlanGoal.RACE) {
                require(race != null && weeks == null) { "A race plan has a race and no number of weeks" }
                require(race.epochDay > startEpochDay) { "The race must be after the start date" }
                require(race.epochDay - startEpochDay <= MAX_RACE_DAYS) { "The race is more than $MAX_RACE_DAYS days away" }
            } else {
                require(race == null && weeks in LENGTHS) { "A plan without a race lasts one of $LENGTHS weeks" }
            }
        }
    }

    companion object {
        val PER_WEEK = 2..6
        val MAX_MINUTES = listOf(30, 45, 60, 75)
        val LENGTHS = listOf(4, 8, 12)
        const val MAX_RACE_DAYS = 364L
        val LONG_DAY_MINUTES = listOf(30, 45, 60)
    }
}

/** What the wizard recommends for a goal; [weeks] is null for a race (the date decides). The reason is an app text. */
data class PlanAdvice(val weeks: Int?, val perWeek: Int)

object PlanAdvisor {
    fun adviceFor(goal: PlanGoal): PlanAdvice = when (goal) {
        PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP -> PlanAdvice(8, 3)
        PlanGoal.WEIGHT_HEALTH -> PlanAdvice(12, 3)
        PlanGoal.RACE -> PlanAdvice(null, 3)
    }
}
