package nl.ergobuddy.core.plan

import nl.ergobuddy.core.profile.weekIndexOf
import kotlin.math.abs
import kotlin.math.roundToInt

/** The Monday (epoch day) of the week that contains [epochDay]. */
fun mondayOf(epochDay: Long): Long = weekIndexOf(epochDay) * 7 - 3 // 1970-01-01 (epoch day 0) was a Thursday

/** Weekday 1 = Monday .. 7 = Sunday of an epoch day. */
fun weekdayOf(epochDay: Long): Int = (epochDay - mondayOf(epochDay)).toInt() + 1

/** The numbers of the build-up. Each is either taken from literature (with the source) or our own assumption. */
object PlanRules {
    /**
     * Largest allowed load increase of a build week over the previous build week. Our own assumption: the popular "10 percent rule" has little
     * support (Buist et al., Am J Sports Med 2008;36:33-39, no effect in novice runners), and an acute:chronic workload ratio up to about 1.3
     * is described as low risk (Gabbett, Br J Sports Med 2016;50:273-280, team sports). 15 percent stays below that and still leaves room for
     * a whole-workout step (the library only has whole workouts).
     */
    const val MAX_WEEKLY_INCREASE = 0.15

    /** Every this many weeks a lighter week (common practice: three weeks building, one lighter). */
    const val LIGHT_EVERY = 4

    /** A lighter week aims at, and never exceeds, these fractions of the previous build week. Our own assumption. */
    const val LIGHT_TARGET = 0.65
    const val LIGHT_MAX = 0.80

    /** The same for the week(s) before a race; cutting volume by 40-60 percent is supported by Bosquet et al., Med Sci Sports Exerc 2007;39:1358-1365. */
    const val TAPER_TARGET = 0.50
    const val TAPER_MAX = 0.60

    /**
     * At small volumes a percentage is smaller than the step between two workouts, so this many load points are always allowed. Our own assumption.
     */
    const val MIN_ALLOWED_STEP = 12

    /** The most load a build week may have after a build week of [previous]. */
    fun maxBuildLoad(previous: Int): Int = maxOf((previous * (1.0 + MAX_WEEKLY_INCREASE)).toInt(), previous + MIN_ALLOWED_STEP)

    /** A build week should not fall below this fraction of the previous one through swapping workouts for variety. Our own assumption. */
    const val BUILD_FLOOR = 0.95

    /** No hard workout closer to the race than this many days. Our own assumption. */
    const val NO_HARD_DAYS_BEFORE_RACE = 2

    /** A race on Monday..Wednesday makes the week before it a taper week too. */
    const val EARLY_RACE_WEEKDAY = 3

    /**
     * The most hard workouts in a week. A guide, not a law: endurance athletes commonly train roughly 80 percent easy and 20 percent hard
     * (Seiler, Int J Sports Physiol Perform 2010;5:276-291). Warm-ups, rests and cool-downs included, two hard workouts stay near that.
     */
    fun maxHardPerWeek(perWeek: Int): Int = if (perWeek <= 2) 1 else 2

    /** The hard workout of a lighter week is at most this much heavier than the lightest one that would do. Our own assumption. */
    const val LIGHT_HARD_SPREAD = 15

    /** Someone who hardly trains gets no threshold work above [GENTLE_INTENSITY] in this many weeks. */
    const val BEGINNER_NO_THRESHOLD_WEEKS = 8

    /**
     * From this session limit on, every build week has one longer easy session of at least [LONG_EASY_SHARE] of the limit, if the library has one
     * for the level and week.
     */
    const val LONG_EASY_FROM_MINUTES = 40
    const val LONG_EASY_SHARE = 0.80

    /**
     * The length of a session grows with the level (our own assumption). Someone who hardly trains rows at most [BEGINNER_START_MINUTES] in the
     * first [SHORT_WEEKS] weeks and after that at most [BEGINNER_STEP_MINUTES] longer than the longest session so far in each build week;
     * someone who trains once or twice a week at most [OCCASIONAL_START_MINUTES] in those first weeks.
     */
    const val SHORT_WEEKS = 2
    const val BEGINNER_START_MINUTES = 30
    const val BEGINNER_STEP_MINUTES = 10
    const val OCCASIONAL_START_MINUTES = 45

    /** The first week with a longer easy session. */
    fun longEasyFromWeek(level: Level): Int = if (level == Level.THREE_OR_MORE) 1 else SHORT_WEEKS + 1

    /** The same sprint workout once per this many weeks of a plan, and at least twice, when there is another one. */
    const val WEEKS_PER_SAME_SPRINT = 4

    /** The same workout at most this often in a week; a hard one only once. */
    const val MAX_SAME_EASY_PER_WEEK = 2

    /** A beginner's first weeks: only gentle tempo (at most [GENTLE_INTENSITY] and [BEGINNER_MAX_HARD_WORK_SEC]), else easy rowing. */
    const val BEGINNER_GENTLE_WEEKS = 2
    const val BEGINNER_MAX_HARD_WORK_SEC = 16 * 60

