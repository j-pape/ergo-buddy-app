package nl.ergobuddy.core.plan

import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.core.workout.library.resolveContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Properties that hold for every combination of answers, with the current library and with a much larger one. */
class PlanGeneratorPropertyTest {

    private companion object {
        const val SAMPLE_STEP = 17
    }

    /** The sample runs on every target (it proves native behaviour); every combination runs on the JVM (`PlanGeneratorSweepTest`). */
    @Test
    fun aSampleOfCombinationsWithTheLibraryHoldsTheRules() = checkSample(PlanCatalog.standard)

    @Test
    fun aSampleOfCombinationsWithAMuchLargerLibraryHoldsTheRules() = checkSample(EXTENDED_CATALOG)

    private fun checkSample(catalog: List<PlanWorkout>) {
        val sample = planRequests().filterIndexed { i, _ -> i % SAMPLE_STEP == 0 }.toList()
        // the step has no factor in common with the sizes of the dimensions, so every answer of the wizard is in the sample
        assertEquals(PlanGoal.entries.toSet(), sample.map { it.goal }.toSet())
        assertEquals(PlanRequest.PER_WEEK.toList(), sample.map { it.perWeek }.toSet().sorted())
        assertEquals(PlanRequest.MAX_MINUTES.toList(), sample.map { it.maxMinutes }.toSet().sorted())
        assertEquals(Level.entries.toSet(), sample.map { it.level }.toSet())
        assertEquals(PlanRequest.LENGTHS.toList(), sample.mapNotNull { it.weeks }.toSet().sorted())
        assertEquals(RACES.size, sample.mapNotNull { it.race }.toSet().size)
        for (perWeek in PlanRequest.PER_WEEK) {
            val days = sample.filter { it.perWeek == perWeek }.map { it.fixedDays }.toSet()
            assertEquals(planDaySets(perWeek).toSet(), days, "every set of fixed days with $perWeek a week")
        }
        val byId = catalog.associateBy { it.id }
        val generator = PlanGenerator(catalog)
        sample.forEachIndexed { i, request ->
            val plan = generator.generate(request)
            checkPlan(plan, byId)
            if (i % 10 == 0) assertEquals(plan, PlanGenerator(catalog).generate(request), "not deterministic: $request")
        }
    }

