package nl.ergobuddy.core.plan

import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/** A rowed session as far as a plan cares: [workoutId] is null for a free workout, [completed] false for a stopped one. */
data class CompletedSession(val workoutId: String?, val epochDay: Long, val durationSec: Int, val completed: Boolean = true)

/**
 * A plan the user started. Everything else (what is done, moved or dropped) is derived from the sessions, so deleting a session is reflected.
 *
 * @property missedAnsweredThrough the Monday up to which the question about missed weeks has been answered
 * @property revision counts the changes of days or duration, to keep workout keys unique
 */
data class RunningPlan(
    val plan: TrainingPlan,
    val ftpAtStartW: Int? = null,
    val pausedSince: Long? = null,
    val missedAnsweredThrough: Long? = null,
    val revision: Int = 0,
    /** When the rower starts on race day, in minutes after midnight; for the swap schedule of a long race. */
    val raceStartMinute: Int? = null,
    /** Keys of trainings that were done on another phone that ran this plan before (a plan taken over); they count as done here. */
    val doneElsewhere: Set<String> = emptySet(),
)

/** [OPEN]: still to do (with a [WorkoutStatus.day] if the plan has fixed days); [DROPPED]: no longer fits in its week. */
enum class PlanStatus { DONE, OPEN, DROPPED }

/**
 * @property day done: the day it was rowed; open: the day it is now planned (null without fixed days); dropped: null
 * @property movedFrom the originally planned weekday, if the workout was done or is planned on another day
 */
data class WorkoutStatus(val workout: PlannedWorkout, val status: PlanStatus, val day: Long?, val movedFrom: Int? = null)

data class WeekView(val week: PlanWeek, val items: List<WorkoutStatus>) {
    val done: Int get() = items.count { it.status == PlanStatus.DONE }
    val left: Int get() = items.count { it.status == PlanStatus.OPEN }
    val dropped: Int get() = items.count { it.status == PlanStatus.DROPPED }
    val total: Int get() = items.size
}

data class UpcomingWorkout(val workout: PlannedWorkout, val day: Long?)

data class WeekLoad(val number: Int, val kind: WeekKind, val plannedLoad: Int, val doneLoad: Int)

/** The figures of the "plan finished" screen. */
data class PlanSummary(
    val goal: PlanGoal,
    val weeks: Int,
    val firstDay: Long,
    val lastDay: Long,
    val done: Int,
    val planned: Int,
    val totalSec: Int,
    val ftpStartW: Int?,
    val ftpEndW: Int?,
    /** Week with the highest rowed load; null if nothing was rowed. */
    val strongestWeek: Int?,
    val load: List<WeekLoad>,
)

/** What the dashboard shows today. `week` is the plan week number, `weeks` the number of weeks of the plan. */
sealed interface PlanToday {
    /** A plan with fixed days and a workout for today. */
    data class TrainingDay(
        val week: Int, val weeks: Int, val workout: PlannedWorkout, val movedFrom: Int?, val done: Int, val total: Int,
        /** On a day with two blocks of rowing: which one is next, 1 or 2, of [blocks]. */
        val block: Int = 1,
        val blocks: Int = 1,
    ) : PlanToday

    /** A plan with fixed days and nothing (more) to do today; also the days before the plan starts. */
    data class RestDay(val week: Int, val weeks: Int, val next: UpcomingWorkout?, val doneToday: Boolean, val done: Int, val total: Int) : PlanToday

    /** A plan without fixed days: [next] is the suggested next workout, [left] how many are left this week. */
    data class Flexible(
        val week: Int, val weeks: Int, val next: PlannedWorkout?, val left: Int, val doneToday: Boolean, val done: Int, val total: Int,
    ) : PlanToday

    data class RaceDay(val race: Race) : PlanToday

    data class Paused(val since: Long, val week: Int, val weeks: Int) : PlanToday

    /** A whole week without any planned workout; ask to continue where you were ([PlanProgress.continueWhereLeft]) or to run on ([PlanProgress.runOn]). */
    data class WeekMissed(val week: Int, val weeks: Int) : PlanToday

    data class Completed(val summary: PlanSummary) : PlanToday
}

/** Progress of a running plan. All functions are pure; "today" is an epoch day given by the caller. */
class PlanProgress(private val catalog: List<PlanWorkout> = PlanCatalog.standard) {

