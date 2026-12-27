package nl.ergobuddy.group

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nl.ergobuddy.account.HttpLimits
import nl.ergobuddy.account.httpEngine
import nl.ergobuddy.storage.sync.SYNC_CONTRACT
import kotlin.time.Instant

/** What this app understands of a group (contracts/group); an older server ignores it, an app that sends less is told to update. */
internal const val GROUP_CONTRACT = 3

/** Sent instead of the platform's own, which names the phone and its system version. */
internal const val GROUP_USER_AGENT = "Ergo-Buddy"

/**
 * [GroupApi] over HTTP. Like the sync client: redirects are not followed, nothing is logged, and a request is only made when one of the functions is
 * called. Codes and tickets travel in bodies, never in an address.
 */
class HttpGroupApi(
    private val baseUrl: String,
    engine: HttpClientEngine,
    limits: HttpLimits = HttpLimits(socketMs = 15_000, requestMs = 30_000),
) : GroupApi {
    constructor(baseUrl: String) : this(baseUrl, httpEngine())

    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = limits.connectMs
            socketTimeoutMillis = limits.socketMs
            requestTimeoutMillis = limits.requestMs
        }
    }

    fun close() = client.close()

    override suspend fun create(token: String, name: String, workout: GroupWorkoutRef, plannedAtMs: Long?): GroupResult<CreatedGroup> {
        val body = buildJsonObject {
            put("name", name)
            put("workout", json(workout))
            if (plannedAtMs != null) put("plannedAt", Instant.fromEpochMilliseconds(plannedAtMs / 1000 * 1000).toString())
        }
        return send(HttpMethod.Post, "/sync/groups", token, body, success = 201) {
            CreatedGroup(seat(it), it.text("code"), it.text("joinUrl"), workout(it))
        }
    }

    override suspend fun close(token: String, groupId: String): GroupResult<Unit> {
        if (!groupId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return GroupResult.Failed(GroupProblem.NOT_FOUND)
        return send(HttpMethod.Delete, "/sync/groups/$groupId", token, null, success = 204) {}
    }

    override suspend fun games(): GroupResult<List<String>> =
        send(HttpMethod.Get, "/features", null, null, success = 200) { answer ->
            (answer.getValue("data").jsonObject["games"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }

    override suspend fun lookup(code: String): GroupResult<GroupInvitation> =
        send(HttpMethod.Post, "/groups/lookup", null, buildJsonObject { put("code", code) }, success = 200) {
            val summary = it.getValue("summary").jsonObject
            GroupInvitation(
                starterName = it.text("starterName"),
                workout = workout(it),
                workoutName = summary.text("name"),
                seconds = summary.getValue("seconds").jsonPrimitive.int,
                plannedAtMs = (it["plannedAt"] as? JsonPrimitive)?.contentOrNull?.let(::epochMs),
                expiresAtMs = epochMs(it.text("expiresAt")),
            )
        }

    override suspend fun join(code: String, name: String, ticket: String?): GroupResult<JoinedGroup> {
        val body = buildJsonObject {
            put("code", code)
            put("name", name)
            if (ticket != null) put("ticket", ticket)
        }
        return send(HttpMethod.Post, "/groups/join", null, body, success = 201) { JoinedGroup(seat(it), workout(it)) }
    }

    private suspend fun <T> send(
        method: HttpMethod,
        path: String,
        token: String?,
        body: JsonObject?,
        success: Int,
        read: (JsonObject) -> T,
    ): GroupResult<T> {
        val response: HttpResponse
        val text: String
        try {
            response = client.request("$baseUrl/api/v1$path") {
                this.method = method
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, GROUP_USER_AGENT)
                header("X-Group-Contract", GROUP_CONTRACT.toString())
                if (token != null) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header("X-Sync-Contract", SYNC_CONTRACT.toString())
                }
                if (body != null) setBody(ByteArrayContent(body.toString().encodeToByteArray(), ContentType.Application.Json))
            }
            text = response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return GroupResult.Failed(GroupProblem.OFFLINE)
        }
        if (response.status.value != success) return GroupResult.Failed(problem(response.status.value, text))
        return try {
            GroupResult.Ok(read(if (text.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(text).jsonObject))
        } catch (_: Exception) {
            GroupResult.Failed(GroupProblem.SERVER)
        }
    }

    private fun problem(status: Int, body: String): GroupProblem {
        val code = runCatching { Json.parseToJsonElement(body).jsonObject.text("code") }.getOrNull()
        return when {
            code == "groups_off" -> GroupProblem.OFF
            status == 401 -> GroupProblem.NOT_LINKED
            status == 403 -> GroupProblem.FORBIDDEN
            status == 404 -> GroupProblem.NOT_FOUND
            status == 422 -> GroupProblem.INVALID
            status == 426 -> GroupProblem.APP_TOO_OLD
            status == 429 -> GroupProblem.TOO_MANY
            else -> GroupProblem.SERVER
        }
    }

    private fun json(workout: GroupWorkoutRef) = buildJsonObject {
        when (workout) {
            is GroupWorkoutRef.Library -> put("libraryId", workout.id)
            is GroupWorkoutRef.Document -> put("document", Json.parseToJsonElement(workout.json))
            is GroupWorkoutRef.Game -> put("game", buildJsonObject {
                put("type", workout.type)
                workout.course?.let { put("course", it) }
                workout.level?.let { put("level", it) }
                workout.route?.let { put("route", it) }
                workout.measure?.let { put("measure", it) }
            })
        }
    }

    private fun workout(response: JsonObject): GroupWorkoutRef {
        val workout = response.getValue("workout").jsonObject
        (workout["game"] as? JsonObject)?.let { game ->
            return GroupWorkoutRef.Game(
                game.text("type"), (game["course"] as? JsonPrimitive)?.contentOrNull, (game["level"] as? JsonPrimitive)?.contentOrNull,
                (game["route"] as? JsonPrimitive)?.contentOrNull, (game["measure"] as? JsonPrimitive)?.contentOrNull,
            )
        }
        val id = (workout["libraryId"] as? JsonPrimitive)?.contentOrNull
        val document = workout["document"] as? JsonObject
        // the document is what everybody rows; the id alone only from an older server
        return if (document != null) GroupWorkoutRef.Document(document.toString(), id)
        else GroupWorkoutRef.Library(requireNotNull(id))
    }

    private fun seat(response: JsonObject) = GroupSeat(
        groupId = response.text("groupId"),
        memberId = response.text("memberId"),
        starterId = response.text("starterId"),
        ticket = response.text("ticket"),
        relayUrl = relayUrl(baseUrl, response.text("relayUrl")),
        expiresAtMs = epochMs(response.text("expiresAt")),
    )

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun epochMs(value: String): Long = Instant.parse(value).toEpochMilliseconds()
}

/**
 * The relay address the app uses: the one the server gave only when it is on the same host as the website and at least as protected, else the usual
 * path on the website's own host. So the app never connects anywhere else.
 */
internal fun relayUrl(baseUrl: String, offered: String): String {
    val secure = baseUrl.startsWith("https://")
    val host = baseUrl.substringAfter("://").substringBefore('/')
    val name = host.substringBefore(':')
    val match = Regex("(wss?)://([^/:?#@]+)(:[0-9]{1,5})?/[^?#@]*").matchEntire(offered)
    if (match != null && match.groupValues[2] == name && (match.groupValues[1] == "wss" || !secure)) return offered
    return (if (secure) "wss://" else "ws://") + host + "/groep/ws"
}
