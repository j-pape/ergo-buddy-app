package nl.ergobuddy.account

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import okio.Buffer
import okio.GzipSink
import okio.buffer
import okio.use

internal actual fun httpEngine(): HttpClientEngine = Darwin.create()

internal actual fun gzip(bytes: ByteArray): ByteArray = Buffer().also { out -> GzipSink(out).buffer().use { it.write(bytes) } }.readByteArray()
