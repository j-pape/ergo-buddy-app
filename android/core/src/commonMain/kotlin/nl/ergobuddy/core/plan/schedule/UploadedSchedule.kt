package nl.ergobuddy.core.plan.schedule

import nl.ergobuddy.core.plan.Importance
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.PlanWeek
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.Stimulus
import nl.ergobuddy.core.plan.TrainingPlan
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.plan.mondayOf

/** What starting a schedule gives, or why it cannot be started. */
sealed interface UploadedStart {
    /** [plan] to run, with the own workouts it needs (id in the document to the document). */
    data class Started(val plan: RunningPlan, val ownWorkouts: Map<String, String>, val droppedWeeks: Int) : UploadedStart

    /** The race is on or before the start day. */
    data object RacePassed : UploadedStart

    /** Every week of the schedule is over on the start day. */
    data object NothingLeft : UploadedStart
}

/**
 * Turns an uploaded schedule into a plan that runs like any other: today's training, moving what was missed, pausing, the FTP test. Nothing in it is planned
 * again: what is in the document is what is rowed.
 *
 * **Anchoring.** Without a race the first week is the calendar week of the start day. With a race the schedule counts back from the race week: its last
 * week is the week of the race, so whoever starts later loses the first weeks (a week that is over on the start day is dropped, the weeks keep their
 * order and are numbered again from 1). On a start in the middle of a week the trainings of that week before the start day are dropped.
 */
object UploadedSchedule {
    /** The id of an own workout of a schedule as the rest of the app knows it (sessions store it); [scheduleKey] is the id of the schedule. */
    fun ownWorkoutId(scheduleKey: String, ownId: String): String = "$OWN_PREFIX${scheduleKey.take(KEY_LENGTH)}:$ownId"

    fun isOwnWorkoutId(workoutId: String): Boolean = workoutId.startsWith(OWN_PREFIX)

    /** Everything after the prefix: `<key>:<id in the document>`; null for a workout that is not an own workout of a schedule. */
    fun parseOwnWorkoutId(workoutId: String): Pair<String, String>? =
        workoutId.takeIf { isOwnWorkoutId(it) }?.removePrefix(OWN_PREFIX)?.split(':', limit = 2)?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun start(document: ScheduleDocument, startEpochDay: Long, scheduleKey: String, ftpW: Int, ftpAtStartW: Int? = null): UploadedStart {
        require(document.source == ScheduleSource.UPLOADED) { "Only an uploaded schedule is started like this" }
        val race = document.race
        if (race != null && race.epochDay <= startEpochDay) return UploadedStart.RacePassed
        val count = document.weeks.size
        val firstMonday = if (race != null) mondayOf(race.epochDay) - 7L * (count - 1) else mondayOf(startEpochDay)
        val start = if (race != null) maxOf(startEpochDay, firstMonday) else startEpochDay
        val keptIndexes = document.weeks.indices.filter { firstMonday + 7L * it + 6 >= start }
        if (keptIndexes.isEmpty()) return UploadedStart.NothingLeft

        val own = document.ownWorkouts.associateBy { it.id }
        val figures = HashMap<TrainingRef, WorkoutFigures>()
        fun figuresOf(ref: TrainingRef): WorkoutFigures = figures.getOrPut(ref) {
            when (ref) {
                is TrainingRef.Library -> requireNotNull(ScheduleMeasures.library(ref.id, ftpW)) { "unknown workout ${ref.id}" }
                is TrainingRef.Own -> ScheduleMeasures.of(requireNotNull(own[ref.id]) { "unknown own workout ${ref.id}" }.workout.blocks, ftpW)
            }
        }
        val weeks = keptIndexes.mapIndexed { position, index ->
            val monday = firstMonday + 7L * index
            val week = document.weeks[index]
            val workouts = week.trainings.mapIndexedNotNull { ti, t ->
                // the first week that is left may begin after its Monday
                if (position == 0 && t.day != null && monday + t.day - 1 < start) return@mapIndexedNotNull null
                val f = figuresOf(t.ref)
                val stimulus = stimulusOf(t.ref, f)
                PlannedWorkout(
                    key = "u${index + 1}-$ti",
                    workoutId = when (val r = t.ref) {
                        is TrainingRef.Library -> r.id
                        is TrainingRef.Own -> ownWorkoutId(scheduleKey, r.id)
                    },
                    weekday = t.day,
                    importance = t.importance ?: if (f.hard) Importance.KEY else if (stimulus == Stimulus.RECOVERY) Importance.EASY else Importance.NORMAL,
                    stimulus = stimulus,
                    load = f.load,
                    note = t.note,
                )
            }
            PlanWeek(
                number = position + 1,
                mondays = listOf(monday),
                // a week of rest is a light week without trainings; the race week is the last easy week
                kind = when (week.kind) {
                    ScheduleWeekKind.BUILD -> WeekKind.BUILD
                    ScheduleWeekKind.LIGHT, ScheduleWeekKind.REST -> WeekKind.LIGHT
                    ScheduleWeekKind.TAPER, ScheduleWeekKind.RACE -> WeekKind.TAPER
                },
                workouts = workouts,
                note = week.note,
            )
        }
        val days = weeks.flatMap { it.workouts }.mapNotNull { it.weekday }
        val request = PlanRequest(
            goal = when (document.goal) {
                ScheduleGoal.FASTER_2K -> PlanGoal.FASTER_2K
                ScheduleGoal.RAISE_FTP -> PlanGoal.RAISE_FTP
                ScheduleGoal.HEALTH -> PlanGoal.WEIGHT_HEALTH
                ScheduleGoal.RACE -> PlanGoal.RACE
                ScheduleGoal.FITTER, ScheduleGoal.OTHER, null -> PlanGoal.FITTER
            },
            weeks = weeks.size,
            perWeek = (weeks.maxOf { it.workouts.size }).coerceIn(1, 7),
            maxMinutes = UPLOADED_MAX_MINUTES,
            level = Level.ONCE_OR_TWICE,
            startEpochDay = start,
            fixedDays = days.distinct().sorted(),
            race = race?.let { Race(it.epochDay, it.distanceM) },
            uploaded = true,
        )
        // by the id the plan and the sessions use for them
        val ownDocuments = weeks.flatMap { it.workouts }.map { it.workoutId }.distinct().mapNotNull { id ->
            parseOwnWorkoutId(id)?.let { (_, ownId) -> id to own.getValue(ownId).document }
        }.toMap()
        return UploadedStart.Started(RunningPlan(TrainingPlan(request, weeks), ftpAtStartW = ftpAtStartW), ownDocuments, keptIndexes.first())
    }

