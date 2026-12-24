package nl.ergobuddy.group

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.ergobuddy.account.Request
import nl.ergobuddy.account.Response
import nl.ergobuddy.account.TestServer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The HTTP client against a server that answers as contracts/group/openapi.yaml says; above all: what leaves the phone. */
class HttpGroupApiTest {
    private val server = TestServer()
    private val api = HttpGroupApi(server.url)

    @AfterTest fun closeAll() {
        api.close()
        server.close()
    }

    private fun seat(extra: String) = """{"groupId":"g1","memberId":"m1","starterId":"s1","ticket":"t.sig","ticketExpiresAt":"2026-12-24T10:00:00Z",
        "relayUrl":"wss://evil.example/groep/ws","expiresAt":"2026-12-24T10:00:00Z",$extra}"""

    private val Request.keys get() = json.jsonObject.keys

    /** Everything a request says about the phone or its owner. */
    private fun assertAnonymous(request: Request) {
        val plain = setOf("accept", "content-type", "content-length", "user-agent", "host", "connection", "accept-charset", "accept-encoding", "pragma", "cache-control", "x-group-contract")
        assertEquals(emptySet(), request.headers.keys - plain)
        assertEquals("Ergo-Buddy", request.headers["user-agent"])
        assertEquals(null, request.query)
    }

    @Test
    fun aGuestSendsOnlyTheCodeTheNameAndTheTicket() = runBlocking {
        server.answer = {
            if (it.path.endsWith("lookup")) {
                Response(200, """{"starterName":"Mark","workout":{"libraryId":"duur-45"},"summary":{"name":"Duur","seconds":2700},"plannedAt":null,"expiresAt":"2026-12-24T10:00:00Z"}""")
            } else {
                Response(201, seat(""""workout":{"document":{"schemaVersion":1,"name":"x","steps":[]}}"""))
            }
        }
        val found = assertIs<GroupResult.Ok<GroupInvitation>>(api.lookup("ABCD2345")).value
        assertEquals(GroupInvitation("Mark", GroupWorkoutRef.Library("duur-45"), "Duur", 2700, null, 1_798_106_400_000), found)
        val joined = assertIs<GroupResult.Ok<JoinedGroup>>(api.join("ABCD2345", "Sanne")).value
        assertIs<GroupWorkoutRef.Document>(joined.workout)
        // a relay elsewhere is not followed
        assertEquals("ws://127.0.0.1:${server.url.substringAfterLast(':')}/groep/ws", joined.seat.relayUrl)
        api.join("ABCD2345", "Sanne", "old.ticket")

        server.requests.forEach(::assertAnonymous)
        assertEquals(listOf("/api/v1/groups/lookup", "/api/v1/groups/join", "/api/v1/groups/join"), server.requests.map { it.path })
        assertEquals(listOf(setOf("code"), setOf("code", "name"), setOf("code", "name", "ticket")), server.requests.map { it.keys })
    }

    @Test
    fun theStarterCreatesAndClosesWithTheDeviceToken() = runBlocking {
        server.answer = {
            if (it.method == "DELETE") Response(204) else Response(201, seat(""""code":"ABCD2345","joinUrl":"https://ergo-buddy.nl/groep#ABCD2345","workout":{"libraryId":"duur-45","document":{"a":1}}"""))
        }
        val made = assertIs<GroupResult.Ok<CreatedGroup>>(api.create("secret", "Mark", GroupWorkoutRef.Library("duur-45"), 1_798_106_400_123)).value
        assertEquals("ABCD2345", made.code)
        assertEquals(GroupWorkoutRef.Document("""{"a":1}""", "duur-45"), made.workout)
        assertIs<GroupResult.Ok<Unit>>(api.close("secret", made.seat.groupId))

        val (create, close) = server.requests
        assertEquals("/api/v1/sync/groups", create.path)
        assertEquals("Bearer secret", create.headers["authorization"])
        assertEquals("1", create.headers["x-sync-contract"])
        assertEquals(setOf("name", "workout", "plannedAt"), create.keys)
        assertEquals("2026-12-24T10:00:00Z", create.json.jsonObject.getValue("plannedAt").jsonPrimitive.content)
        assertEquals(Json.parseToJsonElement("""{"libraryId":"duur-45"}"""), create.json.jsonObject["workout"])
        assertEquals("DELETE /api/v1/sync/groups/g1", "${close.method} ${close.path}")
    }

    @Test
    fun everyRefusalHasItsOwnName() = runBlocking {
        val answers = listOf(
            Response(404, """{"code":"groups_off"}""") to GroupProblem.OFF,
            Response(404, """{"code":"not_found"}""") to GroupProblem.NOT_FOUND,
            Response(401) to GroupProblem.NOT_LINKED,
            Response(403) to GroupProblem.FORBIDDEN,
            Response(422) to GroupProblem.INVALID,
            Response(426) to GroupProblem.APP_TOO_OLD,
            Response(429) to GroupProblem.TOO_MANY,
            Response(502, "<html>") to GroupProblem.SERVER,
            Response(200, "{}") to GroupProblem.SERVER,
            Response(302, headers = mapOf("Location" to "https://example.com/")) to GroupProblem.SERVER,
        )
        for ((response, problem) in answers) {
            server.answer = { response }
            assertEquals(GroupResult.Failed(problem), api.lookup("ABCD2345"), "$response")
        }
        server.close()
        assertEquals(GroupResult.Failed(GroupProblem.OFFLINE), api.lookup("ABCD2345"))
    }

    @Test
    fun theRelayIsOnlyEverOnTheWebsitesHost() {
        val site = "https://ergo-buddy.nl"
        val usual = "wss://ergo-buddy.nl/groep/ws"
        assertEquals(usual, relayUrl(site, usual))
        listOf("ws://ergo-buddy.nl/groep/ws", "wss://evil.example/groep/ws", "wss://ergo-buddy.nl@evil.example/x", "https://ergo-buddy.nl/groep/ws", "")
            .forEach { assertEquals(usual, relayUrl(site, it), it) }
    }
}
