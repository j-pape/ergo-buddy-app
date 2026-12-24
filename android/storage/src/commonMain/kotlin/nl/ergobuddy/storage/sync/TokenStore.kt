package nl.ergobuddy.storage.sync

/**
 * Where the device token lives. Never the database or a preference in plain text: on Android a file encrypted with a key in the Android Keystore,
 * on iOS the Keychain (both come with the HTTP client).
 */
interface TokenStore {
    /** Null when there is no token, or it can no longer be decrypted. */
    suspend fun read(): String?

    suspend fun write(token: String)

    suspend fun clear()
}

/** For an app without a linked account feature: never holds a token. */
object NoTokenStore : TokenStore {
    override suspend fun read(): String? = null

    override suspend fun write(token: String): Unit = error("This build cannot link an account")

    override suspend fun clear() = Unit
}
