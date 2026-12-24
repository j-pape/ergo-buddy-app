package nl.ergobuddy.account

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import nl.ergobuddy.storage.sync.ApiResult
import nl.ergobuddy.storage.sync.BlockUpload
import nl.ergobuddy.storage.sync.FavoriteChange
import nl.ergobuddy.storage.sync.LinkRequest
import nl.ergobuddy.storage.sync.ProfileSnapshot
import nl.ergobuddy.storage.sync.RemoteChange
import nl.ergobuddy.storage.sync.SeriesUpload
import nl.ergobuddy.storage.sync.SessionUpload
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The HTTP client against a local server, with the request bodies compared with the examples of the contract. */
class HttpSyncApiTest {
    private val server = TestServer()
    private val api = HttpSyncApi(server.url, HttpLimits(connectMs = 2_000, socketMs = 500, requestMs = 1_000))

    @AfterTest fun tearDown() { api.close(); server.close() }

    private fun ms(text: String) = Instant.parse(text).toEpochMilliseconds()

    /** The example without its explicit nulls: the client leaves those members out. */
    private fun example(name: String) = withoutNulls(Json.parseToJsonElement(contractExample(name)))

    private fun withoutNulls(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterValues { it !== JsonNull }.mapValues { withoutNulls(it.value) })
        is JsonArray -> JsonArray(e.map { if (it === JsonNull) it else withoutNulls(it) })
        else -> e
    }

    private val session = SessionUpload(
        workoutId = "drempel-3x8", workoutName = "Drempel 3×8", startedAtMs = ms("2027-01-03T08:05:11Z"), durationS = 4, distanceM = 17, avgPowerW = 182,
        avgSplitS = 124, avgSpm = 24, avgHeartRate = 142, timeInTargetPct = 82, ftpUsedW = 200, ftpEstimated = false, ftpCandidateW = null,
        completed = false, machine = "FTMS_ROWER", heartRateSource = "STRAP",
        blocks = listOf(BlockUpload(0, "Warming-up", "WARMUP", "100–130 W", 4, 75, 182, 142)),
        series = SeriesUpload(listOf(1, 2, 3, 4), listOf(150, 190, null, 206), listOf(22, 24, null, 26), listOf(138, 141, 144, 145)),
    )

    @Test fun linkingSendsTheExampleAndReadsTheAnswer() = runBlocking {
        server.answer = { Response(201, contractExample("link-response.json")) }
        val result = api.link(LinkRequest("48291573", "0193f0a2-7c1e-7b3a-9d42-5a1f0c2e9b10", "Pixel 8", "android", "0.2.0"))
        val response = assertIs<ApiResult.Success<nl.ergobuddy.storage.sync.LinkResponse>>(result).value
        assertEquals("Sanne de Vries", response.accountName)
        assertEquals(true, response.heartRateConsent)
        assertFalse(response.token in response.toString(), "the token stays out of anything printed")
        val request = server.requests.single()
        assertEquals("POST" to "/api/v1/sync/link", request.method to request.path)
        assertEquals(example("link-request.json"), request.json)
        assertEquals("1", request.headers["x-sync-contract"])
        assertNull(request.headers["authorization"])
    }

    @Test fun aSessionIsSentCompressedAsInTheContract() = runBlocking {
        server.answer = { Response(201) }
        assertIs<ApiResult.Success<Unit>>(api.putSession("secret", "0193f0a2-0000-7000-8000-000000000001", session))
        val request = server.requests.single()
        assertEquals("PUT" to "/api/v1/sync/sessions/0193f0a2-0000-7000-8000-000000000001", request.method to request.path)
        assertEquals("gzip", request.headers["content-encoding"])
        assertTrue(request.rawBody[0] == 0x1f.toByte() && request.rawBody[1] == 0x8b.toByte(), "really gzip")
        assertEquals(request.rawBody.size.toString(), request.headers["content-length"])
        assertEquals("Bearer secret", request.headers["authorization"])
        assertTrue(request.headers["content-type"]!!.startsWith("application/json"))
        assertEquals(example("session.json"), request.json)
    }

    @Test fun withoutConsentTheExampleWithoutHeartRate() = runBlocking {
        server.answer = { Response(200) }
        val without = session.copy(
            avgHeartRate = null, heartRateSource = null, blocks = session.blocks.map { it.copy(avgHeartRate = null) }, series = session.series!!.copy(heartRate = null),
        )
        assertIs<ApiResult.Success<Unit>>(api.putSession("t", "id", without))
        assertEquals(example("session-without-heart-rate.json"), server.requests.single().json)
    }

    @Test fun profileAndFavouritesMatchTheExamples() = runBlocking {
        val profile = ProfileSnapshot(200, false, ms("2026-11-14T10:00:00Z"), 78.0, listOf(55, 75, 90, 105, 120), 185, false, 52, listOf(111, 130, 148, 167))
        assertIs<ApiResult.Success<Unit>>(api.putProfile("t", profile))
        assertIs<ApiResult.Success<Unit>>(
            api.putFavorites("t", listOf(FavoriteChange("pyramide-4x4", true), FavoriteChange("0193f0a2-9999-7b3a-9d42-5a1f0c2e9b10", false))),
        )
        assertEquals(example("profile.json"), server.requests[0].json)
        assertEquals(example("favorites.json"), server.requests[1].json)
        assertTrue(server.requests.all { it.method == "PUT" && "content-encoding" !in it.headers })
    }

    @Test fun changesAreReadAndUnknownTypesSkipped() = runBlocking {
        server.answer = {
            Response(200, contractExample("changes.json").replaceFirst("\"changes\": [", "\"changes\": [{\"type\": \"somethingNew\", \"x\": 1},"))
        }
        val page = assertIs<ApiResult.Success<nl.ergobuddy.storage.sync.ChangesPage>>(api.changes("t", "abc=", 50)).value
        assertEquals(RemoteChange.Unknown, page.changes[0])
        val workout = assertIs<RemoteChange.Workout>(page.changes[1])
        assertEquals("own", workout.origin)
        assertEquals("Mijn 5×3 intervallen", workout.name)
        assertTrue("\"steps\"" in workout.document)
        assertEquals(RemoteChange.WorkoutDeleted("0193e111-1111-7000-8000-000000000002"), page.changes[2])
        assertEquals(RemoteChange.Favorite("pyramide-4x4", true), page.changes[3])
        assertEquals("eyJzZXEiOjQyfQ", page.cursor)
        val request = server.requests.single()
        assertEquals("/api/v1/sync/changes", request.path)
        assertEquals(setOf("cursor=abc%3D", "limit=50"), request.query!!.split('&').toSet())
    }

    @Test fun deleteAndUnlink() = runBlocking {
        assertIs<ApiResult.Success<Unit>>(api.deleteSession("t", "abc"))
        assertIs<ApiResult.Success<Unit>>(api.unlink("t"))
        assertEquals(listOf("DELETE /api/v1/sync/sessions/abc", "DELETE /api/v1/sync/link"), server.requests.map { "${it.method} ${it.path}" })
    }

    @Test fun errorsKeepTheirStatusCodeAndRetryTime() = runBlocking {
        server.answer = { Response(401, contractExample("error-unauthenticated.json")) }
        // the pull starts every sync: its code is what unlinks a revoked phone
        assertEquals(ApiResult.Failure(401, "unauthenticated"), api.changes("t", null, 50))
        // on a request with a body `HttpURLConnection` can lose a 401 altogether; it is then a failure to try again, and the next pull sees it
        assertTrue(assertIs<ApiResult.Failure>(api.putSession("t", "a", session)).status.let { it == null || it == 401 })
        // every other status of an upload arrives, with its code
        for ((status, code) in listOf(410 to "gone", 413 to "payload_too_large", 422 to "validation_failed", 426 to "upgrade_required")) {
            server.answer = { Response(status, "{\"code\": \"$code\"}") }
            assertEquals(ApiResult.Failure(status, code), api.putSession("t", "a", session))
        }
        server.answer = { Response(422, "{\"code\": \"link_code_invalid\"}") }
        assertEquals(ApiResult.Failure(422, "link_code_invalid"), api.link(LinkRequest("48291573", "i", "d", "android", "1")))
        server.answer = { Response(429, "{\"message\": \"x\", \"code\": \"rate_limited\"}", mapOf("Retry-After" to "60")) }
        assertEquals(ApiResult.Failure(429, "rate_limited", 60), api.deleteSession("t", "a"))
        server.answer = { Response(502, "<html>Bad gateway</html>") }
        assertEquals(ApiResult.Failure(502), api.deleteSession("t", "a"))
    }

    @Test fun anAnswerThatIsNotTheContractIsNoAnswer() = runBlocking {
        server.answer = { Response(200, "<html>Welcome to the hotel wifi</html>") }
        assertEquals(ApiResult.Failure(null), api.changes("t", null, 50))
        server.answer = { Response(201, "{\"token\": \"\"}") }
        assertEquals(ApiResult.Failure(null), api.link(LinkRequest("48291573", "i", "d", "android", "1")))
    }

    @Test fun redirectsAreNotFollowedSoTheTokenGoesNowhereElse() = runBlocking {
        TestServer().use { other ->
            server.answer = { Response(302, headers = mapOf("Location" to "${other.url}/api/v1/sync/changes")) }
            assertEquals(ApiResult.Failure(302), api.changes("secret", null, 50))
            assertTrue(other.requests.isEmpty())
        }
    }

    @Test fun aSlowServerAndNoServerAreNoAnswer() = runBlocking {
        server.answer = { Response(204, delayMs = 3_000) }
        val start = System.nanoTime()
        assertEquals(ApiResult.Failure(null), api.unlink("t"))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_500, "gave up at the time limit")
        val gone = TestServer()
        gone.close()
        assertEquals(ApiResult.Failure(null), HttpSyncApi(gone.url).unlink("t"))
    }

    @Test fun theServerIsFixedExceptInADebugBuild() {
        assertEquals("https://ergo-buddy.nl", SyncServer.baseUrl(null, debug = false))
        assertEquals("https://ergo-buddy.nl", SyncServer.baseUrl("http://localhost:8787", debug = false))
        assertEquals("http://localhost:8787", SyncServer.baseUrl("http://localhost:8787/", debug = true))
        assertEquals("http://10.0.2.2:8787", SyncServer.baseUrl("http://10.0.2.2:8787", debug = true))
        assertEquals("https://test.example.org", SyncServer.baseUrl("https://test.example.org", debug = true))
        for (bad in listOf("http://192.168.1.2:8787", "http://localhost.evil.example", "http://localhost@evil.example", "ftp://localhost", "")) {
            assertEquals("https://ergo-buddy.nl", SyncServer.baseUrl(bad, debug = true), bad)
        }
    }
}
