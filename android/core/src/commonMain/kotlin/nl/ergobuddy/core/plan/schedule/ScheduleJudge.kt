package nl.ergobuddy.core.plan.schedule

import nl.ergobuddy.core.plan.PlanRules
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.workout.library.TargetSpec

/** One problem found by [ScheduleJudge]: a stable code (see the plan of the schedule feature and `contracts/schedule-examples/manifest.json`) and where. */
data class ScheduleIssue(val code: String, val path: String)

data class ScheduleJudgement(val errors: List<ScheduleIssue>, val warnings: List<ScheduleIssue>) {
    val errorCodes: Set<String> get() = errors.map { it.code }.toSet()
    val warningCodes: Set<String> get() = warnings.map { it.code }.toSet()
    val usable: Boolean get() = errors.isEmpty()
}

/**
 * Judges a read schedule the way the website does: errors make it unusable, warnings do not. The website judged it before it was sent here, so for a
 * schedule from the account this should find nothing; it is the defence against a schedule the server should not have let through, and the reference
 * for the examples of the contract (`ScheduleExamplesTest`).
 */
object ScheduleJudge {
    fun judge(doc: ScheduleDocument): ScheduleJudgement {
        val errors = ArrayList<ScheduleIssue>()
        val warnings = ArrayList<ScheduleIssue>()
        fun error(code: String, path: String) { errors += ScheduleIssue(code, path) }
        fun warn(code: String, path: String) { warnings += ScheduleIssue(code, path) }

        val own = doc.ownWorkouts.associateBy { it.id }
        if (own.size != doc.ownWorkouts.size) error("own.duplicate_id", "workouts")
        for (i in doc.brokenOwnWorkouts) error("own.invalid_workout", "workouts.$i")
        for ((path, text) in doc.texts) if (text.any { it.isISOControl() }) error("text.invalid", path)
        if (doc.weeks.size > ScheduleLimits.MAX_WEEKS && doc.race == null) error("weeks.count", "weeks")

        val figures = HashMap<TrainingRef, WorkoutFigures?>()
        fun figuresOf(ref: TrainingRef): WorkoutFigures? = figures.getOrPut(ref) {
            when (ref) {
                is TrainingRef.Library -> ScheduleMeasures.library(ref.id)
                is TrainingRef.Own -> own[ref.id]?.let { ScheduleMeasures.of(it.workout.blocks, ScheduleLimits.REFERENCE_FTP) }
            }
        }

        val used = HashSet<String>()
        val dayModes = HashSet<String>()
        var total = 0
        class Week(val kind: ScheduleWeekKind, val load: Int, val hardDays: List<Int>)
        val weeks = ArrayList<Week>()
        doc.weeks.forEachIndexed { wi, week ->
            val trainings = week.trainings
            if (week.kind == ScheduleWeekKind.REST && trainings.isNotEmpty()) error("week.rest_has_trainings", "weeks.$wi")
            if (trainings.size > ScheduleLimits.SESSIONS_ERROR) error("week.too_many_trainings", "weeks.$wi.days")
            else if (trainings.size > ScheduleLimits.SESSIONS_WARN) warn("trainings.per_week_high", "weeks.$wi.days")
            val numbers = trainings.mapNotNull { it.day }
            // the long day of a generated long-distance plan has two spells on one day
            if (doc.source == ScheduleSource.UPLOADED && numbers.toSet().size != numbers.size) error("day.duplicate", "weeks.$wi.days")
            if (trainings.isNotEmpty()) dayModes += if (numbers.size == trainings.size) "all" else if (numbers.isEmpty()) "none" else "mixed"
            total += trainings.size
            var seconds = 0
            var load = 0
            var hard = 0
            val hardDays = ArrayList<Int>()
            val refs = ArrayList<TrainingRef>()
            trainings.forEachIndexed { ti, t ->
                val ref = t.ref
                val f = figuresOf(ref)
                if (f == null) {
                    error(if (ref is TrainingRef.Library) "library.unknown" else "own.unknown", "weeks.$wi.days.$ti")
                    return@forEachIndexed
                }
                if (ref is TrainingRef.Own) used += ref.id
                refs += ref
                seconds += f.seconds
                load += f.load
                if (f.seconds > ScheduleLimits.SESSION_SECONDS_ERROR) error("duration.session_error", "weeks.$wi.days.$ti")
                else if (f.seconds > ScheduleLimits.SESSION_SECONDS_WARN) warn("duration.session_warn", "weeks.$wi.days.$ti")
                if (f.hard) {
                    hard++
                    t.day?.let { hardDays += it }
                }
            }
            if (seconds > ScheduleLimits.WEEK_SECONDS_ERROR) error("duration.week_error", "weeks.$wi")
            else if (seconds > ScheduleLimits.WEEK_SECONDS_WARN) warn("duration.week_warn", "weeks.$wi")
            if (load > ScheduleLimits.WEEK_LOAD_ERROR) error("load.week_error", "weeks.$wi")
            else if (load > ScheduleLimits.WEEK_LOAD_WARN) warn("load.week_warn", "weeks.$wi")
            if (hard > ScheduleLimits.HARD_ERROR) error("hard.week_error", "weeks.$wi")
            else if (hard > ScheduleLimits.HARD_WARN) warn("hard.week_warn", "weeks.$wi")
            val sorted = hardDays.sorted()
            if (sorted.zipWithNext().any { (a, b) -> b - a == 1 }) warn("hard.consecutive", "weeks.$wi")
            if (refs.groupingBy { it }.eachCount().any { it.value > PlanRules.MAX_SAME_EASY_PER_WEEK }) warn("same.workout_repeated", "weeks.$wi")
            weeks += Week(week.kind, load, sorted)
        }
        if ("mixed" in dayModes || dayModes.size > 1) error("day.mixed", "weeks")
        if (total == 0) error("trainings.none", "weeks")
        if (total > ScheduleLimits.MAX_TRAININGS) error("trainings.total", "weeks")
        if ((doc.ownWorkouts.map { it.id }.toSet() - used).isNotEmpty()) warn("own.unused", "workouts")

        var previous: Int? = null
        weeks.forEachIndexed { wi, w ->
            if (w.kind == ScheduleWeekKind.BUILD && w.load > 0) {
                previous?.let { p ->
                    val allowed = PlanRules.maxBuildLoad(p)
                    if (w.load > 2 * allowed) error("load.jump_error", "weeks.$wi")
                    else if (w.load > allowed) warn("load.jump_warn", "weeks.$wi")
                }
                previous = w.load
            }
        }
        val kinds = weeks.map { it.kind }
        if (kinds.count { it == ScheduleWeekKind.BUILD } >= 6 && ScheduleWeekKind.LIGHT !in kinds && ScheduleWeekKind.REST !in kinds) warn("rest.missing", "weeks")
        if (doc.ownWorkouts.any { o -> o.workout.blocks.any { it.target is TargetSpec.PowerWatts } }) warn("watts.fixed", "workouts")
        doc.race?.let { race ->
            val raceWeekday = civilDateOf(race.epochDay * 86_400_000L).weekday
            if (weeks.last().hardDays.any { raceWeekday - it in 0 until PlanRules.NO_HARD_DAYS_BEFORE_RACE }) warn("hard.before_race", "weeks.${weeks.size - 1}")
        }
        return ScheduleJudgement(errors, warnings)
    }
}
