package nl.ergobuddy.core.plan

/** How much a workout matters when not everything fits in a week. The order of the entries is the order of priority. */
enum class Importance { KEY, NORMAL, EASY }

/** Build-up week, lighter (recovery) week, or the easy week(s) before a race. */
enum class WeekKind { BUILD, LIGHT, TAPER }

/**
 * One workout of a plan.
 *
 * @property key unique within the plan and stable, so it can be stored and referred to
 * @property workoutId id in the workout library
 * @property weekday planned day 1 = Monday .. 7 = Sunday; null in a plan without fixed days
 */
data class PlannedWorkout(
    val key: String,
    val workoutId: String,
    val weekday: Int?,
    val importance: Importance,
    val stimulus: Stimulus,
    val load: Int,
    /** What the maker of an uploaded schedule wrote with this training; null for a generated plan. */
    val note: String? = null,
)

/**
 * One week of a plan.
 *
 * @property mondays the Mondays (epoch days) of the calendar weeks in which this week was or is active; the last one is current.
 *   There is more than one after a pause that interrupted the week, so that what was rowed before the pause keeps counting.
 * @property skipped the week fell entirely in a pause of a race plan and no longer counts
 */
data class PlanWeek(
    val number: Int,
    val mondays: List<Long>,
    val kind: WeekKind,
    val workouts: List<PlannedWorkout>,
    val skipped: Boolean = false,
    /** What the maker of an uploaded schedule wrote with this week; null for a generated plan. */
    val note: String? = null,
) {
    val monday: Long get() = mondays.last()
    val sunday: Long get() = monday + 6
    val load: Int get() = workouts.sumOf { it.load }
}

data class TrainingPlan(val request: PlanRequest, val weeks: List<PlanWeek>)
