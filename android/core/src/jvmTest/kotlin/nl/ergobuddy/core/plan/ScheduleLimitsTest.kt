package nl.ergobuddy.core.plan

import java.io.File
import kotlin.math.ceil
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The numbers with which the website (and [nl.ergobuddy.core.plan.schedule.ScheduleJudge] here) judge a schedule that somebody else made, written into `contracts/schedule-limits.json`:
 *
 *  - the rules of [PlanRules] that apply to every schedule (the same constants, so they cannot drift);
 *  - thresholds for the load, the time per week and the time per session, **measured on the schedules this app generates** (a few thousand, over every
 *    goal, level, length, number of days and session length), plus a margin: a schedule that is not heavier than our own heaviest is not a warning;
 *  - the library as the planner sees it (duration, load and whether a workout is hard at FTP 200), so that a port of [PlanLoad] and [PlanClasses] in
 *    another language can prove it gives the same figures;
 *  - the intensity from which a workout counts as hard, found from the library (every workout falls on the side its class says).
 *
 * This test fails when the file differs. After changing the planner or the library, rewrite it with
 *
 *     docker compose --profile tools run --rm gradle :core:jvmTest --tests '*ScheduleLimitsTest*' -PexportScheduleLimits=true
 *
 * and commit the result. The website tests against the same file: its own constants must equal these.
 */
class ScheduleLimitsTest {
    private val file: File = listOf("../../contracts/schedule-limits.json", "/contracts/schedule-limits.json").map { File(it) }.firstOrNull { it.parentFile.isDirectory }
        ?: error("contracts not found")
    private val export = System.getProperty("ergobuddy.exportScheduleLimits") == "true"

    private val referenceFtp = 200

    /** How far above our own heaviest generated schedule a warning starts, and how far an error. */
    private val warnFactor = 1.25
    private val errorFactor = 2.0

    private class Measured {
        var plans = 0
        var weeks = 0
        var maxLoad = 0
        var maxSeconds = 0
        var maxSessionSeconds = 0
        var maxSessions = 0
        var maxHard = 0
        var buildWeekPairs = 0
        var buildStepsOverTheRule = 0
        var hardOnConsecutiveDays = 0
        var hardTooCloseToTheRace = 0
    }

    private val goals = listOf(PlanGoal.FASTER_2K, PlanGoal.FITTER, PlanGoal.RAISE_FTP, PlanGoal.WEIGHT_HEALTH)
    private val startDays = listOf(20_808L, 20_810L) // a Monday and a Wednesday

    private fun measure(): Measured {
        val m = Measured()
        for (ftp in listOf(120, 200, 320)) {
            val catalog = PlanCatalog.forFtp(ftp)
            val byId = catalog.associateBy { it.id }
            val generator = PlanGenerator(catalog)
            fun check(request: PlanRequest) {
                val plan = generator.generate(request)
                m.plans++
                var previousBuild: Int? = null
                for (week in plan.weeks) {
                    if (week.workouts.isEmpty()) continue
                    m.weeks++
                    val durations = week.workouts.map { byId.getValue(it.workoutId).durationSec }
                    m.maxLoad = maxOf(m.maxLoad, week.load)
                    m.maxSeconds = maxOf(m.maxSeconds, durations.sum())
                    m.maxSessionSeconds = maxOf(m.maxSessionSeconds, durations.max())
                    m.maxSessions = maxOf(m.maxSessions, week.workouts.size)
                    m.maxHard = maxOf(m.maxHard, week.workouts.count { it.stimulus.hard })
                    if (week.kind == WeekKind.BUILD) {
                        previousBuild?.let {
                            m.buildWeekPairs++
                            // a first week that starts in the middle of a week is a part of a week: the step after it is not a step of the rule
                            val partialFirstWeek = week.number == 2 && mondayOf(request.startEpochDay) != request.startEpochDay
                            val excess = week.load - PlanRules.maxBuildLoad(it)
                            if (excess > 0 && !partialFirstWeek) m.buildStepsOverTheRule++
                        }
                        previousBuild = week.load
                    }
                    val days = week.workouts.filter { it.stimulus.hard }.mapNotNull { it.weekday }.sorted()
                    m.hardOnConsecutiveDays += days.zipWithNext().count { (a, b) -> b - a == 1 }
                    request.race?.let { race ->
                        m.hardTooCloseToTheRace += week.workouts.count { it.stimulus.hard && it.weekday != null && race.epochDay - (week.monday + it.weekday - 1) in 0 until PlanRules.NO_HARD_DAYS_BEFORE_RACE }
                    }
                }
            }
            for (goal in goals) for (weeks in PlanRequest.LENGTHS) for (level in Level.entries) for (perWeek in PlanRequest.PER_WEEK) for (max in PlanRequest.MAX_MINUTES) for (start in startDays) {
                val picked = listOf(1, 2, 3, 4, 5, 6, 7).filterIndexed { i, _ -> i % (7.0 / perWeek).toInt().coerceAtLeast(1) == 0 }
                val days = (picked + listOf(1, 2, 3, 4, 5, 6, 7).filter { it !in picked }).take(perWeek).sorted()
                for (fixed in listOf(emptyList(), days)) check(PlanRequest(goal, weeks, perWeek, max, level, start, fixed))
            }
            // short races only: an uploaded schedule has no long race (turns, long day) in this version
            for (distance in listOf(500, 2000, 5000, 10_000)) for (ahead in listOf(8, 16, 26, 40, 51)) for (level in Level.entries) for (perWeek in listOf(2, 3, 4, 6)) {
                val start = startDays.first()
                check(PlanRequest(PlanGoal.RACE, null, perWeek, 60, level, start, race = Race(start + ahead * 7L + 5, distance)))
            }
        }
        return m
    }