    /**
     * Work intensity (fraction of FTP) that counts as at or near race pace for a race of [distanceM]. Our own assumption, advice with little evidence:
     * the longer the race, the lower the share of FTP that can be held. Up to and including a distance in the table below; the last row is open ended.
     */
    fun racePace(distanceM: Int): ClosedFloatingPointRange<Double> = when {
        distanceM <= SHORT_RACE_M -> 1.20..1.80
        distanceM < LONG_RACE_M -> 1.05..1.30
        distanceM < 7_500 -> 0.95..1.05
        distanceM < ENDURANCE_RACE_M -> 0.88..0.98
        distanceM < 30_000 -> 0.80..0.90
        distanceM <= 60_000 -> 0.70..0.80
        else -> 0.60..0.70
    }

    /** From this distance on the race pace is endurance work: it steers the longer easy session instead of the first hard one. */
    const val ENDURANCE_RACE_M = 15_000

    /** The distance the goal "2000 m faster" closes with as a time trial. */
    const val TRIAL_DISTANCE_M = 2000

    /** Where between the lightest (0) and heaviest (1) possible week a level starts. Our own assumption. */
    fun startFraction(level: Level): Double = when (level) {
        Level.HARDLY -> 0.10
        Level.ONCE_OR_TWICE -> 0.35
        Level.THREE_OR_MORE -> 0.60
    }

    /** Aimed load increase per build week. Our own assumption; always below [MAX_WEEKLY_INCREASE]. */
    fun weeklyRate(level: Level): Double = when (level) {
        Level.HARDLY -> 0.05
        Level.ONCE_OR_TWICE -> 0.07
        Level.THREE_OR_MORE -> 0.08
    }

    /** Workouts within this many load points of the best fit take turns, for variety. */
    const val VARIETY_TOLERANCE = 8

    /** "Gentle tempo" for weight and health: no harder than this fraction of FTP. */
    const val GENTLE_INTENSITY = 0.90

    /** A race up to this distance trains speed, from [LONG_RACE_M] on it trains the threshold. */
    const val SHORT_RACE_M = 1000
    const val LONG_RACE_M = 4000

    // ---- the plan for a long-distance race with a long day (LongRacePlanner). Advice with little evidence: our own assumptions.

    /** Rowing minutes of each of the two spells of the long day, per build week from the start. The last value holds for every later build week. */
    val LONG_DAY_MINUTES = listOf(25, 25, 30, 35, 40, 45, 50, 55, 60)

    /** A lighter week has a long day of about this share of the last build week. */
    const val LONG_DAY_LIGHT = 0.65

    // The end of the long-distance plan counts back from the race in days, so that it works for a race on any weekday.

    /**
     * Rowing minutes of each spell of the last two long days. The last one gets the first value, or the second when it falls within
     * [LONG_LAST_SHORT_DAYS] days of the race (then the one before it gets the first). Never above the share of the longest long day.
     */
    val LONG_DAY_TAPER_MINUTES = listOf(45, 30)
    val LONG_DAY_TAPER_SHARE = listOf(0.75, 0.50)
    const val LONG_LAST_SHORT_DAYS = 7

    /** No session at all this close to the race. */
    const val NO_SESSION_DAYS_BEFORE_RACE = 2

    /** Within this many days of the race there is one short easy session at most, in place of anything else. */
    const val ONE_EASY_DAYS_BEFORE_RACE = 4
    val EASY_LAST_MINUTES = 25..30

    /** The heavy session steps up once per this many weeks. */
    const val STRENGTH_STEP_WEEKS = 4

    /** No heavy session this close to the race. */
    const val NO_STRENGTH_DAYS_BEFORE_RACE = 10

    /**
     * The easy session (minutes) of a build week: next to the long day (the day before or after it) and elsewhere; of a taper week; of a lighter
     * week, which is short wherever it falls; and the full easy session next to the long day in the weeks of [TIRED_WEEKS_LEFT].
     */
    val EASY_NEXT_TO_LONG_MINUTES = 40..45
    val EASY_BUILD_MINUTES = 45..60
    val EASY_TAPER_MINUTES = 30..45
    val EASY_LIGHT_MINUTES = 25..30
    val EASY_TIRED_MINUTES = 55..60

    /** No block of an easy session of this plan is harder than this fraction of FTP. */
    const val EASY_MAX_INTENSITY = 0.75

    /** Build weeks this many weeks before race week have a full easy session next to the long day, to learn to row tired. */
    val TIRED_WEEKS_LEFT = listOf(7, 5)

    /** Race effort in turns is this much lower than rowing the whole distance alone. */
    const val TURNS_EFFORT_DROP = 0.05

