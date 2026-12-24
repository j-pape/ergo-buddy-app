package nl.ergobuddy.account

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

data class Request(val method: String, val path: String, val query: String?, val headers: Map<String, String>, val rawBody: ByteArray) {
    /** The body as text, unpacked when it was sent gzip compressed. */
    val body: String get() = if (headers["content-encoding"] == "gzip") GZIPInputStream(rawBody.inputStream()).readBytes().decodeToString() else rawBody.decodeToString()

    val json: JsonElement get() = Json.parseToJsonElement(body)
}

data class Response(val status: Int, val body: String = "", val headers: Map<String, String> = emptyMap(), val delayMs: Long = 0)

/** A small HTTP server on the loopback address that records what it gets and answers what [answer] says. */
class TestServer(var answer: (Request) -> Response = { Response(204) }) : AutoCloseable {
    val requests = CopyOnWriteArrayList<Request>()
    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val headers = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.joinToString(",") }
            val request = Request(exchange.requestMethod, exchange.requestURI.path, exchange.requestURI.rawQuery, headers, exchange.requestBody.readBytes())
            requests += request
            val response = answer(request)
            if (response.delayMs > 0) Thread.sleep(response.delayMs)
            val bytes = response.body.encodeToByteArray()
            response.headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            runCatching {
                exchange.sendResponseHeaders(response.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
                exchange.close()
            }
        }
        executor = this@TestServer.executor
        start()
    }

    val url = "http://127.0.0.1:${server.address.port}"

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }
}

/** The example files of the contract (mounted at /contracts in the build container, next to android/ in a checkout). */
fun contractExample(name: String): String {
    var dir: File? = File("").absoluteFile
    while (dir != null) {
        val file = File(dir, "contracts/sync/examples/$name")
        if (file.exists()) return file.readText()
        dir = dir.parentFile
    }
    error("contracts/sync/examples/$name not found")
}
