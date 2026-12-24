package nl.ergobuddy.core.plan

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.FtpEstimator
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/** Whether there are enough weeks to prepare for a long-distance race. The app warns, it never compresses the steps. */
enum class LongRaceReadiness {
    GOOD,

    /** The plan is shortened and may not reach the longest long day. */
    SHORTENED,
    TOO_SHORT,

    /** Someone who hardly rows: take more weeks or a shorter race. */
    TOO_SHORT_FOR_A_BEGINNER;

    companion object {
        fun of(weeks: Int, level: Level): LongRaceReadiness = when {
            level == Level.HARDLY && weeks < PlanRules.LONG_RACE_WEEKS_BEGINNER -> TOO_SHORT_FOR_A_BEGINNER
            weeks >= PlanRules.LONG_RACE_WEEKS_GOOD -> GOOD
            weeks >= PlanRules.LONG_RACE_WEEKS_SHORTENED -> SHORTENED
            else -> TOO_SHORT
        }
    }
}

/**
 * The plan for a long-distance race: one long day a week with two spells of rowing (two separate workouts, the same weekday), one heavy session of
 * low-rate rowing, and easy sessions for the other days. The rower chooses the days and the long day; the rules adapt to that choice. The long day
 * has its own build-up: the weekly load limit and the longest session of the request do not apply to it. The last part counts back from the race in
 * days. Used by [PlanGenerator] when the request has a long day.
 */
internal class LongRacePlanner(private val catalog: List<PlanWorkout>) {

    fun generate(request: PlanRequest): TrainingPlan {
        val race = request.race!!
        val longDay = request.longDay!!
        var first = mondayOf(request.startEpochDay)
        if (request.fixedDays.none { it >= weekdayOf(request.startEpochDay) } && mondayOf(race.epochDay) != first) first += 7
        val count = maxOf(1, ((mondayOf(race.epochDay) - first) / 7).toInt() + 1)
        val kinds = kinds(count)

        fun daysBefore(monday: Long, weekday: Int) = race.epochDay - (monday + weekday - 1)
        fun trains(monday: Long, weekday: Int) =
            monday + weekday - 1 >= request.startEpochDay && daysBefore(monday, weekday) > PlanRules.NO_SESSION_DAYS_BEFORE_RACE

        val long = longDayMinutes(request, first, kinds)
        // the heavy day keeps as far from the long day as the chosen days allow, and is never next to it
        val heavyDay = request.fixedDays.filter { distance(it, longDay) > 1 }.maxWithOrNull(compareBy({ distance(it, longDay) }, { it }))
        // the one short session of the last days: on the long day if it falls there, else as late as possible
        val lastDays = (0 until count).flatMap { i -> request.fixedDays.map { i to it } }
            .filter { (i, d) -> trains(first + 7L * i, d) && daysBefore(first + 7L * i, d) <= PlanRules.ONE_EASY_DAYS_BEFORE_RACE }
        val lastEasy = lastDays.lastOrNull { it.second == longDay } ?: lastDays.maxByOrNull { (i, d) -> i * 7 + d }

        var easyTurn = 0
        val weeks = (0 until count).map { i ->
            val number = i + 1
            val monday = first + 7L * i
            val kind = kinds[i]
            val tired = kind == WeekKind.BUILD && (count - number) in PlanRules.TIRED_WEEKS_LEFT

            val days = request.fixedDays.filter { it != longDay }.sorted().toMutableList()
            // no easy day next to the long day: in the tired weeks one moves there
            if (tired && days.none { distance(it, longDay) == 1 }) {
                val next = if (longDay < 7) longDay + 1 else longDay - 1
                days.firstOrNull { it != heavyDay }?.let { days[days.indexOf(it)] = next }
            }

            val workouts = ArrayList<PlannedWorkout>()
            fun add(id: String, weekday: Int, importance: Importance, stimulus: Stimulus) {
                val load = PlanLoad.of(WorkoutLibrary.byId(id)!!, FtpEstimator.MIN_W)
                workouts += PlannedWorkout("w$number-${workouts.size + 1}", id, weekday, importance, stimulus, load)
            }
            fun addEasy(minutes: IntRange, weekday: Int) {
                easy(request, minutes, easyTurn++)?.let { add(it.id, weekday, Importance.EASY, it.stimulus) }
            }
            for (day in (days + longDay).sorted()) {
                if (!trains(monday, day)) continue
                val before = daysBefore(monday, day)
                when {
                    before <= PlanRules.ONE_EASY_DAYS_BEFORE_RACE -> if (lastEasy == i to day) addEasy(PlanRules.EASY_LAST_MINUTES, day)
                    day == longDay -> repeat(2) { add(WorkoutLibrary.longSpellId(long.getValue(i)), day, Importance.KEY, Stimulus.ENDURANCE) }
                    day == heavyDay && before > PlanRules.NO_STRENGTH_DAYS_BEFORE_RACE ->
                        add(strength(request, number, kind), day, Importance.NORMAL, Stimulus.THRESHOLD)
                    else -> {
                        val nextToLongDay = distance(day, longDay) == 1
                        val minutes = when {
                            tired && nextToLongDay -> PlanRules.EASY_TIRED_MINUTES
                            kind == WeekKind.LIGHT -> PlanRules.EASY_LIGHT_MINUTES
                            kind == WeekKind.TAPER -> PlanRules.EASY_TAPER_MINUTES
                            nextToLongDay -> PlanRules.EASY_NEXT_TO_LONG_MINUTES
                            else -> PlanRules.EASY_BUILD_MINUTES
                        }
                        addEasy(minutes, day)
                    }
                }
            }
            PlanWeek(number, listOf(monday), kind, workouts)
        }
        return TrainingPlan(request, weeks)
    }

