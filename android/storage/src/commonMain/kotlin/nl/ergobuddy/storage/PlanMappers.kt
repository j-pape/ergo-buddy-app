package nl.ergobuddy.storage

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
import nl.ergobuddy.core.plan.Turns
import nl.ergobuddy.core.plan.WeekKind

/** The value of [PlanEntity.status]; [ACTIVE] is the plan the dashboard shows. */
enum class PlanState { ACTIVE, FINISHED, STOPPED }

/** The rows of a running plan. [id] 0 makes a new plan; an existing id replaces that plan. */
fun RunningPlan.toStored(createdAtMs: Long, state: PlanState = PlanState.ACTIVE, id: Long = 0, previous: StoredPlan? = null): StoredPlan {
    val request = plan.request
    val entity = PlanEntity(
        id = id, status = state.name, createdAt = createdAtMs, goal = request.goal.name, weeks = request.weeks, perWeek = request.perWeek,
        maxMinutes = request.maxMinutes, level = request.level.name, startEpochDay = request.startEpochDay,
        fixedDays = encodeIntList(request.fixedDays)!!, raceEpochDay = request.race?.epochDay, raceDistanceM = request.race?.distanceM,
        ftpAtStartW = ftpAtStartW, pausedSince = pausedSince, missedAnsweredThrough = missedAnsweredThrough, revision = revision,
        turnOnMinutes = request.race?.turns?.onMinutes, turnOffMinutes = request.race?.turns?.offMinutes, longDay = request.longDay,
        longDayMinutes = request.longDay?.let { request.longDayMinutes }, raceStartMinute = raceStartMinute,
        source = if (request.uploaded) PlanEntity.UPLOADED else PlanEntity.GENERATED,
        // what only the stored plan knows stays when the plan is saved again after a change of its progress
        title = previous?.plan?.title, remoteId = previous?.plan?.remoteId, remoteVersion = previous?.plan?.remoteVersion,
        remoteState = previous?.plan?.remoteState,
        doneElsewhere = doneElsewhere.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(","),
    )
    val weeks = plan.weeks.map { week ->
        PlanWeekEntity(id, week.number, encodeIntList(week.mondays.map { it.toInt() })!!, week.kind.name, week.skipped, week.note)
    }
    val workouts = plan.weeks.flatMap { week ->
        week.workouts.mapIndexed { position, w ->
            PlannedWorkoutEntity(id, week.number, position, w.key, w.workoutId, w.weekday, w.importance.name, w.stimulus.name, w.load, w.note)
        }
    }
    return StoredPlan(entity, weeks, workouts, previous?.ownWorkouts.orEmpty())
}

/**
 * The rows of a schedule that was just started: [title] and the documents of its own workouts ([ownWorkouts]: workout id in the plan to document).
 */
fun RunningPlan.toStoredUpload(createdAtMs: Long, title: String, ownWorkouts: Map<String, String>): StoredPlan {
    require(plan.request.uploaded) { "Only an uploaded schedule has a title and own workouts" }
    val stored = toStored(createdAtMs)
    return stored.copy(
        plan = stored.plan.copy(title = title, remoteState = PlanEntity.REMOTE_PENDING),
        ownWorkouts = ownWorkouts.map { (id, document) -> PlanOwnWorkoutEntity(0, id, document) },
    )
}

/**
 * The optional parts of a plan as far as they make sense together; a part that does not (an imported file can hold anything) is left out: turns
 * without both lengths or without a race, a long day without a race or outside the chosen days, a start time without a race.
 */
internal fun PlanEntity.consistent(): PlanEntity {
    val uploaded = source == PlanEntity.UPLOADED
    val race = (goal == PlanGoal.RACE.name || uploaded) && raceEpochDay != null && raceDistanceM != null
    val turns = race && (turnOnMinutes ?: 0) > 0 && (turnOffMinutes ?: 0) > 0
    val long = !uploaded && race && longDay != null && longDay in decodeIntList(fixedDays).orEmpty()
    return copy(
        turnOnMinutes = turnOnMinutes.takeIf { turns },
        turnOffMinutes = turnOffMinutes.takeIf { turns },
        longDay = longDay.takeIf { long },
        longDayMinutes = longDayMinutes?.takeIf { long && it in PlanRequest.LONG_DAY_MINUTES },
        raceStartMinute = raceStartMinute?.takeIf { race && it in 0 until 24 * 60 },
    )
}

/**
 * The running plan of stored rows, or null if they cannot be read: a value this version of the app does not know (from a newer app, through an
 * import) or one that breaks the rules of a plan request.
 */
fun StoredPlan.toRunningPlan(): RunningPlan? = runCatching {
    val plan = plan.consistent()
    val uploaded = plan.source == PlanEntity.UPLOADED
    // with fixed days every workout has its day; the screens count on that
    require(decodeIntList(plan.fixedDays)!!.isEmpty() || workouts.all { it.weekday in 1..7 })
    val turns = plan.turnOnMinutes?.let { on -> plan.turnOffMinutes?.let { off -> Turns(on, off) } }
    val race = plan.raceEpochDay?.let { Race(it, requireNotNull(plan.raceDistanceM), turns) }
    val request = PlanRequest(
        goal = PlanGoal.valueOf(plan.goal), weeks = plan.weeks, perWeek = plan.perWeek, maxMinutes = plan.maxMinutes, level = Level.valueOf(plan.level),
        startEpochDay = plan.startEpochDay, fixedDays = decodeIntList(plan.fixedDays)!!, race = race, longDay = plan.longDay,
        longDayMinutes = plan.longDayMinutes ?: PlanRequest.LONG_DAY_MINUTES.last(), uploaded = uploaded,
    )
    val byWeek = workouts.groupBy { it.weekNumber }
    val planWeeks = weeks.sortedBy { it.number }.map { week ->
        val mondays = decodeIntList(week.mondays)!!.map { it.toLong() }
        require(mondays.isNotEmpty())
        PlanWeek(
            number = week.number, mondays = mondays, kind = WeekKind.valueOf(week.kind), skipped = week.skipped, note = week.note,
            workouts = byWeek[week.number].orEmpty().sortedBy { it.position }.map {
                PlannedWorkout(it.workoutKey, it.workoutId, it.weekday, Importance.valueOf(it.importance), Stimulus.valueOf(it.stimulus), it.load, it.note)
            },
        )
    }
    require(planWeeks.isNotEmpty())
    RunningPlan(TrainingPlan(request, planWeeks), plan.ftpAtStartW, plan.pausedSince, plan.missedAnsweredThrough, plan.revision, plan.raceStartMinute,
        plan.doneElsewhere?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty(),
    )
}.getOrNull()
