package nl.ergobuddy.account

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import nl.ergobuddy.core.plan.schedule.ScheduleState
import nl.ergobuddy.storage.sync.ApiResult
import nl.ergobuddy.storage.sync.RemoteChange
import nl.ergobuddy.storage.sync.SchedulePut
import nl.ergobuddy.storage.sync.ScheduleSaved
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The schedule parts of the sync contract, against the examples of the contract. */
class HttpScheduleApiTest {
    private val server = TestServer()
    private val api = HttpSyncApi(server.url, HttpLimits(connectMs = 2_000, socketMs = 500, requestMs = 1_000), appVersion = "0.5.0")

    @AfterTest fun tearDown() { api.close(); server.close() }

    private fun withoutNulls(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterValues { it !== JsonNull }.mapValues { withoutNulls(it.value) })
        is JsonArray -> JsonArray(e.map { if (it === JsonNull) it else withoutNulls(it) })
        else -> e
    }

    private fun example(name: String) = withoutNulls(Json.parseToJsonElement(contractExample(name)))

    @Test fun theSchedulesOfTheChangesExampleAreRead() = runBlocking {
        server.answer = { Response(200, contractExample("changes-schedules.json")) }
        val page = assertIs<ApiResult.Success<nl.ergobuddy.storage.sync.ChangesPage>>(api.changes("t", null, 50)).value
        val schedules = page.changes.filterIsInstance<RemoteChange.Schedule>()
        assertTrue(schedules.isNotEmpty())
        val first = schedules.first()
        assertEquals("uploaded", first.source)
        assertTrue(first.document.contains("\"weeks\""))
        // every change of the example is understood (nothing fell through to "unknown")
        assertTrue(page.changes.none { it == RemoteChange.Unknown }, page.changes.toString())
        val request = server.requests.single()
        assertEquals("0.5.0", request.headers["x-app-version"])
    }

    @Test fun aStateOnlyWriteIsTheExampleAndAnswersWithTheVersion() = runBlocking {
        server.answer = { Response(200, contractExample("schedule-saved.json")) }
        val state = ScheduleState.parse(Json.parseToJsonElement(contractExample("schedule-put-state.json")).jsonObject.getValue("state").toString())!!
            .copy(updatedAtMs = kotlin.time.Instant.parse("2027-01-04T07:00:00Z").toEpochMilliseconds())
        val result = api.putSchedule("t", "0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21", SchedulePut(1, null, state, takeOver = false))
        assertEquals(ScheduleSaved(1), assertIs<ApiResult.Success<ScheduleSaved>>(result).value)
        val request = server.requests.single()
        assertEquals("PUT" to "/api/v1/sync/schedules/0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21", request.method to request.path)
        val sent = withoutNulls(request.json).jsonObject
        val expected = example("schedule-put-state.json").jsonObject
        // the client leaves out `takeOver` when it is false, which is the contract's default
        assertEquals(expected - "takeOver", sent)
        assertEquals("0.5.0", request.headers["x-app-version"])
    }

    @Test fun aNewScheduleIsSentWithItsDocumentAndAStateAndGzipped() = runBlocking {
        server.answer = { Response(200, contractExample("schedule-saved.json")) }
        val put = Json.parseToJsonElement(contractExample("schedule-put.json")).jsonObject
        val state = ScheduleState.parse(put.getValue("state").toString())!!
            .copy(updatedAtMs = kotlin.time.Instant.parse("2027-01-04T07:00:00Z").toEpochMilliseconds())
        api.putSchedule("t", "0193f0a2-7777-7b3a-9d42-5a1f0c2e9b30", SchedulePut(0, put.getValue("document").toString(), state, takeOver = false))
        val request = server.requests.single()
        assertEquals("gzip", request.headers["content-encoding"])
        assertEquals(withoutNulls(put).jsonObject - "takeOver", withoutNulls(request.json).jsonObject)
    }

    @Test fun aRefusedWriteHoldsTheVersionAndTheOwner() = runBlocking {
        server.answer = { Response(409, contractExample("error-schedule-conflict.json")) }
        val conflict = assertIs<ApiResult.Failure>(api.putSchedule("t", "s", SchedulePut(1, "{}", null, false)))
        assertEquals(409, conflict.status)
        assertEquals("schedule.conflict", conflict.code)
        assertEquals(3, conflict.currentVersion)
        assertEquals("0193f0a2-6666-7b3a-9d42-5a1f0c2e9b22", conflict.ownerDeviceId)
        server.answer = { Response(409, contractExample("error-schedule-not-owner.json")) }
        val notOwner = assertIs<ApiResult.Failure>(api.putSchedule("t", "s", SchedulePut(1, null, ScheduleState("active"), false)))
        assertEquals("schedule.not_owner", notOwner.code)
        assertEquals(2, notOwner.currentVersion)
        server.answer = { Response(410, "{\"message\":\"x\",\"code\":\"gone\"}") }
        assertEquals("gone", assertIs<ApiResult.Failure>(api.putSchedule("t", "s", SchedulePut(1, null, ScheduleState("active"), false))).code)
        server.answer = { Response(404, "{\"message\":\"x\",\"code\":\"schedules_off\"}") }
        assertEquals("schedules_off", assertIs<ApiResult.Failure>(api.deleteSchedule("t", "s")).code)
        assertNull(assertIs<ApiResult.Failure>(api.deleteSchedule("t", "s")).currentVersion)
    }

    @Test fun theVersionHeaderGoesOnEverySyncRequestButNotOnTheLinkRequest() = runBlocking {
        server.answer = { Response(204) }
        api.deleteSchedule("t", "s")
        api.unlink("t")
        assertEquals(listOf("0.5.0", "0.5.0"), server.requests.map { it.headers["x-app-version"] })
        server.requests.clear()
        server.answer = { Response(201, contractExample("link-response.json")) }
        api.link(nl.ergobuddy.storage.sync.LinkRequest("48291573", "i", "Pixel", "android", "0.5.0"))
        assertNull(server.requests.single().headers["x-app-version"])
    }
}
