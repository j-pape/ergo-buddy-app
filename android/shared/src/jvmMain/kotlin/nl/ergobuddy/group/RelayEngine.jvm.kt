package nl.ergobuddy.group

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit

internal actual fun relayEngine(): HttpClientEngine = OkHttp.create {
    config {
        pingInterval(RELAY_PING_SECONDS.toLong(), TimeUnit.SECONDS)
        retryOnConnectionFailure(false)
    }
}
