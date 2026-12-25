package nl.ergobuddy.core.plan.schedule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.plan.Importance
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlanClass
import nl.ergobuddy.core.plan.PlanClasses
import nl.ergobuddy.core.plan.PlanLoad
import nl.ergobuddy.core.plan.Stimulus
import nl.ergobuddy.core.profile.FtpEstimator
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.PlanWeek
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.TrainingPlan
import nl.ergobuddy.core.plan.Turns
import nl.ergobuddy.core.plan.WeekKind

/**
 * A plan made by the planner of this app as a schedule document (`source` generated) and back: what the account keeps of it, so that it can be
 * restored on another phone. What is only known while running (pause, answered weeks, FTP at the start) is in [ScheduleState], not in the document.
 */
object GeneratedSchedule {
    private val goals = mapOf(
        PlanGoal.FASTER_2K to "faster2k", PlanGoal.FITTER to "fitter", PlanGoal.RAISE_FTP to "raiseFtp", PlanGoal.WEIGHT_HEALTH to "health", PlanGoal.RACE to "race",
    )
    private val levels = mapOf(Level.HARDLY to "hardly", Level.ONCE_OR_TWICE to "onceOrTwice", Level.THREE_OR_MORE to "threeOrMore")
    private val kinds = mapOf(WeekKind.BUILD to "build", WeekKind.LIGHT to "light", WeekKind.TAPER to "taper")
    private val importances = mapOf(Importance.KEY to "key", Importance.NORMAL to "normal", Importance.EASY to "easy")

    /** The document of [running] under [name]. */
    fun toDocument(running: RunningPlan, name: String): String {
        val request = running.plan.request
        require(!request.uploaded) { "Only a plan of the planner is a generated schedule" }
        return buildJsonObject {
            put("schemaVersion", SCHEDULE_SCHEMA_VERSION)
            put("source", "generated")
            put("name", name.take(ScheduleLimits.MAX_NAME).ifBlank { "Schema" })
            put("goal", goals.getValue(request.goal))
            request.race?.let { race ->
                put(
                    "race",
                    buildJsonObject {
                        put("date", isoDate(race.epochDay))
                        put("distanceM", race.distanceM)
                        race.turns?.let { put("turns", buildJsonObject { put("onMinutes", it.onMinutes); put("offMinutes", it.offMinutes) }) }
                    },
                )
            }
            put(
                "request",
                buildJsonObject {
                    put("goal", goals.getValue(request.goal))
                    request.weeks?.let { put("weeks", it) }
                    put("perWeek", request.perWeek)
                    put("maxMinutes", request.maxMinutes)
                    put("level", levels.getValue(request.level))
                    put("startDate", isoDate(request.startEpochDay))
                    if (request.fixedDays.isNotEmpty()) put("fixedDays", JsonArray(request.fixedDays.map { JsonPrimitive(it) }))
                    request.longDay?.let { put("longDay", it); put("longDayMinutes", request.longDayMinutes) }
                },
            )
            put(
                "weeks",
                buildJsonArray {
                    for (week in running.plan.weeks) {
                        add(
                            buildJsonObject {
                                put("kind", kinds.getValue(week.kind))
                                put("mondays", JsonArray(week.mondays.map { JsonPrimitive(isoDate(it)) }))
                                if (week.skipped) put("skipped", true)
                                put(
                                    "days",
                                    buildJsonArray {
                                        for (w in week.workouts) {
                                            add(
                                                buildJsonObject {
                                                    w.weekday?.let { put("day", it) }
                                                    put("library", w.workoutId)
                                                    put("id", w.key)
                                                    put("importance", importances.getValue(w.importance))
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    /** A long-distance plan counts every workout at the lowest FTP (as `LongRacePlanner` does); a long spell is endurance, the rest has its class. */
    private fun longRaceFigures(id: String): Pair<Stimulus, Int> {
        val load = PlanLoad.of(requireNotNull(WorkoutLibrary.byId(id)), FtpEstimator.MIN_W)
        val stimulus = when (val cls = PlanClasses.byId[id]) {
            is PlanClass.Training -> cls.stimulus
            is PlanClass.TimeTrial -> cls.stimulus
            is PlanClass.LongRace -> cls.stimulus
            else -> Stimulus.ENDURANCE
        }
        return (if (WorkoutLibrary.longSpellMinutesOf(id) != null) Stimulus.ENDURANCE else stimulus) to load
    }

    /**
     * The running plan of a generated [document] and the [state] that went with it; null when it cannot be restored (a workout this app does not have,
     * an answer the planner would not accept). The numbers of a workout are those of the planner's catalog at the FTP of the start (or [ftpW] when the state has none).
     */
    fun restore(document: ScheduleDocument, state: ScheduleState?, ftpW: Int): RunningPlan? = runCatching {
        require(document.source == ScheduleSource.GENERATED)
        val r = Json.parseToJsonElement(requireNotNull(document.requestJson)) as JsonObject
        fun text(name: String) = (r[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun number(name: String) = (r[name] as? JsonPrimitive)?.takeIf { !it.isString && it !== JsonNull }?.content?.toIntOrNull()
        val goal = goals.entries.first { it.value == text("goal") }.key
        val race = document.race?.let { Race(it.epochDay, it.distanceM, if (it.turnOnMinutes != null && it.turnOffMinutes != null) Turns(it.turnOnMinutes, it.turnOffMinutes) else null) }
        val fixed = (r["fixedDays"] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content.toInt() }
        val request = PlanRequest(
            goal = goal, weeks = number("weeks"), perWeek = requireNotNull(number("perWeek")), maxMinutes = requireNotNull(number("maxMinutes")),
            level = levels.entries.first { it.value == text("level") }.key, startEpochDay = parseDate(requireNotNull(text("startDate"))),
            fixedDays = fixed, race = race, longDay = number("longDay"), longDayMinutes = number("longDayMinutes") ?: PlanRequest.LONG_DAY_MINUTES.last(),
        )
        // the loads are those the planner had, with the FTP of the start
        val catalog = PlanCatalog.forFtp(state?.ftpAtStartW ?: ftpW)
        val weeks = document.weeks.mapIndexed { index, week ->
            PlanWeek(
                number = index + 1,
                mondays = week.mondays.also { require(it.isNotEmpty()) },
                kind = kinds.entries.first { it.value == week.kind.name.lowercase() }.key,
                skipped = week.skipped,
                workouts = week.trainings.map { t ->
                    val id = (t.ref as TrainingRef.Library).id
                    val (stimulus, load) = if (request.longDay != null) longRaceFigures(id) else catalog.first { it.id == id }.let { it.stimulus to it.load }
                    PlannedWorkout(requireNotNull(t.key), id, t.day, requireNotNull(t.importance), stimulus, load)
                },
            )
        }
        RunningPlan(
            TrainingPlan(request, weeks), state?.ftpAtStartW, state?.pausedSince, state?.missedAnsweredThrough, state?.revision ?: 0, state?.raceStartMinute,
            doneElsewhere = state?.doneKeys.orEmpty().toSet(),
        )
    }.getOrNull()
}