    /**
     * The plan of a schedule that runs on another phone, for taking it over: started on the day it was started there, with what its state says.
     * What was rowed there is not known here, and weeks that moved because of a pause on the other phone are not moved again.
     */
    fun restore(document: ScheduleDocument, state: ScheduleState, scheduleKey: String, ftpW: Int): UploadedStart {
        val startDay = state.startEpochDay ?: return UploadedStart.NothingLeft
        val started = start(document, startDay, scheduleKey, state.ftpAtStartW ?: ftpW, state.ftpAtStartW)
        if (started !is UploadedStart.Started) return started
        val kept = started.plan.plan.weeks
        val offset = document.weeks.size - kept.size
        val moved = state.weekMondays?.takeIf { it.size == document.weeks.size && kept.indices.all { i -> it[offset + i].isNotEmpty() } }
        val weeks = kept.mapIndexed { i, w ->
            if (moved == null) w else w.copy(mondays = moved[offset + i], skipped = state.skippedWeeks.orEmpty().contains(offset + i))
        }
        val plan = started.plan.copy(
            plan = started.plan.plan.copy(weeks = weeks),
            pausedSince = state.pausedSince, missedAnsweredThrough = state.missedAnsweredThrough, revision = state.revision,
            raceStartMinute = state.raceStartMinute, doneElsewhere = state.doneKeys.orEmpty().toSet(),
        )
        return started.copy(plan = plan)
    }

    /** The stimulus of a library workout; the planner's own for the ones it knows. */
    internal fun stimulusOfLibrary(id: String, f: WorkoutFigures): Stimulus = stimulusOf(TrainingRef.Library(id), f)

    /** The stimulus of a training: the planner's for a library workout, from the intensity for an own one. */
    private fun stimulusOf(ref: TrainingRef, f: WorkoutFigures): Stimulus {
        if (ref is TrainingRef.Library) nl.ergobuddy.core.plan.PlanClasses.byId[ref.id]?.let { cls ->
            when (cls) {
                is nl.ergobuddy.core.plan.PlanClass.Training -> return cls.stimulus
                is nl.ergobuddy.core.plan.PlanClass.TimeTrial -> return cls.stimulus
                is nl.ergobuddy.core.plan.PlanClass.LongRace -> return cls.stimulus
                nl.ergobuddy.core.plan.PlanClass.Never -> Unit
            }
        }
        return when {
            f.hard && f.intensity >= INTERVAL_FROM -> Stimulus.INTERVAL
            f.hard -> Stimulus.THRESHOLD
            f.intensity < RECOVERY_BELOW -> Stimulus.RECOVERY
            else -> Stimulus.ENDURANCE
        }
    }

    private const val OWN_PREFIX = "s:"
    private const val KEY_LENGTH = 8
    private const val UPLOADED_MAX_MINUTES = 75
    private const val INTERVAL_FROM = 1.0
    private const val RECOVERY_BELOW = 0.60
}
