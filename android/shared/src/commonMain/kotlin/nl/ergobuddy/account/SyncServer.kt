package nl.ergobuddy.account

/**
 * Where the app synchronises to. Fixed to ergo-buddy.nl; only a debug build can be pointed elsewhere (for a local test server), and plain HTTP is
 * only accepted for the phone itself and for the host of an emulator.
 */
object SyncServer {
    const val DEFAULT = "https://ergo-buddy.nl"

    private val local = Regex("http://(localhost|127\\.0\\.0\\.1|10\\.0\\.2\\.2)(:[0-9]{1,5})?")
    private val secure = Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?")

    /** [override] is used only when [debug] and it is an acceptable address; else [DEFAULT]. */
    fun baseUrl(override: String?, debug: Boolean): String {
        val url = override?.trim()?.removeSuffix("/")
        return if (debug && url != null && (local.matches(url) || secure.matches(url))) url else DEFAULT
    }
}
