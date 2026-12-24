package nl.ergobuddy.account

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.android.Android
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

internal actual fun httpEngine(): HttpClientEngine = Android.create()

internal actual fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
