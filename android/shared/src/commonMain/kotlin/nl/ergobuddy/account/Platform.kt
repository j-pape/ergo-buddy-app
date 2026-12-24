// What the HTTP client needs from each platform.
package nl.ergobuddy.account

import io.ktor.client.engine.HttpClientEngine

internal expect fun httpEngine(): HttpClientEngine

internal expect fun gzip(bytes: ByteArray): ByteArray