    /** Days between two weekdays, around the week. */
    private fun distance(a: Int, b: Int): Int = minOf((a - b + 7) % 7, (b - a + 7) % 7)

    /** Every fourth week lighter; the two weeks before race week and race week taper. A lighter week never touches the taper. */
    private fun kinds(count: Int): List<WeekKind> {
        val kinds = MutableList(count) { i -> if ((i + 1) % PlanRules.LIGHT_EVERY == 0) WeekKind.LIGHT else WeekKind.BUILD }
        val taperFrom = maxOf(0, count - 1 - PlanRules.LONG_DAY_TAPER_MINUTES.size)
        val before = taperFrom - 1
        if (before >= 1 && kinds[before] == WeekKind.LIGHT) {
            kinds[before] = WeekKind.BUILD
            kinds[before - 1] = WeekKind.LIGHT
        }
        for (i in taperFrom until count) kinds[i] = WeekKind.TAPER
        return kinds
    }

    /** Rowing minutes of one spell of the long day, per week index (every week with a long day that is not within the last days). */
    private fun longDayMinutes(request: PlanRequest, first: Long, kinds: List<WeekKind>): Map<Int, Int> {
        val race = request.race!!
        val ladder = PlanRules.LONG_DAY_MINUTES
        fun date(i: Int) = first + 7L * i + request.longDay!! - 1
        val minutes = HashMap<Int, Int>()
        var builds = 0
        var last = ladder.first()
        for ((i, kind) in kinds.withIndex()) {
            minutes[i] = when (kind) {
                WeekKind.LIGHT -> spell(last * PlanRules.LONG_DAY_LIGHT)
                // the taper keeps the last build length until the rules of the last long days below say otherwise
                WeekKind.TAPER -> last
                WeekKind.BUILD -> {
                    if (date(i) >= request.startEpochDay) last = minOf(ladder[minOf(builds++, ladder.lastIndex)], request.longDayMinutes)
                    last
                }
            }.coerceAtMost(request.longDayMinutes)
        }
        val real = kinds.indices.filter { date(it) >= request.startEpochDay && race.epochDay - date(it) > PlanRules.ONE_EASY_DAYS_BEFORE_RACE }
        val peak = real.maxOfOrNull { minutes.getValue(it) } ?: return minutes
        fun taper(i: Int, step: Int) {
            val share = spell((peak * PlanRules.LONG_DAY_TAPER_SHARE[step] / 5).toInt() * 5.0) // rounded down: never above the share
            minutes[i] = minOf(minutes.getValue(i), PlanRules.LONG_DAY_TAPER_MINUTES[step], share)
        }
        val end = real.last()
        if (race.epochDay - date(end) > PlanRules.LONG_LAST_SHORT_DAYS) {
            taper(end, 0)
        } else {
            taper(end, 1)
            real.dropLast(1).lastOrNull()?.let { taper(it, 0) }
        }
        return minutes
    }

    /** The nearest length there is a spell workout for. */
    private fun spell(minutes: Double): Int = WorkoutLibrary.longSpellMinutes.minBy { kotlin.math.abs(it - roundHalfUpInt(minutes)) }

    private fun strength(request: PlanRequest, number: Int, kind: WeekKind): String {
        val block = minOf((number - 1) / PlanRules.STRENGTH_STEP_WEEKS, WorkoutLibrary.strengthWorkouts.lastIndex)
        val step = when (kind) {
            WeekKind.BUILD -> block
            WeekKind.LIGHT -> maxOf(0, block - 1)
            WeekKind.TAPER -> 0
        }
        val fits = WorkoutLibrary.strengthWorkouts.take(step + 1).lastOrNull { it.totalDurationSec <= request.maxMinutes * 60 }
        return (fits ?: WorkoutLibrary.strengthWorkouts.first()).id
    }

    /** An easy workout of about [minutes], at most the longest session of the request; they take turns. */
    private fun easy(request: PlanRequest, minutes: IntRange, turn: Int): PlanWorkout? {
        val max = minOf(minutes.last, request.maxMinutes) * 60
        val all = catalog.filter {
            !it.stimulus.hard && !it.timeTrial && !it.distance && it.durationSec <= max && reallyEasy(it.id) && it.minLevel <= request.level
        }.sortedWith(compareBy({ it.durationSec }, { it.id }))
        val inRange = all.filter { it.durationSec >= minutes.first * 60 }.ifEmpty { all.takeLast(3) }
        return if (inRange.isEmpty()) null else inRange[turn % inRange.size]
    }

    private fun reallyEasy(id: String): Boolean =
        WorkoutLibrary.byId(id)!!.blocks.all { PlanLoad.intensity(it) <= PlanRules.EASY_MAX_INTENSITY }
}