    @Test
    fun aHigherLevelStartsHeavierAndBuildsUpMore() {
        for (goal in listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP)) {
            val plans = Level.entries.map { PlanGenerator().generate(request(goal, 8, 3, 60, it)) }
            val first = plans.map { it.weeks.first().load }
            assertTrue(first[0] < first[1] && first[1] <= first[2], "$goal $first")
            plans.forEach { plan -> assertTrue(plan.weeks.subList(4, 7).maxOf { it.load } > plan.weeks[0].load, "$goal ${plan.weeks.map { it.load }}") }
        }
    }

    @Test
    fun everyGoalHasItsOwnEmphasis() {
        fun share(goal: PlanGoal, stimulus: Stimulus): Int = PlanGenerator().generate(request(goal, 8, 4, 60, Level.THREE_OR_MORE))
            .weeks.sumOf { w -> w.workouts.count { it.stimulus == stimulus } }
        assertTrue(share(PlanGoal.FASTER_2K, Stimulus.INTERVAL) + share(PlanGoal.FASTER_2K, Stimulus.SPRINT) > share(PlanGoal.FITTER, Stimulus.INTERVAL))
        assertTrue(share(PlanGoal.RAISE_FTP, Stimulus.THRESHOLD) > share(PlanGoal.FASTER_2K, Stimulus.THRESHOLD))
        assertTrue(share(PlanGoal.FITTER, Stimulus.ENDURANCE) > share(PlanGoal.RAISE_FTP, Stimulus.ENDURANCE))
        assertEquals(0, share(PlanGoal.WEIGHT_HEALTH, Stimulus.SPRINT) + share(PlanGoal.WEIGHT_HEALTH, Stimulus.INTERVAL))
    }

    @Test
    fun atHalfAnHourTheFtpPlanHasAtMostOneSubstituteSprint() {
        for (catalog in listOf(PlanCatalog.standard, EXTENDED_CATALOG)) {
            val plan = PlanGenerator(catalog).generate(request(PlanGoal.RAISE_FTP, 8, 3, 30))
            plan.weeks.forEach { week -> assertTrue(week.workouts.count { it.stimulus == Stimulus.SPRINT } <= 1, "week ${week.number}") }
        }
    }

    private fun workouts(plan: TrainingPlan, catalog: List<PlanWorkout>) =
        plan.weeks.map { week -> week.workouts.map { w -> catalog.first { it.id == w.workoutId } } }

    /** A new library workout without a class would silently never be planned. */
    @Test
    fun everyLibraryWorkoutHasAClass() {
        val library = WorkoutLibrary.all.map { it.id }.toSet()
        assertEquals(emptySet<String>(), library - PlanClasses.byId.keys, "give these a class in PlanClasses")
        assertEquals(emptySet<String>(), PlanClasses.byId.keys - library, "no longer in the library")
    }

    /** What the workout screen will estimate for a planned workout stays within the chosen time, whatever the FTP. */
    @Test
    fun noPlannedWorkoutOutlastsTheTimeLimitOnTheWorkoutScreen() {
        val profile = UserProfile(name = "T", birthYear = 1980, weightKg = 80.0, heightCm = 180)
        for (ftp in listOf(80, 120, 180, 260, 350)) {
            val context = profile.copy(ftpW = ftp).resolveContext(2027)
            val generator = PlanGenerator(PlanCatalog.forFtp(ftp))
            for (goal in PlanGoal.entries) for (max in PlanRequest.MAX_MINUTES) for (level in Level.entries) {
                val request = if (goal == PlanGoal.RACE) raceRequest(MONDAY + 80, maxMinutes = max, level = level, perWeek = 5)
                else request(goal, 12, 5, max, level)
                generator.generate(request).weeks.flatMap { it.workouts }.forEach {
                    val seconds = WorkoutLibrary.byId(it.workoutId)!!.resolve(context).totalDurationSec
                    assertTrue(seconds <= max * 60, "${it.workoutId} takes $seconds s with FTP $ftp, limit $max min")
                }
            }
        }
    }

    @Test
    fun aBeginnerGetsHardWorkoutsAfterTheGentleStart() {
        for (goal in listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP)) {
            for (perWeek in PlanRequest.PER_WEEK) for (max in listOf(45, 60, 75)) {
                val plan = PlanGenerator().generate(request(goal, 8, perWeek, max, Level.HARDLY))
                // two workouts a week for "fitter" are both endurance
                if (goal == PlanGoal.FITTER && perWeek == 2) continue
                assertTrue(plan.weeks.drop(2).any { w -> w.workouts.any { it.stimulus.hard } }, "$goal $perWeek $max")
            }
        }
        val plan = PlanGenerator().generate(request(PlanGoal.FITTER, level = Level.HARDLY))
        val first = plan.weeks[0].workouts.single { it.stimulus.hard }.workoutId
        assertTrue(first in listOf("kennismaking-tempo-3x4", "rustig-tempo-3x5"), first)
    }

    @Test
    fun twoThousandMetresEndsWithATimeTrial() {
        for (weeks in PlanRequest.LENGTHS) for (days in listOf(emptyList(), listOf(1, 3, 6))) {
            val plan = PlanGenerator(EXTENDED_CATALOG).generate(request(weeks = weeks, days = days))
            val last = plan.weeks.last().workouts
            val trial = last.last { it.stimulus.hard }.workoutId
            assertEquals(2000, EXTENDED_CATALOG.first { it.id == trial }.trialDistanceM)
            assertEquals(1, last.count { it.stimulus.hard })
            if (days.isEmpty()) assertEquals(trial, last.last().workoutId) else assertEquals(6, last.last().weekday)
        }
        val race = PlanGenerator(EXTENDED_CATALOG).generate(raceRequest(MONDAY + 55))
        assertTrue(race.weeks.flatMap { it.workouts }.none { w -> EXTENDED_CATALOG.first { it.id == w.workoutId }.timeTrial })
        // and with the library itself
        assertEquals("2000m-op-tijd", PlanGenerator().generate(request()).weeks.last().workouts.last().workoutId)
    }

    @Test
    fun fromHalfwayThereIsWorkAtRacePaceEveryWeek() {
        for (catalog in listOf(PlanCatalog.standard, EXTENDED_CATALOG)) {
            val requests = listOf(request(weeks = 8), request(weeks = 12, level = Level.THREE_OR_MORE, perWeek = 4), raceRequest(MONDAY + 75))
            for (request in requests) {
                val plan = PlanGenerator(catalog).generate(request)
                workouts(plan, catalog).drop(plan.weeks.size / 2).forEachIndexed { i, week ->
                    assertTrue(week.any { it.timeTrial || it.intensity in PlanRules.racePace(2000) }, "$request week ${plan.weeks.size / 2 + i + 1}")
                }
            }
        }
    }

    @Test
    fun lighterWeeksDoNotRepeatTheSameHardWorkout() {
        for (catalog in listOf(PlanCatalog.standard, EXTENDED_CATALOG)) {
            val plan = PlanGenerator(catalog).generate(request(weeks = 12))
            val hard = plan.weeks.filter { it.kind == WeekKind.LIGHT }.map { w -> w.workouts.single { it.stimulus.hard }.workoutId }
            assertTrue(hard.toSet().size > 1, "$hard")
        }
    }

    @Test
    fun withEnoughWorkoutsThereIsVariationAndProgression() {
        for (goal in listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP, PlanGoal.WEIGHT_HEALTH)) {
            val plan = PlanGenerator(EXTENDED_CATALOG).generate(request(goal, 12, 3, 60, days = listOf(1, 3, 6)))
            var repeats = 0
            plan.weeks.zipWithNext().forEach { (a, b) ->
                repeats += b.workouts.count { w -> a.workouts.any { it.weekday == w.weekday && it.workoutId == w.workoutId } }
            }
            assertTrue(repeats <= 4, "$goal repeats $repeats")
            val builds = plan.weeks.filter { it.kind == WeekKind.BUILD }.map { it.load }
            val up = builds.zipWithNext().count { (a, b) -> b > a }
            assertTrue(up * 2 > builds.size - 1, "$goal $builds")
        }
    }

    @Test
    fun theFirstWeekHasNoWorkoutTwiceWhenThereIsAChoice() {
        for (goal in listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP)) for (perWeek in PlanRequest.PER_WEEK) {
            val ids = PlanGenerator().generate(request(goal, 8, perWeek, 75, Level.THREE_OR_MORE)).weeks.first().workouts.map { it.workoutId }
            assertEquals(ids.size, ids.toSet().size, "$goal $perWeek $ids")
        }
    }

    @Test
    fun aLongEnoughLimitGivesALongerEasySessionEveryBuildWeek() {
        for (goal in PlanGoal.entries) for (perWeek in PlanRequest.PER_WEEK) for (max in listOf(45, 60, 75)) for (level in Level.entries) {
            val request = if (goal == PlanGoal.RACE) raceRequest(MONDAY + 80, maxMinutes = max, level = level, perWeek = perWeek)
            else request(goal, 12, perWeek, max, level)
            val plan = PlanGenerator().generate(request)
            val byId = PlanCatalog.standard.associateBy { it.id }
            var previous: Int? = null
            var longest = 30 * 60
            for (week in plan.weeks.filter { it.kind == WeekKind.BUILD }) {
                val limit = previous?.let { PlanRules.maxBuildLoad(it) }
                previous = week.load
                // the growth of a beginner's sessions goes first: at most ten minutes longer than the longest so far
                val reachable = if (level == Level.HARDLY) longest + 10 * 60 else max * 60
                longest = maxOf(longest, week.workouts.maxOfOrNull { byId.getValue(it.workoutId).reservedSec } ?: 0)
                val from = when (level) {
                    Level.HARDLY -> 5
                    Level.ONCE_OR_TWICE -> 3
                    Level.THREE_OR_MORE -> 1
                }
                if (week.number < from) continue
                val difficulty = level.ordinal + 1 + (week.number - 1) / 4
                val long = PlanCatalog.standard.filter {
                    it.stimulus == Stimulus.ENDURANCE && it.difficulty <= difficulty && it.fits(max) && it.durationSec >= max * 60 * 0.8 &&
                        it.reservedSec <= reachable
                }
                if (long.isEmpty()) continue
                // the load limit goes first: no room for a long session in place of the longest easy one there is now
                val easiest = week.workouts.filter { !it.stimulus.hard }.maxOfOrNull { it.load } ?: 0
                if (limit != null && week.load - easiest + long.minOf { it.load } > limit) continue
                assertTrue(
                    week.workouts.any { !it.stimulus.hard && byId.getValue(it.workoutId).durationSec >= max * 60 * 0.8 },
                    "no long easy session: $request week ${week.number}: ${week.workouts.map { it.workoutId }}",
                )
            }
        }
    }

    @Test
    fun theFirstWeekHasAtMostOneRacePaceSession() {
        val byId = PlanCatalog.standard.associateBy { it.id }
        for (perWeek in PlanRequest.PER_WEEK) for (max in PlanRequest.MAX_MINUTES) for (level in Level.entries) {
            val week = PlanGenerator().generate(request(perWeek = perWeek, maxMinutes = max, level = level)).weeks.first()
            val pace = week.workouts.map { byId.getValue(it.workoutId) }
                .count { it.stimulus.hard && (it.distance || it.intensity in PlanRules.racePace(2000)) }
            assertTrue(pace <= 1, "$perWeek $max $level ${week.workouts.map { it.workoutId }}")
        }
    }

    @Test
    fun ftpPlansMakeTheThresholdWorkLonger() {
        val byId = PlanCatalog.standard.associateBy { it.id }
        for (max in listOf(45, 60, 75)) for (level in listOf(Level.ONCE_OR_TWICE, Level.THREE_OR_MORE)) for (perWeek in listOf(2, 3, 4)) {
            val builds = PlanGenerator().generate(request(PlanGoal.RAISE_FTP, 12, perWeek, max, level)).weeks.filter { it.kind == WeekKind.BUILD }
            val work = builds.map { w -> w.workouts.filter { it.stimulus == Stimulus.THRESHOLD }.sumOf { byId.getValue(it.workoutId).workSec } }
            assertTrue(work.last() > work.first(), "$max $level $perWeek $work")
            work.zipWithNext().forEach { (a, b) -> assertTrue(b >= a, "shorter threshold work: $max $level $perWeek $work") }
        }
    }

    @Test
    fun theLengthOfASessionGrowsWithTheLevel() {
        val byId = PlanCatalog.standard.associateBy { it.id }
        for (goal in PlanGoal.entries) for (perWeek in PlanRequest.PER_WEEK) for (max in PlanRequest.MAX_MINUTES) {
            for (level in listOf(Level.HARDLY, Level.ONCE_OR_TWICE)) {
                val request = if (goal == PlanGoal.RACE) raceRequest(MONDAY + 80, maxMinutes = max, level = level, perWeek = perWeek)
                else request(goal, 12, perWeek, max, level)
                var longest = 30 * 60
                for (week in PlanGenerator().generate(request).weeks) {
                    val workouts = week.workouts.map { byId.getValue(it.workoutId) }.filter { !it.timeTrial }
                    val sec = workouts.maxOfOrNull { it.reservedSec } ?: continue
                    val where = "$request week ${week.number}: ${sec / 60} min"
                    if (level == Level.ONCE_OR_TWICE) {
                        if (week.number <= 2) assertTrue(sec <= 45 * 60, where)
                    } else {
                        assertTrue(sec <= if (week.number <= 2) 30 * 60 else longest + 10 * 60, where)
                        longest = maxOf(longest, sec)
                    }
                }
            }
        }
    }

    @Test
    fun theSameSprintAtMostTwiceInEightWeeks() {
        for (goal in listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP)) {
            for (perWeek in PlanRequest.PER_WEEK) for (max in listOf(45, 60, 75)) for (level in listOf(Level.ONCE_OR_TWICE, Level.THREE_OR_MORE)) {
                val plan = PlanGenerator().generate(request(goal, 8, perWeek, max, level))
                val count = plan.weeks.flatMap { it.workouts }.count { it.workoutId == "sprint-8x30" }
                assertTrue(count <= 2, "$goal $perWeek $max $level: $count")
            }
        }
    }

    @Test
    fun aStartInTheMiddleOfTheWeek() {
        val friday = MONDAY + 4
        val flexible = PlanGenerator().generate(request(perWeek = 5, start = friday))
        assertEquals(listOf(3, 5), flexible.weeks.take(2).map { it.workouts.size })
        val fixed = PlanGenerator().generate(request(days = listOf(1, 3, 6), start = friday))
        assertEquals(listOf(6), fixed.weeks[0].workouts.map { it.weekday })
        // no fixed day left in this week: the plan starts next Monday
        val next = PlanGenerator().generate(request(days = listOf(1, 2, 3), start = friday))
        assertEquals(MONDAY + 7, next.weeks[0].monday)
    }

    @Test
    fun theWeekBeforeAnEarlyRaceTapersToo() {
        val plan = PlanGenerator().generate(raceRequest(MONDAY + 7 * 6)) // a Monday
        assertEquals(listOf(WeekKind.TAPER, WeekKind.TAPER), plan.weeks.takeLast(2).map { it.kind })
        assertTrue(plan.weeks.last().workouts.isEmpty())
    }

    @Test
    fun aRaceTomorrow() {
        val plan = PlanGenerator().generate(raceRequest(MONDAY + 1))
        assertEquals(1, plan.weeks.size)
        assertEquals(1, plan.weeks[0].workouts.size)
        assertTrue(!plan.weeks[0].workouts[0].stimulus.hard)
    }

    @Test
    fun yearBoundaryAndLeapYear() {
        val start = nl.ergobuddy.core.profile.daysFromCivil(2027, 12, 27)
        val plan = PlanGenerator().generate(request(start = start, weeks = 12))
        assertEquals(nl.ergobuddy.core.profile.daysFromCivil(2028, 1, 3), plan.weeks[1].monday)
        // 2028 is a leap year: nine weeks after Monday 28 February is 1 May
        assertEquals(nl.ergobuddy.core.profile.daysFromCivil(2028, 3, 6), plan.weeks[10].monday)
        assertEquals(1, weekdayOf(nl.ergobuddy.core.profile.daysFromCivil(2028, 2, 28)))
        assertEquals(2, weekdayOf(nl.ergobuddy.core.profile.daysFromCivil(2028, 2, 29)))
    }

    @Test
    fun invalidAnswersAreRefused() {
        assertFailsWith<IllegalArgumentException> { request(perWeek = 7) }
        assertFailsWith<IllegalArgumentException> { request(maxMinutes = 50) }
        assertFailsWith<IllegalArgumentException> { request(weeks = 6) }
        assertFailsWith<IllegalArgumentException> { request(days = listOf(1, 2)) }
        assertFailsWith<IllegalArgumentException> { request(goal = PlanGoal.RACE) }
        assertFailsWith<IllegalArgumentException> { raceRequest(MONDAY) }
        assertFailsWith<IllegalArgumentException> { raceRequest(MONDAY + 400) }
    }

    @Test
    fun everyGoalHasAdvice() {
        for (goal in PlanGoal.entries) {
            val advice = PlanAdvisor.adviceFor(goal)
            assertEquals(goal == PlanGoal.RACE, advice.weeks == null)
            assertTrue(advice.perWeek in PlanRequest.PER_WEEK && (advice.weeks == null || advice.weeks in PlanRequest.LENGTHS))
        }
    }
}