    fun start(request: PlanRequest, ftpW: Int? = null): RunningPlan = RunningPlan(PlanGenerator(catalog).generate(request), ftpAtStartW = ftpW)

    /**
     * Which planned workouts of [week] were rowed. A session counts for at most one workout with the same id in a calendar week of that plan week;
     * the planned day first. Free and stopped workouts never count. An FTP test is an all-out effort: it counts for one hard workout of the week that
     * was not rowed itself (that of its day first).
     */
    /**
     * [sessions] and what the phone that ran this plan before reported as done ([RunningPlan.doneElsewhere]), as sessions on the planned day. Same
     * list again gives the same list, so a function that calls another one does not count twice.
     */
    private fun withCarried(running: RunningPlan, sessions: List<CompletedSession>): List<CompletedSession> {
        if (running.doneElsewhere.isEmpty()) return sessions
        val carried = running.plan.weeks.flatMap { w ->
            w.workouts.filter { it.key in running.doneElsewhere }.map { CompletedSession(it.workoutId, w.monday + (it.weekday ?: 1) - 1, 0) }
        }
        return sessions + carried.filter { it !in sessions }
    }

    private fun matches(week: PlanWeek, sessions: List<CompletedSession>): Map<String, CompletedSession> {
        val pool = sessions.filter { s -> s.completed && s.workoutId != null && week.mondays.any { s.epochDay in it..it + 6 } }
            .sortedBy { it.epochDay }.toMutableList()
        val result = LinkedHashMap<String, CompletedSession>()
        fun take(w: PlannedWorkout, i: Int) {
            if (i >= 0) result[w.key] = pool.removeAt(i)
        }
        for (w in week.workouts) {
            val day = w.weekday ?: continue
            take(w, pool.indexOfFirst { it.workoutId == w.workoutId && weekdayOf(it.epochDay) == day })
        }
        for (w in week.workouts.sortedBy { it.importance.ordinal }) {
            if (w.key !in result) take(w, pool.indexOfFirst { it.workoutId == w.workoutId })
        }
        for (test in pool.filter { FtpTest.isTest(it.workoutId) }) {
            val open = week.workouts.filter { it.stimulus.hard && it.key !in result }.sortedBy { it.importance.ordinal }
            val replaced = open.firstOrNull { it.weekday == weekdayOf(test.epochDay) } ?: open.firstOrNull() ?: break
            result[replaced.key] = test
        }
        return result
    }

