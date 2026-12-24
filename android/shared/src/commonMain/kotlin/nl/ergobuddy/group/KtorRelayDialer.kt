package nl.ergobuddy.group

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The engine of the relay connection: one that can do WebSockets and notices a connection that silently died (it pings every
 * [RELAY_PING_SECONDS]).
 */
internal expect fun relayEngine(): HttpClientEngine

internal const val RELAY_PING_SECONDS = 10

/** [RelayDialer] over Ktor. The ticket travels in a header, never in the address; nothing is logged. */
class KtorRelayDialer(engine: HttpClientEngine, private val connectTimeoutMs: Long = 10_000) : RelayDialer {
    constructor() : this(relayEngine())

    private val client = HttpClient(engine) {
        followRedirects = false
        // no frame size limit: the OkHttp engine does not take one; the relay's messages are at most a few hundred bytes
        install(WebSockets)
    }

    fun close() = client.close()

    override suspend fun dial(url: String, ticket: String): Dial = try {
        val session = withTimeout(connectTimeoutMs) {
            client.webSocketSession(url) {
                header(HttpHeaders.Authorization, "Bearer $ticket")
                header(HttpHeaders.UserAgent, GROUP_USER_AGENT)
            }
        }
        Dial.Open(Link(session))
    } catch (_: TimeoutCancellationException) {
        Dial.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // the engines only say in words which status the handshake got
        if (generateSequence<Throwable>(e) { it.cause }.any { "401" in it.message.orEmpty() }) Dial.TicketRefused else Dial.Failed
    }

    private class Link(private val session: DefaultClientWebSocketSession) : RelayLink {
        override suspend fun receive(): ByteArray? = try {
            var bytes: ByteArray? = null
            while (bytes == null) {
                val frame = session.incoming.receive()
                if (frame is Frame.Binary) bytes = frame.readBytes()
            }
            bytes
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        override fun send(bytes: ByteArray) {
            session.outgoing.trySend(Frame.Binary(true, bytes))
        }

        override suspend fun closeCode(): Int? = try {
            withTimeoutOrNull(CLOSE_WAIT_MS) { session.closeReason.await() }?.code?.toInt()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        override suspend fun close() {
            try {
                withTimeoutOrNull(CLOSE_WAIT_MS) { session.close(CloseReason(CloseReason.Codes.NORMAL, "")) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // gone already
            }
        }
    }

    private companion object {
        const val CLOSE_WAIT_MS = 2_000L
    }
}
