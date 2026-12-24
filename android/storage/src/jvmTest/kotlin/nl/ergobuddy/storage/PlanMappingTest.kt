package nl.ergobuddy.storage

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.plan.CompletedSession
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.Turns
import nl.ergobuddy.core.plan.schedule.ScheduleReader
import nl.ergobuddy.core.plan.schedule.ScheduleResult
import nl.ergobuddy.core.plan.schedule.UploadedSchedule
import nl.ergobuddy.core.plan.schedule.UploadedStart
import nl.ergobuddy.storage.importing.ImportReport
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The plan types of `:core` survive the database and an export. */
class PlanMappingTest {
    private val databases = mutableListOf<ErgoDatabase>()
    private val fs = FakeFileSystem()
    private val progress = PlanProgress()

    private fun database() = inMemoryErgoDatabase().also { databases += it }

    @AfterTest fun close() { databases.forEach { it.close() } }

    private val monday = 20_822L // 4 January 2027

    private fun plans(): List<RunningPlan> {
        val fixed = progress.start(PlanRequest(PlanGoal.FASTER_2K, 8, 3, 45, Level.ONCE_OR_TWICE, monday, listOf(1, 4, 6)), ftpW = 200)
        val sessions = listOf(CompletedSession(fixed.plan.weeks[0].workouts[0].workoutId, monday, 2400))
        // pause and resume give a week with two Mondays; a change gives a revision
        val paused = progress.pause(fixed, monday + 1)
        val resumed = progress.resume(paused, sessions, monday + 22)
        val changed = progress.change(resumed, 4, emptyList(), 60, sessions, monday + 23)
        // an early race gives a week without workouts and a race plan skips weeks during a pause
        val race = progress.start(PlanRequest(PlanGoal.RACE, null, 3, 30, Level.HARDLY, monday, race = Race(monday + 42, 2000)))
        val skipped = progress.resume(progress.pause(race, monday + 7), emptyList(), monday + 28)
        // a long race in turns, with a long day and a start time
        val long = progress.start(
            PlanRequest(
                PlanGoal.RACE, null, 3, 60, Level.ONCE_OR_TWICE, monday, listOf(3, 6, 7), Race(monday + 130, 100_000, Turns(45, 30)), longDay = 7,
                longDayMinutes = 45,
            ),
        ).copy(raceStartMinute = 6 * 60 + 30)
        return listOf(fixed, paused, resumed, changed, race, skipped, long)
    }

    @Test
    fun everyPlanComesBackFromTheDatabaseAsItWas() = runTest {
        for (running in plans()) {
            val repository = PlanRepository(database().plans())
            val id = repository.save(running.toStored(createdAtMs = 9))
            assertEquals(running, repository.active()!!.toRunningPlan())
            // saving again under the same id replaces the plan
            val later = progress.pause(running, monday + 40)
            assertEquals(id, repository.save(later.toStored(createdAtMs = 9, id = id)))
            assertEquals(later, repository.all().single().toRunningPlan())
            repository.save(later.toStored(createdAtMs = 9, state = PlanState.STOPPED, id = id))
            assertNull(repository.active())
        }
    }

    @Test
    fun aPlanSurvivesExportAndImport() = runTest {
        val running = plans()[3]
        val source = AppData(database(), fs, "/a".toPath())
        source.plans.save(running.toStored(createdAtMs = 9))
        val target = AppData(database(), fs, "/b".toPath())
        target.importJson(source.exportJson(1234, "1.0"))
        assertEquals(running, target.plans.active()!!.toRunningPlan())
    }

    @Test
    fun aLongRacePlanSurvivesExportAndImportAndAnOlderExportStillReads() = runTest {
        val running = plans().last()
        val source = AppData(database(), fs, "/c".toPath())
        source.plans.save(running.toStored(createdAtMs = 9))
        val json = source.exportJson(1234, "1.0")
        val target = AppData(database(), fs, "/d".toPath())
        target.importJson(json)
        assertEquals(running, target.plans.active()!!.toRunningPlan())

        // an export of a version without these fields
        val older = json.replace(Regex(", \"(turnOnMinutes|turnOffMinutes|longDay|longDayMinutes|raceStartMinute)\": (null|\\d+)"), "")
        assertTrue("longDay" !in older)
        val old = AppData(database(), fs, "/e".toPath())
        old.importJson(older)
        val read = old.plans.active()!!.toRunningPlan()!!
        assertNull(read.plan.request.longDay)
        assertNull(read.plan.request.race!!.turns)
        assertNull(read.raceStartMinute)
    }