    /**
     * The state of one week on [today]: missed workouts move to free days, most important first, at most one a day; what does not fit is dropped,
     * least important first.
     */
    fun weekView(running: RunningPlan, week: PlanWeek, rowed: List<CompletedSession>, today: Long): WeekView {
        val sessions = withCarried(running, rowed)
        val done = matches(week, sessions)
        val request = running.plan.request
        val from = maxOf(today, week.monday, request.startEpochDay)
        val race = request.race
        val to = if (race == null) week.sunday else minOf(week.sunday, race.epochDay - 1)
        // the two blocks of a long day share a day: they are planned and moved together
        val units = week.workouts
            // the day before a race there is nothing hard any more
            .filter { it.key !in done && (race == null || !it.stimulus.hard || race.epochDay - from >= PlanRules.NO_HARD_DAYS_BEFORE_RACE) }
            .groupBy { if (isSpell(it) && it.weekday != null) "day-${it.weekday}" else it.key }
            .values.toList()
        // a day on which a planned workout was done takes no second one, except the other block of that day
        val usedDays = done.values.map { it.epochDay }.toSet()
        val free = (from..to).filter { it !in usedDays }.toMutableList()
        val started = units.associateWith { unit ->
            week.workouts.filter { isSpell(it) && isSpell(unit.first()) && it.weekday == unit.first().weekday }
                .mapNotNull { done[it.key]?.epochDay }.firstOrNull { it >= from && it <= to }
        }
        val keep = if (week.skipped) {
            emptyList()
        } else {
            units.sortedWith(compareBy({ unit -> unit.minOf { it.importance.ordinal } }, { it.first().weekday ?: 0 }))
                .let { sorted -> sorted.filter { started[it] != null } + sorted.filter { started[it] == null }.take(free.size) }
        }

        val days = HashMap<String, Long?>()
        fun put(unit: List<PlannedWorkout>, day: Long?) = unit.forEach { days[it.key] = day }
        if (request.fixedDays.isNotEmpty()) {
            for (unit in keep) {
                val day = started[unit] ?: (week.monday + unit.first().weekday!! - 1).takeIf { free.remove(it) && allowedOn(running, unit, it) }
                if (day != null) put(unit, day)
            }
            val hardDays = week.workouts.filter { it.stimulus.hard }.mapNotNull { done[it.key]?.epochDay ?: days[it.key] }.toMutableSet()
            // in a long-distance plan the long day counts as a hard day for where heavy work may move to
            val longDays = week.workouts.filter { isSpell(it) }.mapNotNull { done[it.key]?.epochDay ?: days[it.key] }.toSet()
            for (unit in keep) {
                if (unit.first().key in days) continue
                val hard = unit.first().stimulus.hard
                val open = free.filter { allowedOn(running, unit, it) }
                // preferably not next to another hard day; in a long-distance plan heavy work is never next to the long day
                val day = open.firstOrNull { d -> !hard || (d - 1 !in hardDays && d + 1 !in hardDays && d - 1 !in longDays && d + 1 !in longDays) }
                    ?: (if (hard && request.longDay != null) null else open.firstOrNull())
                    ?: continue
                free.remove(day)
                put(unit, day)
                if (hard) hardDays += day
            }
        } else {
            for (unit in keep) put(unit, null)
        }
        val items = week.workouts.map { w ->
            val session = done[w.key]
            when {
                session != null -> WorkoutStatus(w, PlanStatus.DONE, session.epochDay, w.weekday?.takeIf { it != weekdayOf(session.epochDay) })
                w.key in days -> WorkoutStatus(w, PlanStatus.OPEN, days[w.key], w.weekday?.takeIf { d -> days[w.key] != week.monday + d - 1 })
                else -> WorkoutStatus(w, PlanStatus.DROPPED, null)
            }
        }
        // with fixed days the week reads in the order of the days as they now stand; a dropped workout keeps its original place
        val ordered = if (request.fixedDays.isEmpty()) items else items.sortedBy { it.day ?: (week.monday + (it.workout.weekday ?: 1) - 1) }
        return WeekView(week, ordered)
    }

    private fun isSpell(w: PlannedWorkout) = WorkoutLibrary.longSpellMinutesOf(w.workoutId) != null

    /** In a long-distance plan heavy work stays away from the last days before the race, also when it moves. */
    private fun allowedOn(running: RunningPlan, unit: List<PlannedWorkout>, day: Long): Boolean {
        val request = running.plan.request
        val race = request.race
        return request.longDay == null || race == null || !unit.first().stimulus.hard || race.epochDay - day > PlanRules.NO_STRENGTH_DAYS_BEFORE_RACE
    }

    /** The first of the run of empty weeks that ends just before today, or null if there is no unanswered missed week. */
    private fun missedWeek(running: RunningPlan, sessions: List<CompletedSession>, today: Long): PlanWeek? {
        val start = running.plan.request.startEpochDay
        val answered = running.missedAnsweredThrough
        return running.plan.weeks
            .filter { it.sunday < today && !it.skipped }
            // a partly first week is not a "whole week"
            .takeLastWhile { it.workouts.isNotEmpty() && it.monday >= start && matches(it, sessions).isEmpty() }
            .firstOrNull { answered == null || it.monday > answered }
    }

