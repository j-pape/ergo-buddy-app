package nl.ergobuddy.storage.sync

import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class TokenStoreTest {
    private val fs = FakeFileSystem()
    private val file = "/no-backup/sync-token".toPath()

    /** Stands in for the Keystore key: XOR with a key that can be destroyed. */
    private class Cipher : TokenCipher {
        var key: Byte? = 42
        override fun encrypt(plain: ByteArray) = byteArrayOf(key ?: 42.also { key = 42 }.toByte()) + ByteArray(plain.size) { (plain[it].toInt() xor 42).toByte() }
        override fun decrypt(sealed: ByteArray): ByteArray {
            check(sealed.first() == key) { "another key" }
            return ByteArray(sealed.size - 1) { (sealed[it + 1].toInt() xor 42).toByte() }
        }
        override fun destroy() { key = null }
    }

    @Test fun theTokenIsStoredEncryptedAndClearingRemovesFileAndKey() = runTest {
        val cipher = Cipher()
        val store = EncryptedTokenStore(fs, file, cipher)
        assertNull(store.read())
        store.write("secret-token")
        assertFalse("secret-token" in fs.read(file) { readUtf8() })
        assertEquals("secret-token", store.read())
        store.write("second")
        assertEquals("second", store.read())
        store.clear()
        assertFalse(fs.exists(file))
        assertNull(cipher.key)
        fs.checkNoOpenFiles()
    }

    @Test fun aFileThatCannotBeDecryptedMeansNoToken() = runTest {
        val cipher = Cipher()
        val store = EncryptedTokenStore(fs, file, cipher)
        store.write("secret-token")
        cipher.key = 7
        assertNull(store.read())
        assertFalse(fs.exists(file), "the stale file goes")
        assertNull(cipher.key, "and the key with it")
        store.write("new")
        assertEquals("new", store.read())
    }

    @Test fun aKeyThatCanNoLongerEncryptIsReplaced() = runTest {
        var bad = true
        val cipher = object : TokenCipher {
            override fun encrypt(plain: ByteArray) = if (bad) error("bad key") else plain
            override fun decrypt(sealed: ByteArray) = sealed
            override fun destroy() { bad = false }
        }
        val store = EncryptedTokenStore(fs, file, cipher)
        store.write("token")
        assertEquals("token", store.read())
    }
}
