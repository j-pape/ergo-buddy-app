package nl.ergobuddy.core.plan.schedule

import nl.ergobuddy.core.plan.Importance
import nl.ergobuddy.core.workout.exchange.ExchangeWorkout

/** Where a schedule document comes from: written by somebody and uploaded, or made by this app's own planner. */
enum class ScheduleSource { UPLOADED, GENERATED }

enum class ScheduleGoal { FASTER_2K, FITTER, RAISE_FTP, HEALTH, RACE, OTHER }

enum class ScheduleWeekKind { BUILD, LIGHT, TAPER, RACE, REST }

/** The race a schedule leads to; [epochDay] is its date. */
/** [turnOnMinutes] and [turnOffMinutes] (both or neither) are for a long race rowed in turns, in a generated schedule. */
data class ScheduleRace(val epochDay: Long, val distanceM: Int, val turnOnMinutes: Int? = null, val turnOffMinutes: Int? = null)

/** What a training is: a workout of the library, or one of the own workouts in the document. */
sealed interface TrainingRef {
    data class Library(val id: String) : TrainingRef
    data class Own(val id: String) : TrainingRef
}

/**
 * One training of a week. [day] is 1 (Monday) to 7 (Sunday), or null in a schedule without days. [key] is the stable key of a generated schedule.
 */
data class ScheduleTraining(
    val ref: TrainingRef,
    val day: Int?,
    val importance: Importance?,
    val note: String?,
    val key: String?,
)

data class ScheduleWeek(
    val kind: ScheduleWeekKind,
    val note: String?,
    val trainings: List<ScheduleTraining>,
    /** Generated schedules: the Mondays (epoch days) of the calendar weeks in which this week was or is active. */
    val mondays: List<Long>,
    val skipped: Boolean,
)

/** An own workout of a schedule: the document as it was (kept for storage) and its parsed blocks. */
class ScheduleOwnWorkout(val id: String, val document: String, val workout: ExchangeWorkout)

/** A schedule document of `contracts/schedule.schema.json`, read. The numbers of a generated schedule's `request` stay in [requestJson]. */
data class ScheduleDocument(
    val source: ScheduleSource,
    val name: String,
    val description: String,
    val goal: ScheduleGoal?,
    val race: ScheduleRace?,
    val weeks: List<ScheduleWeek>,
    val ownWorkouts: List<ScheduleOwnWorkout>,
    /** The `request` object of a generated schedule as JSON text; null for an uploaded one. */
    val requestJson: String?,
    /** Indexes in `workouts` of own workouts that are not workouts the contract allows (the judge reports them). */
    val brokenOwnWorkouts: List<Int> = emptyList(),
    /** Every text of the document, with its path, for the text check of the judge. */
    val texts: List<Pair<String, String>> = emptyList(),
)