    /** The effort on race day as fractions of FTP. */
    fun raceEffort(race: Race): ClosedFloatingPointRange<Double> {
        val pace = racePace(race.distanceM)
        if (race.turns == null) return pace
        fun down(x: Double) = ((x - TURNS_EFFORT_DROP) * 100).roundToInt() / 100.0
        return down(pace.start)..down(pace.endInclusive)
    }

    /** The speed of a single wherry with a crew of two swapping, to guess how long a long race takes. Our own assumption. */
    const val WHERRY_KMH = 7.0

    /** A race longer than this gets the long-distance plan with a long day (a marathon does not). */
    const val LONG_PLAN_OVER_M = 42_195

    /** Weeks a long-distance plan needs: from [GOOD] on the full build-up fits, below [SHORTENED] it is too short. */
    const val LONG_RACE_WEEKS_GOOD = 16
    const val LONG_RACE_WEEKS_SHORTENED = 12

    /** Someone who hardly rows should take this long. */
    const val LONG_RACE_WEEKS_BEGINNER = 24
}

private data class Slot(val stimulus: Stimulus, val importance: Importance, val long: Boolean = false)

private class Pick(val slot: Slot, var workout: PlanWorkout)

/** A block of 85 to 95 percent averages 0.9000000000000001. */
private const val INTENSITY_ROUNDING = 1e-9

/** Whether [workout] may stand at [index] next to the other workouts of the week. */
private fun allowed(picks: List<Pick>, index: Int, workout: PlanWorkout): Boolean {
    val same = picks.indices.count { it != index && picks[it].workout.id == workout.id }
    return same < if (workout.stimulus.hard) 1 else PlanRules.MAX_SAME_EASY_PER_WEEK
}

/**
 * Makes a plan out of the answers of the wizard. Deterministic: the same request and catalog give the same plan. No clock is read.
 *
 * The weeks are calendar weeks (Monday to Sunday). Week 1 is the week of the start date; if the start date is not a Monday, week 1 only holds what
 * fits in the remaining days (if none of the fixed days is left, week 1 is the next week).
 */
class PlanGenerator(private val catalog: List<PlanWorkout> = PlanCatalog.standard) {

    fun generate(request: PlanRequest): TrainingPlan {
        if (request.longDay != null) return LongRacePlanner(catalog).generate(request)
        val firstMonday = firstMonday(request)
        val count = weekCount(request)
        val kinds = weekKinds(request, count)
        val hardDays = hardDays(request.fixedDays)

        val weeks = ArrayList<PlanWeek>()
        var baseline: List<Pick>? = null // the last build week, full size
        var builds = 0
        var lastWeek: List<Pick>? = null
        var longestSec = 0
        val sprintUse = HashMap<String, Int>()
        val opening = forWeek(request, 1, true, 0, count, sprintUse)
        for (i in 0 until count) {
            val number = i + 1
            val monday = firstMonday + 7L * i
            val kind = kinds[i]
            // A plan that starts with a taper (short lead time) measures it against an ordinary first week.
            val week = forWeek(request, number, kind == WeekKind.BUILD, longestSec, count, sprintUse)
            val reference = baseline ?: opening.buildWeek(request, 1, 0, null, null, hardDays, opening)
            val picks = when (kind) {
                WeekKind.BUILD -> week.buildWeek(request, number, builds++, baseline, lastWeek, hardDays, opening).also { baseline = it }
                WeekKind.LIGHT -> {
                    val trial = if (request.goal == PlanGoal.FASTER_2K && number == count) closingTrial(request) else null
                    week.easedWeek(request, number, reference, hardDays, PlanRules.LIGHT_TARGET, PlanRules.LIGHT_MAX, trial)
                }
                WeekKind.TAPER -> week.easedWeek(request, number, reference, hardDays, PlanRules.TAPER_TARGET, PlanRules.TAPER_MAX)
            }
            lastWeek = picks
            for (pick in picks) {
                if (pick.workout.timeTrial) continue
                longestSec = maxOf(longestSec, pick.workout.reservedSec)
                if (pick.workout.stimulus == Stimulus.SPRINT) sprintUse[pick.workout.id] = (sprintUse[pick.workout.id] ?: 0) + 1
            }
            weeks += PlanWeek(number, listOf(monday), kind, place(request, number, monday, picks, hardDays))
        }
        return TrainingPlan(request, weeks)
    }