    /** Rounded up to a multiple of [step]: a threshold that is easy to say. */
    private fun up(x: Double, step: Int) = (ceil(x / step) * step).toInt()

    // ---- what the planner knows about every library workout, for a port to prove itself against

    private class Row(val id: String, val seconds: Int, val load: Int, val intensity: Double, val hard: Boolean, val inCatalog: Boolean)

    private fun library(): List<Row> {
        val catalog = PlanCatalog.forFtp(referenceFtp).associateBy { it.id }
        return WorkoutLibrary.all.map { w ->
            val work = w.blocks.filter { it.kind == nl.ergobuddy.core.workout.BlockKind.INTERVAL || it.kind == nl.ergobuddy.core.workout.BlockKind.FREE || it.kind == nl.ergobuddy.core.workout.BlockKind.TEST }
            val workSec = work.sumOf { PlanLoad.seconds(it, referenceFtp) }
            val intensity = if (workSec == 0) 0.0 else work.sumOf { PlanLoad.intensity(it) * PlanLoad.seconds(it, referenceFtp) } / workSec
            val planned = catalog[w.id]
            val hard = when (val cls = PlanClasses.byId[w.id]) {
                is PlanClass.Training -> cls.stimulus.hard
                is PlanClass.TimeTrial -> cls.stimulus.hard
                is PlanClass.LongRace -> cls.stimulus.hard
                // an all-out test (the FTP tests) is the hardest there is
                PlanClass.Never, null -> true
            }
            Row(w.id, w.blocks.sumOf { PlanLoad.seconds(it, referenceFtp) }, PlanLoad.of(w, referenceFtp), Math.round(intensity * 10_000) / 10_000.0, hard, planned != null)
        }.sortedBy { it.id }
    }

    private fun json(value: Any, indent: String = ""): String {
        val inner = "$indent    "
        return when (value) {
            is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
            is Int, is Boolean -> value.toString()
            is Double -> value.toString()
            is Map<*, *> -> value.entries.joinToString(",\n", "{\n", "\n$indent}") { (k, v) -> "$inner\"$k\": ${json(v!!, inner)}" }
            is List<*> -> if (value.isEmpty()) "[]" else value.joinToString(",\n", "[\n", "\n$indent]") { inner + json(it!!, inner) }
            else -> error("cannot write $value")
        }
    }

