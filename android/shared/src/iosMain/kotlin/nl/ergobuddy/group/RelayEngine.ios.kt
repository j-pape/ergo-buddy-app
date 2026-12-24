package nl.ergobuddy.group

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin

// The system's URLSession; it notices a lost network itself. Not built or tried on a device yet.
internal actual fun relayEngine(): HttpClientEngine = Darwin.create()