    /**
     * The generator for one week: with only the workouts that are short enough for the rower at this point of the plan, and without a sprint
     * workout that came often enough while another one is left.
     */
    private fun forWeek(
        request: PlanRequest, number: Int, build: Boolean, longestSec: Int, weeks: Int, sprintUse: Map<String, Int>,
    ): PlanGenerator {
        val max = request.maxMinutes * 60
        val early = number <= PlanRules.SHORT_WEEKS
        val limit = when (request.level) {
            Level.HARDLY -> {
                val start = PlanRules.BEGINNER_START_MINUTES * 60
                val step = if (build) PlanRules.BEGINNER_STEP_MINUTES * 60 else 0
                if (early) minOf(max, start) else minOf(max, maxOf(longestSec, start) + step)
            }
            Level.ONCE_OR_TWICE -> if (early) minOf(max, PlanRules.OCCASIONAL_START_MINUTES * 60) else max
            Level.THREE_OR_MORE -> max
        }
        val short = catalog.filter { it.timeTrial || it.reservedSec <= limit }
        val often = maxOf(2, weeks / PlanRules.WEEKS_PER_SAME_SPRINT)
        val (spent, fresh) = short.filter { it.stimulus == Stimulus.SPRINT && it.minLevel <= request.level }
            .partition { (sprintUse[it.id] ?: 0) >= often }
        val difficulty = request.level.ordinal + 1 + (number - 1) / PlanRules.LIGHT_EVERY
        // only when one is left that may be planned this week
        return PlanGenerator(if (fresh.any { it.difficulty <= difficulty }) short - spent.toSet() else short)
    }

    private fun firstMonday(request: PlanRequest): Long {
        val monday = mondayOf(request.startEpochDay)
        val start = weekdayOf(request.startEpochDay)
        val fits = request.fixedDays.isEmpty() || request.fixedDays.any { it >= start }
        val race = request.race
        return if (fits || (race != null && mondayOf(race.epochDay) == monday)) monday else monday + 7
    }

    private fun weekKinds(request: PlanRequest, count: Int): List<WeekKind> {
        val kinds = MutableList(count) { i -> if ((i + 1) % PlanRules.LIGHT_EVERY == 0) WeekKind.LIGHT else WeekKind.BUILD }
        val race = request.race ?: return kinds
        val taperFrom = if (count > 1 && weekdayOf(race.epochDay) <= PlanRules.EARLY_RACE_WEEKDAY) count - 2 else count - 1
        // A light week right before the taper moves one week earlier: never two easy blocks in a row, nor four build weeks.
        val before = taperFrom - 1
        if (before >= 1 && kinds[before] == WeekKind.LIGHT) {
            kinds[before] = WeekKind.BUILD
            kinds[before - 1] = WeekKind.LIGHT
        }
        for (i in taperFrom until count) kinds[i] = WeekKind.TAPER
        return kinds
    }

    /**
     * The fixed days that may carry a hard workout: a largest set of the chosen days of which no two are adjacent, Sunday and Monday included.
     * Empty when there are no fixed days.
     */
    private fun hardDays(fixedDays: List<Int>): List<Int> {
        val days = fixedDays.sorted()
        var best = emptyList<Int>()
        for (mask in 1 until (1 shl days.size)) {
            val set = days.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            if (set.size > best.size && set.none { d -> (d % 7 + 1) in set }) best = set
        }
        return best
    }

    private fun mix(request: PlanRequest, number: Int): List<Slot> {
        fun key(s: Stimulus) = Slot(s, Importance.KEY)
        fun normal(s: Stimulus) = Slot(s, Importance.NORMAL)
        val recovery = Slot(Stimulus.RECOVERY, Importance.EASY)
        val e = Stimulus.ENDURANCE
        val t = Stimulus.THRESHOLD
        val i = Stimulus.INTERVAL
        val s = Stimulus.SPRINT
        // intervals and sprints on an endurance base; in the third week of a block the threshold slot is a sprint slot
        val speed = listOf(key(i), key(e), normal(if (number % PlanRules.LIGHT_EVERY == 3) s else t), normal(e), normal(s), recovery)
        val slots = when (request.goal) {
            PlanGoal.FASTER_2K -> speed
            PlanGoal.FITTER -> listOf(key(e), key(e), normal(t), normal(e), normal(i), recovery)
            PlanGoal.RAISE_FTP -> listOf(key(t), key(e), key(t), normal(e), normal(i), recovery)
            PlanGoal.WEIGHT_HEALTH -> listOf(key(e), key(e), normal(e), normal(t), normal(e), recovery)
            PlanGoal.RACE -> when {
                request.race!!.distanceM <= PlanRules.SHORT_RACE_M -> listOf(key(i), key(e), normal(s), normal(e), normal(i), recovery)
                request.race.distanceM >= PlanRules.LONG_RACE_M -> listOf(key(t), key(e), normal(i), normal(e), normal(t), recovery)
                else -> speed
            }
        }
        return slots.take(request.perWeek)
    }

    /** What a goal allows at all. */
    private fun suits(goal: PlanGoal, w: PlanWorkout): Boolean {
        if (w.timeTrial) return false
        if (goal != PlanGoal.WEIGHT_HEALTH) return true
        if (w.hiit || w.stimulus == Stimulus.INTERVAL || w.stimulus == Stimulus.SPRINT) return false
        return !w.stimulus.hard || w.intensity <= PlanRules.GENTLE_INTENSITY + INTENSITY_ROUNDING
    }

