package nl.ergobuddy.ios

import nl.ergobuddy.storage.sync.TokenStore

/** What the Swift side does with the Keychain (`iosApp/Sources/Security/KeychainBackend.swift`): text under a key, this device only, readable after the first unlock. */
interface IosSecureStoreBackend {
    fun read(key: String): String?
    fun write(key: String, value: String): Boolean
    fun delete(key: String): Boolean
}

/** Where the Swift side puts its Keychain (`SecureStoreBridge.shared.backend = KeychainBackend()`). */
object SecureStoreBridge {
    var backend: IosSecureStoreBackend? = null
}

/**
 * The account token in the iOS Keychain (the iOS counterpart of the encrypted file with a key in the Android Keystore). Without the bridge (tests) the token is not
 * stored at all: [write] fails, so linking an account says so instead of pretending.
 */
internal class KeychainTokenStore(private val key: String = "sync-token") : TokenStore {
    override suspend fun read(): String? = SecureStoreBridge.backend?.read(key)

    override suspend fun write(token: String) {
        val store = checkNotNull(SecureStoreBridge.backend) { "no secure store" }
        check(store.write(key, token)) { "the token could not be stored in the Keychain" }
    }

    override suspend fun clear() { SecureStoreBridge.backend?.delete(key) }
}