    private fun document(m: Measured, rows: List<Row>): Map<String, Any> {
        val hardFrom = rows.filter { it.inCatalog && it.hard }.minOf { it.intensity }
        val easyTo = rows.filter { it.inCatalog && !it.hard }.maxOf { it.intensity }
        check(hardFrom > easyTo) { "hard and easy workouts no longer split on one intensity: $easyTo to $hardFrom" }
        return linkedMapOf(
            "version" to 1,
            "about" to "Written by android/core ScheduleLimitsTest (see there); do not edit by hand. The website and the app both test against this file.",
            "rules" to linkedMapOf(
                "maxWeeklyIncrease" to PlanRules.MAX_WEEKLY_INCREASE,
                "minAllowedStep" to PlanRules.MIN_ALLOWED_STEP,
                "maxHardPerWeekUpToTwoSessions" to PlanRules.maxHardPerWeek(2),
                "maxHardPerWeekFromThreeSessions" to PlanRules.maxHardPerWeek(3),
                "noHardDaysBeforeRace" to PlanRules.NO_HARD_DAYS_BEFORE_RACE,
                "maxSameEasyPerWeek" to PlanRules.MAX_SAME_EASY_PER_WEEK,
                "lightEvery" to PlanRules.LIGHT_EVERY,
            ),
            "measured" to linkedMapOf(
                "plans" to m.plans, "weeks" to m.weeks, "maxWeekLoad" to m.maxLoad, "maxWeekSeconds" to m.maxSeconds, "maxSessionSeconds" to m.maxSessionSeconds,
                "maxSessionsPerWeek" to m.maxSessions, "maxHardPerWeek" to m.maxHard,
            ),
            "thresholds" to linkedMapOf(
                "weekLoad" to linkedMapOf("warnAbove" to up(m.maxLoad * warnFactor, 5), "errorAbove" to up(m.maxLoad * errorFactor, 5)),
                "weekSeconds" to linkedMapOf("warnAbove" to up(m.maxSeconds * warnFactor, 300), "errorAbove" to maxOf(up(m.maxSeconds * errorFactor, 300), ERROR_FLOOR_WEEK_SECONDS)),
                "sessionSeconds" to linkedMapOf("warnAbove" to up(m.maxSessionSeconds * warnFactor, 300), "errorAbove" to maxOf(up(m.maxSessionSeconds * errorFactor, 300), ERROR_FLOOR_SESSION_SECONDS)),
                "sessionsPerWeek" to linkedMapOf("warnAbove" to m.maxSessions, "errorAbove" to 7),
                "hardPerWeek" to linkedMapOf("warnAbove" to m.maxHard, "errorAbove" to m.maxHard + 2),
            ),
            "classifier" to linkedMapOf(
                "hardFromIntensity" to hardFrom,
                "lastEasyIntensity" to easyTo,
                "about" to "A workout is hard when the work-weighted intensity of its work blocks (INTERVAL, FREE, TEST; PlanLoad.intensity, fraction of FTP) is at least hardFromIntensity. Every catalog workout falls on the side its class says.",
            ),
            "library" to linkedMapOf(
                "ftpW" to referenceFtp,
                "about" to "Per library workout at the reference FTP: duration and load as PlanLoad computes them, the work-weighted intensity, and whether the planner counts it as hard (an all-out test counts as hard).",
                "workouts" to rows.map { linkedMapOf("id" to it.id, "seconds" to it.seconds, "load" to it.load, "intensity" to it.intensity, "hard" to it.hard) },
            ),
        )
    }

    @Test
    fun theLimitsFileMatchesWhatOurOwnSchedulesAre() {
        val m = measure()
        // what the rules promise holds for everything we generate, so a warning on the same rules does not fire on our own schedules
        assertEquals(0, m.buildStepsOverTheRule, "a build week heavier than PlanRules.maxBuildLoad of the one before (out of ${m.buildWeekPairs})")
        assertEquals(0, m.hardOnConsecutiveDays, "hard workouts on consecutive days")
        assertEquals(0, m.hardTooCloseToTheRace, "a hard workout within ${PlanRules.NO_HARD_DAYS_BEFORE_RACE} days of the race")
        assertTrue(m.plans > 5_000, "a wide enough sample (${m.plans})")
        val expected = json(document(m, library())) + "\n"
        if (export) file.writeText(expected)
        assertEquals(expected, file.readText(), "contracts/schedule-limits.json is out of date: see the comment on this test")
    }

    @Test
    fun everyLibraryWorkoutIsInTheFileAndTheClassifierSplitsTheCatalog() {
        val rows = library()
        assertEquals(WorkoutLibrary.all.map { it.id }.toSet(), rows.map { it.id }.toSet())
        val from = rows.filter { it.inCatalog && it.hard }.minOf { it.intensity }
        for (row in rows.filter { it.inCatalog }) assertEquals(row.hard, row.intensity >= from, "${row.id} at ${row.intensity}")
    }

    private companion object {
        /** Beyond this nobody rows: an error whatever our own planner makes (20 hours a week, 4 hours in one session). */
        const val ERROR_FLOOR_WEEK_SECONDS = 20 * 3600
        const val ERROR_FLOOR_SESSION_SECONDS = 4 * 3600
    }
}