    fun today(running: RunningPlan, rowed: List<CompletedSession>, today: Long, ftpNowW: Int? = null): PlanToday {
        val sessions = withCarried(running, rowed)
        val request = running.plan.request
        val weeks = running.plan.weeks
        val total = weeks.size
        val race = request.race
        if (race != null) {
            if (today == race.epochDay) return PlanToday.RaceDay(race)
            if (today > race.epochDay) return PlanToday.Completed(summary(running, sessions, ftpNowW))
        }
        val current = weeks.lastOrNull { it.monday <= today } ?: weeks.first()
        running.pausedSince?.let { return PlanToday.Paused(it, current.number, total) }
        missedWeek(running, sessions, today)?.let { return PlanToday.WeekMissed(it.number, total) }
        val view = weekView(running, current, sessions, today)
        if (race == null && current.number == total && (today > current.sunday || (today >= current.monday && view.left == 0))) {
            return PlanToday.Completed(summary(running, sessions, ftpNowW))
        }

        val doneToday = sessions.any { it.completed && it.workoutId != null && it.epochDay == today }
        if (request.fixedDays.isEmpty()) {
            val open = view.items.filter { it.status == PlanStatus.OPEN }.map { it.workout }
            val hardYesterday = view.items.any { it.status == PlanStatus.DONE && it.workout.stimulus.hard && it.day == today - 1 }
            val suggested = (if (hardYesterday) open.firstOrNull { !it.stimulus.hard } else null) ?: open.firstOrNull()
            val next = suggested ?: nextAfter(running, current, sessions, today)?.workout
            return PlanToday.Flexible(current.number, total, next, view.left, doneToday, view.done, view.total)
        }
        val due = view.items.firstOrNull { it.status == PlanStatus.OPEN && it.day == today }
        if (due != null) {
            val spells = view.items.filter { isSpell(it.workout) && it.day == today }
            return if (isSpell(due.workout) && spells.size > 1) {
                PlanToday.TrainingDay(
                    current.number, total, due.workout, due.movedFrom, view.done, view.total,
                    block = spells.count { it.status == PlanStatus.DONE } + 1, blocks = spells.size,
                )
            } else {
                PlanToday.TrainingDay(current.number, total, due.workout, due.movedFrom, view.done, view.total)
            }
        }
        val next = view.items.filter { it.status == PlanStatus.OPEN }.minByOrNull { it.day!! }
            ?.let { UpcomingWorkout(it.workout, it.day) }
            ?: nextAfter(running, current, sessions, today)
        return PlanToday.RestDay(current.number, total, next, doneToday, view.done, view.total)
    }

    private fun nextAfter(running: RunningPlan, current: PlanWeek, sessions: List<CompletedSession>, today: Long): UpcomingWorkout? =
        running.plan.weeks.asSequence().filter { it.number > current.number && !it.skipped }
            .flatMap { weekView(running, it, sessions, today).items }
            .firstOrNull { it.status == PlanStatus.OPEN }
            ?.let { UpcomingWorkout(it.workout, it.day) }

    fun pause(running: RunningPlan, today: Long): RunningPlan =
        if (running.pausedSince != null) running else running.copy(pausedSince = today)

    /**
     * Ends a pause (decision T8). Without a race everything from the week of the pause on shifts by the number of calendar weeks the pause spans.
     * With a race the dates stay: weeks that fell entirely in the pause are skipped and the taper stays. After a pause of more than a week
     * the week in which the user continues is lighter.
     */
    fun resume(running: RunningPlan, rowed: List<CompletedSession>, today: Long): RunningPlan {
        val sessions = withCarried(running, rowed)
        val since = running.pausedSince ?: return running
        require(today >= since) { "A pause cannot end before it starts" }
        val pauseMonday = mondayOf(since)
        val resumeMonday = mondayOf(today)
        val weeks = if (running.plan.request.race != null) {
            running.plan.weeks.map {
                if (it.kind != WeekKind.TAPER && it.monday > pauseMonday && it.monday < resumeMonday) it.copy(skipped = true) else it
            }
        } else {
            var shift = resumeMonday - pauseMonday
            val interrupted = running.plan.weeks.firstOrNull { it.monday == pauseMonday }
            val finished = interrupted != null && matches(interrupted, sessions).size == interrupted.workouts.size
            // a finished week stays where it is, so the next one can start in the week the user returns
            if (finished && shift > 0) shift -= 7
            running.plan.weeks.map { week ->
                when {
                    shift == 0L || week.monday < pauseMonday || (finished && week.monday == pauseMonday) -> week
                    // keep the calendar weeks in which something was already rowed
                    matches(week, sessions).isNotEmpty() -> week.copy(mondays = week.mondays + (week.monday + shift))
                    else -> week.copy(mondays = week.mondays.dropLast(1) + (week.monday + shift))
                }
            }
        }
        // an uploaded schedule keeps the trainings it was made with: nothing of ours replaces them
        val lighter = today - since > 7 && !running.plan.request.uploaded
        val target = weeks.firstOrNull { !it.skipped && it.sunday >= today }
        return running.copy(
            plan = running.plan.copy(weeks = weeks.map { if (lighter && it === target) lighten(it, sessions) else it }),
            pausedSince = null,
            // what was missed before or during the pause is not asked about again
            missedAnsweredThrough = resumeMonday - 7,
        )
    }