    private fun candidates(request: PlanRequest, number: Int, stimulus: Stimulus): List<PlanWorkout> {
        val difficulty = request.level.ordinal + 1 + (number - 1) / PlanRules.LIGHT_EVERY
        val beginning = request.level == Level.HARDLY && number <= PlanRules.BEGINNER_GENTLE_WEEKS && stimulus.hard
        val noThreshold = request.level == Level.HARDLY && number <= PlanRules.BEGINNER_NO_THRESHOLD_WEEKS && stimulus == Stimulus.THRESHOLD
        return catalog
            .filter { it.stimulus == stimulus && it.difficulty <= difficulty && it.fits(request.maxMinutes) && suits(request.goal, it) }
            .filter { request.level >= it.minLevel }
            .filter { !noThreshold || it.intensity <= PlanRules.GENTLE_INTENSITY + INTENSITY_ROUNDING }
            .filter { !beginning || it.intensity <= PlanRules.GENTLE_INTENSITY + INTENSITY_ROUNDING && it.workSec <= PlanRules.BEGINNER_MAX_HARD_WORK_SEC }
            .sortedWith(compareBy({ it.load }, { it.id }))
    }

    private fun easyCandidates(request: PlanRequest, number: Int): List<PlanWorkout> =
        (candidates(request, number, Stimulus.RECOVERY) + candidates(request, number, Stimulus.ENDURANCE))
            .sortedWith(compareBy({ it.load }, { it.id }))
            .also { check(it.isNotEmpty()) { "The catalog has no easy workout of at most ${request.maxMinutes} minutes" } }

    private fun options(request: PlanRequest, number: Int, slot: Slot): List<PlanWorkout> =
        candidates(request, number, slot.stimulus).ifEmpty { easyCandidates(request, number) }

    /** The workouts for the longer easy session: long enough ones, or else the longest there are for this level and week. */
    private fun longEasyOptions(request: PlanRequest, number: Int): List<PlanWorkout> {
        val easy = candidates(request, number, Stimulus.ENDURANCE).ifEmpty { easyCandidates(request, number) }
        val wanted = minOf((request.maxMinutes * 60 * PlanRules.LONG_EASY_SHARE).toInt(), easy.maxOf { it.durationSec })
        return easy.filter { it.durationSec >= wanted }
    }

    /**
     * The workouts per slot of a build week. The order of the restrictions matters: each one falls back to the list before it when nothing is left.
     */
    private fun buildOptions(request: PlanRequest, number: Int, slots: List<Slot>, previous: List<Pick>?): List<List<PlanWorkout>> {
        val weeks = weekCount(request)
        val firstHard = slots.indexOfFirst { it.stimulus.hard }
        val distance = raceDistance(request)
        return slots.mapIndexed { index, slot ->
            var list = if (slot.long) longEasyOptions(request, number) else options(request, number, slot)
            val endurance = distance != null && distance >= PlanRules.ENDURANCE_RACE_M
            if (if (endurance) slot.long else index == firstHard) list = racePaceOnly(request, number, weeks, list)
            // the first week has at most one session at race pace or over race distances
            if (number == 1 && distance != null && slot.stimulus.hard && index != firstHard) {
                list = list.filterNot { it.distance || it.intensity in PlanRules.racePace(distance) }.ifEmpty { list }
            }
            // FTP plans never shorten the threshold work of a slot
            val last = previous?.getOrNull(index)?.workout
            if (request.goal == PlanGoal.RAISE_FTP && slot.stimulus == Stimulus.THRESHOLD && last?.stimulus == Stimulus.THRESHOLD) {
                list = list.filter { it.workSec >= last.workSec }.ifEmpty { list }
            }
            list
        }
    }

    /** The distance the plan works towards, or null. */
    private fun raceDistance(request: PlanRequest): Int? =
        if (request.goal == PlanGoal.FASTER_2K) PlanRules.TRIAL_DISTANCE_M else request.race?.distanceM

    /** From halfway on, a plan towards a distance works at race pace every week, if the library has such a workout that fits. */
    private fun racePaceOnly(request: PlanRequest, number: Int, weeks: Int, list: List<PlanWorkout>): List<PlanWorkout> {
        val distance = raceDistance(request) ?: return list
        if (number * 2 <= weeks) return list
        val pace = PlanRules.racePace(distance)
        return list.filter { it.intensity in pace }.ifEmpty { list }
    }

    private fun weekCount(request: PlanRequest): Int {
        val race = request.race ?: return request.weeks!!
        return maxOf(1, ((mondayOf(race.epochDay) - firstMonday(request)) / 7).toInt() + 1)
    }

    /** The time trial "2000 m faster" ends with, if the library has one that fits. */
    private fun closingTrial(request: PlanRequest): PlanWorkout? = catalog.firstOrNull {
        it.timeTrial && it.trialDistanceM == PlanRules.TRIAL_DISTANCE_M && it.fits(request.maxMinutes)
    }

