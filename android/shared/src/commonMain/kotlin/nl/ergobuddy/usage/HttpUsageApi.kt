package nl.ergobuddy.usage

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import nl.ergobuddy.account.httpEngine

/**
 * The report of the usage counts to `POST /api/v1/usage`. Nothing identifies the sender: no `Authorization`, no cookies (the client has none), no id, and a fixed
 * plain `User-Agent` instead of the one of the engine, which names the phone. Redirects are not followed. The answer is not used.
 */
class HttpUsageApi(private val baseUrl: String, engine: HttpClientEngine = httpEngine()) : UsageApi {
    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 15_000
            requestTimeoutMillis = 30_000
        }
    }

    override suspend fun send(counts: List<UsageCount>) {
        client.post("$baseUrl/api/v1/usage") {
            header(HttpHeaders.UserAgent, USER_AGENT)
            setBody(ByteArrayContent(UsageReport.json(counts).encodeToByteArray(), ContentType.Application.Json))
        }
    }

    companion object {
        const val USER_AGENT = "Ergo-Buddy"
    }
}
