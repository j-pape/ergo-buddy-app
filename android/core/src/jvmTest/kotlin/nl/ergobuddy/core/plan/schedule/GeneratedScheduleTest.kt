package nl.ergobuddy.core.plan.schedule

import java.io.File
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.Turns
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A plan of the planner as a schedule document and back, and the state that goes with it. */
class GeneratedScheduleTest {
    private val progress = PlanProgress(nl.ergobuddy.core.plan.PlanCatalog.forFtp(200))
    private val monday = 20_822L

    private val requests = listOf(
        PlanRequest(PlanGoal.FASTER_2K, 8, 3, 45, Level.ONCE_OR_TWICE, monday, listOf(1, 4, 6)),
        PlanRequest(PlanGoal.FITTER, 4, 4, 30, Level.HARDLY, monday),
        PlanRequest(PlanGoal.RACE, null, 3, 30, Level.HARDLY, monday, race = Race(monday + 42, 2000)),
        PlanRequest(PlanGoal.RACE, null, 3, 60, Level.THREE_OR_MORE, monday, listOf(3, 6, 7), Race(monday + 130, 100_000, Turns(45, 30)), longDay = 7, longDayMinutes = 45),
    )

    @Test
    fun everyPlanOfThePlannerComesBackFromItsDocumentAsItWas() {
        for (request in requests) {
            val running = progress.start(request, 200).copy(raceStartMinute = request.race?.let { 600 }, revision = 2)
            val text = GeneratedSchedule.toDocument(running, "Mijn schema")
            val read = (ScheduleReader.read(text) as ScheduleResult.Readable).document
            assertEquals(emptySet<String>(), ScheduleJudge.judge(read).errorCodes, "the judge accepts a generated document: $request")
            val state = ScheduleState.of(running, ScheduleState.ACTIVE, 1_000)
            assertEquals(running, GeneratedSchedule.restore(read, ScheduleState.parse(state.toJson()), 200), "$request")
        }
    }

    @Test
    fun aPausedPlanKeepsItsMondaysSkippedWeeksAndStateOnTheWay() {
        val base = progress.start(requests[2], 200)
        val paused = progress.pause(base, monday + 8)
        val resumed = progress.resume(paused, emptyList(), monday + 30)
        val text = GeneratedSchedule.toDocument(resumed, "Race")
        val read = (ScheduleReader.read(text) as ScheduleResult.Readable).document
        assertTrue(read.weeks.any { it.skipped })
        assertEquals(resumed, GeneratedSchedule.restore(read, ScheduleState.of(resumed, ScheduleState.ACTIVE, null), 200))
        val still = progress.pause(base, monday + 8)
        val state = ScheduleState.parse(ScheduleState.of(still, ScheduleState.ACTIVE, 5).toJson())!!
        assertEquals(monday + 8, state.pausedSince)
        assertEquals(still.pausedSince, GeneratedSchedule.restore(read, state, 200)!!.pausedSince)
    }

    @Test
    fun theStateIsWrittenAsTheContractHasIt() {
        val state = ScheduleState(ScheduleState.ACTIVE, 20_822, null, null, 0, 190, null, 1_798_000_000_000)
        val json = state.toJson()
        assertTrue(json.contains("\"startDate\":\"2027-01-04\""), json)
        assertTrue(json.contains("\"pausedSince\":null"))
        assertTrue(json.contains("\"updatedAt\":\"2026-12-23T"), json)
        assertEquals(state.copy(updatedAtMs = null), ScheduleState.parse(json))
        assertEquals(null, ScheduleState.parse("{\"status\": 3}"))
        // the example of the contract
        val example = File(File("../../contracts").takeIf { it.exists() } ?: File("/contracts"), "sync/examples/schedule-put-state.json").readText()
        val inner = example.substringAfter("\"state\":").substringBeforeLast("\"takeOver\"").trim().trimEnd(',')
        assertEquals(ScheduleState.STOPPED, ScheduleState.parse(inner)!!.status)
    }

    @Test
    fun aScheduleThatRunsOnAnotherPhoneIsRestoredFromItsState() {
        val doc = (ScheduleReader.read(File(File("../../contracts").takeIf { it.exists() } ?: File("/contracts"), "schedule-examples/valid/race-anchored.json").readText()) as ScheduleResult.Readable).document
        val started = UploadedSchedule.start(doc, 20_822 + 30, "k", 200) as UploadedStart.Started
        val state = ScheduleState.of(started.plan.copy(pausedSince = 20_860), ScheduleState.ACTIVE, null)
        val restored = (UploadedSchedule.restore(doc, state, "k", 200) as UploadedStart.Started).plan
        assertEquals(started.plan.plan, restored.plan)
        assertEquals(20_860L, restored.pausedSince)
    }
}