    /**
     * The slots of week [number] after limiting the number of hard ones. A hard slot without a suitable workout of its own kind takes another hard
     * kind, at most once a week (two sprint sessions are no substitute for two threshold sessions); otherwise it becomes an endurance slot.
     */
    private fun slots(request: PlanRequest, number: Int, hardDays: List<Int>): List<Slot> {
        var maxHard = PlanRules.maxHardPerWeek(request.perWeek)
        if (request.fixedDays.isNotEmpty()) maxHard = minOf(maxHard, hardDays.size)
        // someone who hardly trains has one hard workout a week in the first block
        if (request.level == Level.HARDLY && number <= PlanRules.LIGHT_EVERY) maxHard = minOf(maxHard, 1)
        var hard = 0
        var substituted = false
        val slots = mix(request, number).map { slot ->
            if (!slot.stimulus.hard) return@map slot
            val stimulus = (listOf(slot.stimulus, Stimulus.THRESHOLD, Stimulus.INTERVAL, Stimulus.SPRINT))
                .firstOrNull { candidates(request, number, it).isNotEmpty() }
            val substitute = stimulus != slot.stimulus
            if (hard < maxHard && stimulus != null && !(substitute && substituted)) {
                hard++
                substituted = substituted || substitute
                slot.copy(stimulus = stimulus)
            } else {
                slot.copy(stimulus = Stimulus.ENDURANCE)
            }
        }
        if (request.maxMinutes < PlanRules.LONG_EASY_FROM_MINUTES || number < PlanRules.longEasyFromWeek(request.level)) return slots
        val long = slots.indexOfFirst { it.stimulus == Stimulus.ENDURANCE }
        return slots.mapIndexed { i, slot -> if (i == long) slot.copy(long = true) else slot }
    }

    private fun buildWeek(
        request: PlanRequest, number: Int, builds: Int, previous: List<Pick>?, lastWeek: List<Pick>?, hardDays: List<Int>,
        opening: PlanGenerator,
    ): List<Pick> {
        val slots = slots(request, number, hardDays)
        val options = buildOptions(request, number, slots, previous)
        val min = options.sumOf { it.first().load }
        val max = options.sumOf { it.last().load }
        // The aim is measured against what week 1 could hold, so it grows from the starting point of the level.
        val start = opening.buildOptions(request, 1, opening.slots(request, 1, hardDays), null)
        val startMin = start.sumOf { it.first().load }
        var target = startMin + PlanRules.startFraction(request.level) * (start.sumOf { it.last().load } - startMin)
        repeat(builds) { target *= 1.0 + PlanRules.weeklyRate(request.level) }
        val fraction = if (max == min) 0.0 else ((target - min) / (max - min)).coerceIn(0.0, 1.0)

        // the goals that end in a race over a distance also row distances, every other week
        val distances = (request.goal == PlanGoal.FASTER_2K || request.goal == PlanGoal.RACE) && number % 2 == 0
        val picks = ArrayList<Pick>()
        for ((index, slot) in slots.withIndex()) {
            val free = options[index].filter { allowed(picks, picks.size, it) }
            // nothing left for this slot without repeating too often: an easy workout instead
            val list = free.ifEmpty { easyCandidates(request, number).filter { allowed(picks, picks.size, it) } }
                .ifEmpty { options[index] }
            val aim = options[index].first().load + fraction * (options[index].last().load - options[index].first().load)
            val best = list.minOf { abs(it.load - aim) }
            // week 1 takes the closest fit, so that the level really sets the starting load
            val tolerance = if (number == 1) 0 else PlanRules.VARIETY_TOLERANCE
            var near = list.filter { abs(it.load - aim) <= best + tolerance }
            if (distances && slot.stimulus.hard) near = near.filter { it.distance }.ifEmpty { near }
            // the first week starts with the gentlest hard workouts, unless the rower already trains often
            if (slot.stimulus.hard && number == 1 && request.level != Level.THREE_OR_MORE) near = list.take(1)
            // not twice the same workout in one week; if the closest fit is already in it, a similar one
            val used = picks.map { it.workout.id }
            val fresh = near.filter { it.id !in used }
                .ifEmpty { list.filter { abs(it.load - aim) <= best + PlanRules.VARIETY_TOLERANCE && it.id !in used } }
                .ifEmpty { near }
            picks += Pick(slot, fresh[(number + index) % fresh.size])
        }
        if (previous == null) return picks

        val before = total(previous)
        val cap = PlanRules.maxBuildLoad(before)
        fun free(i: Int, list: List<PlanWorkout>) = list.filter { allowed(picks, i, it) }
        // what a slot may step down to: an easy slot also to recovery rowing, but the longer easy session stays long
        val down = slots.mapIndexed { i, slot -> if (slot.stimulus.hard || slot.long) options[i] else easyCandidates(request, number) }
        // too heavy: step the least important workouts down first
        while (total(picks) > cap) {
            val i = picks.indices.reversed().firstOrNull { i -> free(i, down[i]).any { it.load < picks[i].workout.load } }
            if (i != null) {
                picks[i].workout = free(i, down[i]).last { it.load < picks[i].workout.load }
                continue
            }
            // Nothing else can go down: the load limit goes before the length of the long session, which becomes the longest that fits.
            val long = slots.indexOfFirst { it.long }
            val shorter = if (long < 0) {
                null
            } else {
                free(long, easyCandidates(request, number))
                    .filter { total(picks) - picks[long].workout.load + it.load <= cap }
                    .maxWithOrNull(compareBy({ it.durationSec }, { it.load }))
            }
            // else repeat the previous build week, which is always within the limit
            if (shorter == null) return repeated(previous)
            picks[long].workout = shorter
        }
        // much lighter than last time: step the most important workouts up, within the limit
        while (total(picks) < before * PlanRules.BUILD_FLOOR) {
            fun higher(i: Int) =
                free(i, options[i]).firstOrNull { it.load > picks[i].workout.load && total(picks) - picks[i].workout.load + it.load <= cap }
            val i = picks.indices.firstOrNull { higher(it) != null } ?: break
            picks[i].workout = higher(i)!!
        }
        if (request.goal == PlanGoal.RAISE_FTP) lengthenThreshold(builds, picks, options, previous, cap)
        // progression should be visible: the smallest single step that makes this week heavier than the previous build week
        if (total(picks) <= before) {
            val steps = picks.indices.flatMap { i -> free(i, options[i]).map { i to it } }
                .filter { (i, w) -> total(picks) - picks[i].workout.load + w.load in (before + 1)..cap }
            steps.minByOrNull { (i, w) -> w.load - picks[i].workout.load }?.let { (i, w) -> picks[i].workout = w }
        }
        vary(number, picks, options, lastWeek.orEmpty(), before, cap)
        // FTP plans never do less threshold work than the week before
        if (request.goal == PlanGoal.RAISE_FTP && thresholdWork(picks) < thresholdWork(previous)) return repeated(previous)
        return picks
    }