    /**
     * "Continue where I was" after a missed week: the missed week (the first of them) and all later weeks move to this week, which is lighter.
     * A race date does not move, so then only this week gets lighter.
     */
    fun continueWhereLeft(running: RunningPlan, rowed: List<CompletedSession>, today: Long): RunningPlan {
        val sessions = withCarried(running, rowed)
        val missed = missedWeek(running, sessions, today) ?: return running
        val monday = mondayOf(today)
        val weeks = if (running.plan.request.race == null) {
            val delta = monday - missed.monday
            running.plan.weeks.map {
                if (it.number < missed.number) {
                    it
                } else {
                    val moved = it.copy(mondays = it.mondays.dropLast(1) + (it.monday + delta))
                    if (it.number == missed.number && !running.plan.request.uploaded) lighten(moved, sessions) else moved
                }
            }
        } else {
            running.plan.weeks.map { if (it.monday == monday && !running.plan.request.uploaded) lighten(it, sessions) else it }
        }
        return running.copy(plan = running.plan.copy(weeks = weeks), missedAnsweredThrough = monday - 7)
    }

    /** "Let the plan run on": nothing changes, the question is not asked again for these weeks. */
    fun runOn(running: RunningPlan, today: Long): RunningPlan = running.copy(missedAnsweredThrough = mondayOf(today) - 7)

    /** Replaces the not yet rowed workouts of a build week by easier ones; a light or taper week is already easy. */
    private fun lighten(week: PlanWeek, sessions: List<CompletedSession>): PlanWeek {
        if (week.kind != WeekKind.BUILD) return week
        val done = matches(week, sessions)
        val easy = catalog.filter { !it.stimulus.hard && it.difficulty == 1 && !it.timeTrial }.sortedWith(compareBy({ it.load }, { it.id }))
        val workouts = week.workouts.toMutableList()
        for ((i, w) in week.workouts.withIndex()) {
            if (w.key in done) continue
            val spell = WorkoutLibrary.longSpellMinutesOf(w.workoutId)
            if (spell != null) {
                val shorter = WorkoutLibrary.longSpellMinutes.lastOrNull { it <= spell * LIGHTEN_FACTOR } ?: WorkoutLibrary.longSpellMinutes.first()
                if (shorter < spell) {
                    workouts[i] = w.copy(workoutId = WorkoutLibrary.longSpellId(shorter), load = w.load * shorter / spell)
                }
                continue
            }
            val original = catalog.firstOrNull { it.id == w.workoutId }
            val free = easy.filter { candidate -> workouts.count { it.workoutId == candidate.id } < PlanRules.MAX_SAME_EASY_PER_WEEK }
            // never longer than the workout it replaces
            val fitting = free.filter { original == null || it.durationSec <= original.durationSec }.ifEmpty { free }
            val pick = fitting.lastOrNull { it.load <= w.load * LIGHTEN_FACTOR } ?: fitting.firstOrNull() ?: continue
            if (pick.load < w.load) workouts[i] = w.copy(workoutId = pick.id, stimulus = pick.stimulus, load = pick.load)
        }
        return week.copy(kind = WeekKind.LIGHT, workouts = workouts)
    }

    /**
     * After a change a new workout may repeat one that was already rowed this week too often; it becomes a similar easy one.
     * The first [fixed] workouts stay.
     */
    private fun withoutRepeats(workouts: List<PlannedWorkout>, fixed: Int, maxMinutes: Int): List<PlannedWorkout> {
        val result = workouts.toMutableList()
        val easy = catalog.filter { !it.stimulus.hard && it.difficulty == 1 && !it.timeTrial && it.fits(maxMinutes) }
        for (i in fixed until result.size) {
            val w = result[i]
            val limit = if (w.stimulus.hard) 1 else PlanRules.MAX_SAME_EASY_PER_WEEK
            if (result.take(i).count { it.workoutId == w.workoutId } < limit) continue
            val pick = easy.filter { c -> result.count { it.workoutId == c.id } < 1 }.minByOrNull { kotlin.math.abs(it.load - w.load) } ?: continue
            result[i] = w.copy(workoutId = pick.id, stimulus = pick.stimulus, load = pick.load)
        }
        return result
    }