    /** A long race in turns (45 and 30 minutes), Wednesday, Saturday and Sunday with Sunday long, exported and then damaged by [damage]. */
    private suspend fun importDamaged(running: RunningPlan, damage: (String) -> String): StoredPlan? {
        val source = AppData(database(), fs, "/f${databases.size}".toPath())
        source.plans.save(running.toStored(createdAtMs = 9))
        val json = source.exportJson(1234, "1.0")
        val damaged = damage(json)
        assertTrue(damaged != json, "nothing was changed")
        val target = AppData(database(), fs, "/g${databases.size}".toPath())
        val report = target.importJson(damaged)
        if (report is ImportReport.Rejected) assertNull(target.plans.active(), "a refused file changes nothing")
        return target.plans.active()
    }

    private fun String.set(field: String, value: String) = replace(Regex("\"$field\": (null|\\d+)"), "\"$field\": $value")

    @Test
    fun halfTurnsInAFileAreLeftOut() = runTest {
        for (field in listOf("turnOnMinutes", "turnOffMinutes")) {
            val stored = importDamaged(plans().last()) { it.set(field, "null") }!!
            assertNull(stored.plan.turnOnMinutes, field)
            assertNull(stored.plan.turnOffMinutes, field)
            assertNull(stored.toRunningPlan()!!.plan.request.race!!.turns)
        }
    }

    @Test
    fun aLongDayOutsideTheChosenDaysIsLeftOut() = runTest {
        val stored = importDamaged(plans().last()) { it.set("longDay", "5") }!!
        assertNull(stored.plan.longDay)
        assertNull(stored.plan.longDayMinutes)
        assertNull(stored.toRunningPlan()!!.plan.request.longDay)
    }

    @Test
    fun turnsAndALongDayWithoutARaceAreLeftOut() = runTest {
        val stored = importDamaged(plans().first()) { it.set("turnOnMinutes", "60").set("turnOffMinutes", "60").set("longDay", "1").set("raceStartMinute", "360") }!!
        assertEquals(listOf(null, null, null, null), with(stored.plan) { listOf(turnOnMinutes, turnOffMinutes, longDay, raceStartMinute) })
        assertEquals(plans().first(), stored.toRunningPlan())
    }

    @Test
    fun aRaceWithOnlyADateOrOnlyADistanceIsRefused() = runTest {
        for (field in listOf("raceEpochDay", "raceDistanceM")) {
            assertNull(importDamaged(plans().last()) { it.set(field, "null") }, field)
        }
    }

    @Test
    fun damagedRowsNeverThrow() {
        val long = plans().last().toStored(createdAtMs = 9)
        for (plan in listOf(long.plan.copy(turnOffMinutes = null), long.plan.copy(turnOnMinutes = null), long.plan.copy(longDay = 5), long.plan.copy(longDayMinutes = 7))) {
            assertTrue(long.copy(plan = plan).toRunningPlan() != null, "$plan")
        }
        assertNull(long.copy(plan = long.plan.copy(raceDistanceM = null)).toRunningPlan())
        // fixed days but a workout without one: the week could not be built
        assertNull(long.copy(workouts = long.workouts.map { it.copy(weekday = null) }).toRunningPlan())
    }

    @Test
    fun unreadableRowsGiveNoPlan() {
        val stored = plans()[0].toStored(createdAtMs = 9)
        assertNull(stored.copy(plan = stored.plan.copy(goal = "SOMETHING_NEW")).toRunningPlan())
        assertNull(stored.copy(plan = stored.plan.copy(maxMinutes = 90)).toRunningPlan())
        assertNull(stored.copy(plan = stored.plan.copy(fixedDays = "x")).toRunningPlan())
        assertNull(stored.copy(weeks = emptyList()).toRunningPlan())
    }

