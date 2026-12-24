package nl.ergobuddy.group

/** One open connection to the relay. */
interface RelayLink {
    /** The next message, or null when the connection is gone. */
    suspend fun receive(): ByteArray?

    /** Queued and sent in order; dropped when the connection is gone. */
    fun send(bytes: ByteArray)

    /** The close code the relay gave, null when the connection just broke. Only after [receive] returned null. */
    suspend fun closeCode(): Int?

    /** Sends what is queued and closes. */
    suspend fun close()
}

sealed interface Dial {
    data class Open(val link: RelayLink) : Dial

    /** The ticket is missing, wrong or expired (HTTP 401). */
    data object TicketRefused : Dial

    /** No connection: no network, relay down or full. */
    data object Failed : Dial
}

/** Opens connections to the relay; the platform part of the transport. */
fun interface RelayDialer {
    suspend fun dial(url: String, ticket: String): Dial
}