    /**
     * Changed days, number of workouts or maximum duration (decision T9): what is done stays, everything not yet rowed is planned anew.
     * Goal, length, race, level and start date stay the same; for those the user starts a new plan.
     */
    fun change(
        running: RunningPlan, perWeek: Int, fixedDays: List<Int>, maxMinutes: Int, sessions: List<CompletedSession>, today: Long,
        longDay: Int? = running.plan.request.longDay, longDayMinutes: Int = running.plan.request.longDayMinutes,
    ): RunningPlan = replan(
        running.also { require(!it.plan.request.uploaded) { "An uploaded schedule is not planned again" } },
        running.plan.request.copy(perWeek = perWeek, fixedDays = fixedDays.sorted(), maxMinutes = maxMinutes, longDay = longDay, longDayMinutes = longDayMinutes),
        sessions, today,
    )

    /** The race moved (to a reserve date, say): the weeks that passed stay, the rest is planned towards the new date. */
    fun moveRace(running: RunningPlan, raceDay: Long, sessions: List<CompletedSession>, today: Long): RunningPlan {
        val request = running.plan.request
        require(!request.uploaded) { "An uploaded schedule is not planned again" }
        val race = requireNotNull(request.race) { "Only a race can move" }
        require(raceDay >= today) { "A race cannot move into the past" }
        return replan(running, request.copy(race = race.copy(epochDay = raceDay)), sessions, today)
    }

    private fun replan(running: RunningPlan, request: PlanRequest, sessions: List<CompletedSession>, today: Long): RunningPlan {
        val fresh = PlanGenerator(catalog).generate(request)
        val revision = running.revision + 1
        val byNumber = running.plan.weeks.associateBy { it.number }
        val weeks = fresh.weeks.map { new ->
            val old = byNumber[new.number]
            val keyed = new.workouts.map { it.copy(key = "r$revision-${it.key}") }
            if (old == null) return@map new.copy(workouts = keyed)
            if (old.sunday < today) return@map old
            val done = matches(old, sessions)
            val kept = old.workouts.filter { it.key in done }
            val rest = keyed.toMutableList()
            // what was already rowed takes the place of the same new workout, else of the least important one
            for (w in kept) {
                if (rest.isEmpty()) break
                val same = rest.indexOfFirst { it.workoutId == w.workoutId }
                val least = rest.indexOfLast { r -> r.importance.ordinal == rest.maxOf { it.importance.ordinal } }
                rest.removeAt(if (same >= 0) same else least)
            }
            val week = old.copy(kind = new.kind, workouts = withoutRepeats(kept + rest, kept.size, request.maxMinutes))
            if (old.kind == WeekKind.LIGHT && new.kind == WeekKind.BUILD) lighten(week, sessions) else week
        }
        // weeks that already passed stay even when the race moved to before them
        val gone = running.plan.weeks.filter { it.number > fresh.weeks.size && it.sunday < today }
        return running.copy(plan = TrainingPlan(request, weeks + gone), revision = revision)
    }

    /** The keys of the planned workouts that are done, whether rowed here or reported by the phone that ran the plan before. */
    fun doneKeys(running: RunningPlan, rowed: List<CompletedSession>): Set<String> {
        val sessions = withCarried(running, rowed)
        return running.plan.weeks.flatMapTo(LinkedHashSet()) { matches(it, sessions).keys }
    }

    fun summary(running: RunningPlan, rowed: List<CompletedSession>, ftpEndW: Int? = null): PlanSummary {
        val sessions = withCarried(running, rowed)
        val weeks = running.plan.weeks
        val done = weeks.map { matches(it, sessions) }
        val load = weeks.mapIndexed { i, w ->
            WeekLoad(w.number, w.kind, w.load, w.workouts.filter { it.key in done[i] }.sumOf { it.load })
        }
        return PlanSummary(
            goal = running.plan.request.goal,
            weeks = weeks.size,
            firstDay = running.plan.request.startEpochDay,
            lastDay = running.plan.request.race?.epochDay ?: weeks.last().sunday,
            done = done.sumOf { it.size },
            planned = weeks.filterIndexed { i, w -> !w.skipped || done[i].isNotEmpty() }.sumOf { it.workouts.size },
            totalSec = done.sumOf { m -> m.values.sumOf { it.durationSec } },
            ftpStartW = running.ftpAtStartW,
            ftpEndW = ftpEndW,
            strongestWeek = load.filter { it.doneLoad > 0 }.maxByOrNull { it.doneLoad }?.number,
            load = load,
        )
    }

    private companion object {
        /** A workout of a lightened week has at most this fraction of the original load, if the library allows it. Our own assumption. */
        const val LIGHTEN_FACTOR = 0.75
    }
}