    private fun uploaded(): Pair<RunningPlan, Map<String, String>> {
        val own = """{"schemaVersion": 1, "name": "Own 3x8", "steps": [{"type": "block", "kind": "warmup", "name": "Warm-up", "length": {"type": "time", "seconds": 600}},
            {"type": "block", "kind": "interval", "name": "Work", "length": {"type": "time", "seconds": 480}, "target": {"type": "powerPctFtp", "min": 90, "max": 100}}]}"""
        val text = """{"schemaVersion": 1, "source": "uploaded", "name": "Six weeks", "goal": "race", "race": {"date": "2030-03-16", "distanceM": 2000},
            "workouts": [{"id": "own-1", "name": "Own 3x8", "schemaVersion": 1, "steps": ${own.substringAfter("\"steps\": ")}],
            "weeks": [{"kind": "build", "note": "Start easy", "days": [{"day": 2, "own": "own-1", "note": "Keep the rate low"}, {"day": 4, "library": "duur-45"}]},
              {"kind": "rest"}, {"kind": "taper", "days": [{"day": 3, "library": "duur-25"}]}]}"""
        val document = (ScheduleReader.read(text) as ScheduleResult.Readable).document
        val started = UploadedSchedule.start(document, 21_000, "0123456789", 200) as UploadedStart.Started
        return started.plan to started.ownWorkouts
    }

    @Test
    fun anUploadedScheduleComesBackFromTheDatabaseAsItWasWithItsOwnWorkouts() = runTest {
        val (running, own) = uploaded()
        val repository = PlanRepository(database().plans())
        val id = repository.save(running.toStoredUpload(createdAtMs = 9, title = "Six weeks", ownWorkouts = own))
        val stored = repository.active()!!
        assertEquals(PlanEntity.UPLOADED, stored.plan.source)
        assertEquals("Six weeks", stored.plan.title)
        assertEquals(own.keys, stored.ownWorkouts.map { it.workoutId }.toSet())
        assertEquals(own.values.toSet(), stored.ownWorkouts.map { it.document }.toSet())
        assertEquals(running, stored.toRunningPlan())
        assertEquals("Keep the rate low", stored.toRunningPlan()!!.plan.weeks[0].workouts[0].note)
        // a change of the progress saves it again and keeps what only the stored plan knows
        val paused = PlanProgress().pause(running, 21_005)
        repository.save(paused.toStored(createdAtMs = 9, id = id, previous = stored))
        val again = repository.active()!!
        assertEquals("Six weeks", again.plan.title)
        assertEquals(stored.ownWorkouts.size, again.ownWorkouts.size)
        assertEquals(paused, again.toRunningPlan())
        // deleting the plan deletes its own workouts
        repository.delete(id)
        assertEquals(emptyList(), database().plans().ownWorkouts(id))
    }

    @Test
    fun anUploadedScheduleSurvivesExportAndImportAndAnOlderAppSaysItIsTooNew() = runTest {
        val (running, own) = uploaded()
        val source = AppData(database(), fs, "/u1".toPath())
        source.plans.save(running.toStoredUpload(createdAtMs = 9, title = "Six weeks", ownWorkouts = own))
        val file = source.exportJson(1234, "1.0")
        assertTrue(file.contains("\"format\": 4"))
        val target = AppData(database(), fs, "/u2".toPath())
        target.importJson(file)
        val stored = target.plans.active()!!
        assertEquals(running, stored.toRunningPlan())
        assertEquals("Six weeks", stored.plan.title)
        assertEquals(own.keys, stored.ownWorkouts.map { it.workoutId }.toSet())
        // an export without such a schedule stays as old apps can read it
        val generated = AppData(database(), fs, "/u3".toPath())
        generated.plans.save(plans()[0].toStored(createdAtMs = 9))
        assertTrue(!generated.exportJson(1234, "1.0").contains("\"format\": 4"))
    }
}
