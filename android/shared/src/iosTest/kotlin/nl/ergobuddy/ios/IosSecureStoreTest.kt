package nl.ergobuddy.ios

import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The token store over a fake Keychain (the real one is in Swift). */
class IosSecureStoreTest {
    private class Fake(var accept: Boolean = true) : IosSecureStoreBackend {
        val items = HashMap<String, String>()
        override fun read(key: String): String? = items[key]
        override fun write(key: String, value: String): Boolean { if (accept) items[key] = value; return accept }
        override fun delete(key: String): Boolean { items.remove(key); return true }
    }

    @AfterTest fun uninstall() { SecureStoreBridge.backend = null }

    @Test fun theTokenIsWrittenReadAndCleared() = runBlocking {
        SecureStoreBridge.backend = Fake()
        val store = KeychainTokenStore()
        assertNull(store.read())
        store.write("abc")
        assertEquals("abc", store.read())
        store.clear()
        assertNull(store.read())
    }

    @Test fun aKeychainThatRefusesIsAnError() = runBlocking {
        SecureStoreBridge.backend = Fake(accept = false)
        assertFailsWith<IllegalStateException> { KeychainTokenStore().write("abc") }
        Unit
    }

    @Test fun withoutTheBridgeNothingIsStored() = runBlocking {
        SecureStoreBridge.backend = null
        assertNull(KeychainTokenStore().read())
        assertFailsWith<IllegalStateException> { KeychainTokenStore().write("abc") }
        Unit
    }
}
