package nl.ergobuddy.usage

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.account.Response
import nl.ergobuddy.account.TestServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The report of the contract, and nothing that tells who sent it. */
class HttpUsageApiTest {
    @Test fun aReportIsOnePlainPostWithoutAnythingThatIdentifies() = runBlocking {
        TestServer { Response(204) }.use { server ->
            val api = HttpUsageApi(server.url)
            api.send(listOf(UsageCount(UsageEvent.GAME_STARTED, "bingo", 2), UsageCount(UsageEvent.WORKOUT_FINISHED, "own", 1)))
            val request = server.requests.single()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/usage", request.path)
            assertEquals("""{"v":1,"events":[{"event":"game_started","item":"bingo","count":2},{"event":"workout_finished","item":"own","count":1}]}""", request.body)
            assertTrue(request.headers["content-type"].orEmpty().startsWith("application/json"))
            assertEquals("Ergo-Buddy", request.headers["user-agent"], "a fixed plain agent: the one of the engine names the phone")
            assertNull(request.headers["authorization"])
            assertNull(request.headers["cookie"])
            assertNull(request.headers["x-app-version"])
            assertNull(request.headers["x-sync-contract"])
        }
    }

    @Test fun everyAnswerIsFineAndNoConnectionTooButSilentlyForTheCaller() = runBlocking {
        for (status in listOf(404, 413, 422, 429, 500)) {
            TestServer { Response(status) }.use { server -> HttpUsageApi(server.url).send(listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 1))) }
        }
        // nothing listens there: the tracker catches this, so that nothing more happens
        val failed = runCatching { HttpUsageApi("http://127.0.0.1:9").send(listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 1))) }
        assertTrue(failed.isFailure)
    }

    @Test fun aRequestRedirectedElsewhereIsNotFollowed() = runBlocking {
        TestServer { Response(302, headers = mapOf("Location" to "http://127.0.0.1:9/elsewhere")) }.use { server ->
            HttpUsageApi(server.url).send(listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 1)))
            assertEquals(1, server.requests.size)
        }
    }
}

/** Every outcome means "do not retry": a connection that dies or an answer that never comes is one request, not two. */
class HttpUsageApiRetryTest {
    private val counts = listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 1))

    /** A server that reads the request and then does what [after] says; [requests] is how many requests arrived. */
    private class RawServer(private val after: (java.net.Socket) -> Unit) : AutoCloseable {
        private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val url = "http://127.0.0.1:${socket.localPort}"
        private val thread = Thread {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                Thread {
                    runCatching {
                        val input = client.getInputStream()
                        val buffer = ByteArray(8192)
                        // the head and the body of one small request arrive in one or two reads
                        if (input.read(buffer) > 0) requests.incrementAndGet()
                        Thread.sleep(100)
                        if (input.available() > 0) input.read(buffer)
                        after(client)
                    }
                }.start()
            }
        }.apply { isDaemon = true; start() }

        override fun close() = socket.close()
    }

    @Test fun aConnectionThatIsClosedWithoutAnAnswerIsNotTriedAgain() = runBlocking {
        RawServer { it.close() }.use { server ->
            val failed = runCatching { HttpUsageApi(server.url).send(counts) }
            assertTrue(failed.isFailure)
            Thread.sleep(500)
            assertEquals(1, server.requests.get())
        }
    }

    @Test fun anAnswerThatNeverComesIsNotTriedAgain() = runBlocking {
        RawServer { Thread.sleep(3_000) }.use { server ->
            val failed = runCatching { HttpUsageApi(server.url, socketMs = 500).send(counts) }
            assertTrue(failed.isFailure)
            Thread.sleep(500)
            assertEquals(1, server.requests.get())
        }
    }

    @Test fun theRequestAsksForNoReusedConnection() = runBlocking {
        TestServer { Response(204) }.use { server ->
            HttpUsageApi(server.url).send(counts)
            assertEquals("close", server.requests.single().headers["connection"])
        }
    }
}