    private fun repeated(week: List<Pick>) = week.map { Pick(it.slot, it.workout) }

    private fun thresholdWork(picks: List<Pick>) = picks.filter { it.workout.stimulus == Stimulus.THRESHOLD }.sumOf { it.workout.workSec }

    /** One threshold session a week (they take turns) gets more work time than in the previous build week, if the library and the limit allow. */
    private fun lengthenThreshold(builds: Int, picks: List<Pick>, options: List<List<PlanWorkout>>, previous: List<Pick>, cap: Int) {
        val slots = picks.indices.filter {
            picks[it].workout.stimulus == Stimulus.THRESHOLD && previous.getOrNull(it)?.workout?.stimulus == Stimulus.THRESHOLD
        }
        if (slots.isEmpty()) return
        val turn = builds % slots.size
        for (i in slots.drop(turn) + slots.take(turn)) {
            val floor = previous[i].workout.workSec
            if (picks[i].workout.workSec > floor) return
            val longer = options[i]
                .filter { it.workSec > floor && allowed(picks, i, it) && total(picks) - picks[i].workout.load + it.load <= cap }
                .minWithOrNull(compareBy({ it.workSec }, { it.load }))
            if (longer != null) {
                picks[i].workout = longer
                return
            }
        }
    }

    /**
     * Not the same workout in the same slot as last week, nor twice in one week, when an equivalent one exists (same kind, about the same load).
     */
    private fun vary(number: Int, picks: List<Pick>, options: List<List<PlanWorkout>>, lastWeek: List<Pick>, before: Int, cap: Int) {
        for (i in picks.indices) {
            val current = picks[i].workout
            val last = lastWeek.getOrNull(i)?.workout?.id
            val twice = picks.take(i).any { it.workout.id == current.id }
            if (current.id != last && !twice) continue
            val rest = total(picks) - current.load
            // keep the progression: a week that is heavier than the previous build week stays so
            val lowest = if (total(picks) > before) before + 1 else total(picks)
            val others = options[i].filter {
                it.id != last && allowed(picks, i, it) && abs(it.load - current.load) <= PlanRules.VARIETY_TOLERANCE && rest + it.load in lowest..cap
            }
            val used = picks.map { it.workout.id }
            val fresh = others.filter { it.id !in used }.ifEmpty { if (twice) emptyList() else others }
            if (fresh.isEmpty()) continue
            picks[i].workout = fresh[number % fresh.size]
        }
    }

