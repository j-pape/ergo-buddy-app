package nl.ergobuddy.account

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import nl.ergobuddy.storage.sync.ApiResult
import nl.ergobuddy.storage.sync.ChangesPage
import nl.ergobuddy.storage.sync.FavoriteChange
import nl.ergobuddy.storage.sync.LinkRequest
import nl.ergobuddy.storage.sync.LinkResponse
import nl.ergobuddy.storage.sync.ProfileSnapshot
import nl.ergobuddy.storage.sync.SYNC_CONTRACT
import nl.ergobuddy.storage.sync.SchedulePut
import nl.ergobuddy.storage.sync.ScheduleSaved
import nl.ergobuddy.storage.sync.SessionUpload
import nl.ergobuddy.storage.sync.SyncApi

/** Time limits of one request. */
data class HttpLimits(val connectMs: Long = 10_000, val socketMs: Long = 30_000, val requestMs: Long = 90_000)

/**
 * [SyncApi] over HTTP, as in the sync contract (examples in `contracts/sync/examples`). Redirects are not followed, so the token never goes to another address. Nothing is
 * logged: no logging plugin, and no token or body ends up in a message. A request is only made when one of the functions is called.
 */
class HttpSyncApi(
    private val baseUrl: String,
    engine: HttpClientEngine,
    limits: HttpLimits = HttpLimits(),
    /** Sent as `X-App-Version` on every `/sync` request: the server only hands schedules to an app that knows them. */
    private val appVersion: String? = null,
) : SyncApi {
    constructor(baseUrl: String, limits: HttpLimits = HttpLimits(), appVersion: String? = null) : this(baseUrl, httpEngine(), limits, appVersion)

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

    override suspend fun link(request: LinkRequest): ApiResult<LinkResponse> =
        send(HttpMethod.Post, "/sync/link", null, SyncJson.link(request), success = 201, read = SyncJson::linkResponse)

    override suspend fun unlink(token: String): ApiResult<Unit> = send(HttpMethod.Delete, "/sync/link", token, success = 204) {}

    /** The only body sent compressed: it holds the series per second. */
    override suspend fun putSession(token: String, id: String, session: SessionUpload): ApiResult<Unit> =
        send(HttpMethod.Put, "/sync/sessions/$id", token, SyncJson.session(session), compress = true, success = 200, alsoSuccess = 201) {}

    override suspend fun deleteSession(token: String, id: String): ApiResult<Unit> =
        send(HttpMethod.Delete, "/sync/sessions/$id", token, success = 204) {}

    override suspend fun putProfile(token: String, profile: ProfileSnapshot): ApiResult<Unit> =
        send(HttpMethod.Put, "/sync/profile", token, SyncJson.profile(profile), success = 204) {}

    override suspend fun putFavorites(token: String, changes: List<FavoriteChange>): ApiResult<Unit> =
        send(HttpMethod.Put, "/sync/favorites", token, SyncJson.favorites(changes), success = 204) {}

    override suspend fun changes(token: String, cursor: String?, limit: Int): ApiResult<ChangesPage> {
        val query = buildMap {
            if (cursor != null) put("cursor", cursor)
            put("limit", limit.toString())
        }
        return send(HttpMethod.Get, "/sync/changes", token, query = query, success = 200, read = SyncJson::changes)
    }

    override suspend fun putSchedule(token: String, id: String, put: SchedulePut): ApiResult<ScheduleSaved> =
        send(HttpMethod.Put, "/sync/schedules/$id", token, SyncJson.schedulePut(put), compress = true, success = 200, read = SyncJson::scheduleSaved)

    override suspend fun deleteSchedule(token: String, id: String): ApiResult<Unit> =
        send(HttpMethod.Delete, "/sync/schedules/$id", token, success = 204) {}

    /**
     * The error code, or null. `HttpURLConnection` (also Android's) gives up on a 401 for a request that was sent with a body: the body, or the whole
     * answer, is lost. A revoked token is still recognised: every sync starts with the pull, a plain GET, where it does arrive.
     */
    private suspend fun errorBody(response: HttpResponse): String? = try {
        response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun <T> send(
        method: HttpMethod,
        path: String,
        token: String?,
        body: JsonObject? = null,
        compress: Boolean = false,
        query: Map<String, String> = emptyMap(),
        success: Int,
        alsoSuccess: Int = success,
        read: (String) -> T,
    ): ApiResult<T> = try {
        val response = client.request("$baseUrl/api/v1$path") {
            this.method = method
            query.forEach { (name, value) -> parameter(name, value) }
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            header("X-Sync-Contract", SYNC_CONTRACT.toString())
            if (appVersion != null && path.startsWith("/sync") && !(path == "/sync/link" && method == HttpMethod.Post)) header("X-App-Version", appVersion.take(20))
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            if (body != null) {
                var bytes = body.toString().encodeToByteArray()
                if (compress) {
                    bytes = gzip(bytes)
                    header(HttpHeaders.ContentEncoding, "gzip")
                }
                setBody(ByteArrayContent(bytes, ContentType.Application.Json))
            }
        }
        val status = response.status.value
        if (status == success || status == alsoSuccess) {
            val text = if (status == 204) "" else response.bodyAsText()
            ApiResult.Success(read(text))
        } else {
            val text = errorBody(response)
            val (currentVersion, owner) = if (status == 409 && text != null) SyncJson.refusal(text) else (null to null)
            ApiResult.Failure(status, text?.let { SyncJson.errorCode(it) }, response.headers[HttpHeaders.RetryAfter]?.toIntOrNull(), currentVersion, owner)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // no connection, a time limit, or an answer that is not what the contract says: try again later
        ApiResult.Failure(null)
    }
}