    /**
     * A lighter or taper week: at most one (short) hard workout, the rest easy, and the whole week at most [maxFraction] of [reference]. A [trial]
     * takes the place of the hard workout; the easy ones make room for it.
     */
    private fun easedWeek(
        request: PlanRequest, number: Int, reference: List<Pick>, hardDays: List<Int>, targetFraction: Double, maxFraction: Double,
        trial: PlanWorkout? = null,
    ): List<Pick> {
        val before = total(reference)
        val slots = slots(request, number, hardDays)
        val easy = easyCandidates(request, number)
        val aim = targetFraction * before / slots.size
        var hardUsed = false
        val trialSlot = if (trial == null) -1 else maxOf(0, slots.indexOfFirst { it.stimulus.hard })
        if (trial != null) hardUsed = true
        val picks = ArrayList<Pick>()
        for ((index, slot) in slots.withIndex()) {
            if (index == trialSlot) {
                picks += Pick(slot, trial!!)
                continue
            }
            val hardOptions = if (slot.stimulus.hard) candidates(request, number, slot.stimulus) else emptyList()
            if (!hardUsed && hardOptions.isNotEmpty() && request.goal != PlanGoal.WEIGHT_HEALTH) {
                hardUsed = true
                // one of the shorter hard workouts, a different one each lighter week; speed goals also take a sprint session for it
                val sprints = if (raceDistance(request) != null) candidates(request, number, Stimulus.SPRINT) else emptyList()
                val all = (hardOptions + sprints).distinct().sortedWith(compareBy({ it.load }, { it.id }))
                val paced = racePaceOnly(request, number, weekCount(request), all)
                val short = paced.filter { it.load <= paced.first().load + PlanRules.LIGHT_HARD_SPREAD }
                picks += Pick(slot, short[(number / PlanRules.LIGHT_EVERY) % short.size])
            } else {
                val list = easy.filter { allowed(picks, picks.size, it) }.ifEmpty { easy }
                val best = list.minOf { abs(it.load - aim) }
                val near = list.filter { abs(it.load - aim) <= best + PlanRules.VARIETY_TOLERANCE / 2 }
                picks += Pick(slot, near[(number + index) % near.size])
            }
        }
        val cap = before * maxFraction
        while (total(picks) > cap) {
            fun lower(i: Int) = easy.lastOrNull { it.load < picks[i].workout.load && allowed(picks, i, it) }
            val i = picks.indices.reversed().firstOrNull { it != trialSlot && lower(it) != null } ?: break
            picks[i].workout = lower(i)!!
        }
        return picks
    }

    private fun total(picks: List<Pick>) = picks.sumOf { it.workout.load }

    /** Gives the workouts of a week their days (fixed days) or their order (flexible), and drops what cannot be done before the start or the race. */
    private fun place(request: PlanRequest, number: Int, monday: Long, picks: List<Pick>, hardDays: List<Int>): List<PlannedWorkout> {
        val race = request.race
        val first = maxOf(monday, request.startEpochDay)
        val last = if (race == null) monday + 6 else minOf(monday + 6, race.epochDay - 1)
        val available = (last - first + 1).toInt().coerceAtLeast(0)

        fun hardAllowed(day: Long) = race == null || race.epochDay - day >= PlanRules.NO_HARD_DAYS_BEFORE_RACE
        fun planned(index: Int, p: Pick, weekday: Int?) =
            PlannedWorkout("w$number-${index + 1}", p.workout.id, weekday, p.slot.importance, p.workout.stimulus, p.workout.load)

        val byImportance = picks.sortedBy { it.slot.importance.ordinal }
        if (request.fixedDays.isEmpty()) {
            val possible = if (hardAllowed(first)) byImportance else byImportance.filterNot { it.workout.stimulus.hard }
            val chosen = possible.take(available)
            // a time trial closes the week
            return alternate(chosen).sortedBy { it.workout.timeTrial }.mapIndexed { i, p -> planned(i, p, null) }
        }
        val free = request.fixedDays.sorted().filter { monday + it - 1 in first..last }.toMutableList()
        val result = ArrayList<Pair<Int, Pick>>()
        // hard workouts first, on the days that keep them apart
        for (p in byImportance.filter { it.workout.stimulus.hard }.sortedByDescending { it.workout.timeTrial }) {
            val possible = hardDays.filter { it in free && hardAllowed(monday + it - 1) }
            // a time trial takes the last of the days, to close the week
            val day = (if (p.workout.timeTrial) possible.lastOrNull() else possible.firstOrNull()) ?: continue
            free.remove(day)
            result += day to p
        }
        for (p in byImportance.filterNot { it.workout.stimulus.hard }) {
            val day = free.removeFirstOrNull() ?: break
            result += day to p
        }
        return result.sortedBy { it.first }.mapIndexed { i, (day, p) -> planned(i, p, day) }
    }

    /** Hard and easy in turns, starting with the most important. */
    private fun alternate(picks: List<Pick>): List<Pick> {
        val hard = picks.filter { it.workout.stimulus.hard }.toMutableList()
        val easy = picks.filterNot { it.workout.stimulus.hard }.toMutableList()
        val result = ArrayList<Pick>()
        var takeHard = picks.firstOrNull()?.workout?.stimulus?.hard == true
        while (hard.isNotEmpty() || easy.isNotEmpty()) {
            val from = if ((takeHard && hard.isNotEmpty()) || easy.isEmpty()) hard else easy
            result += from.removeAt(0)
            takeHard = !takeHard
        }
        return result
    }
}
