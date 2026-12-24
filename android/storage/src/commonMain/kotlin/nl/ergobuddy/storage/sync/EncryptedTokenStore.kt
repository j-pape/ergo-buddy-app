package nl.ergobuddy.storage.sync

import okio.FileSystem
import okio.Path

/** Encrypts the token with a key only this installation has (Android: a key in the Android Keystore). */
interface TokenCipher {
    fun encrypt(plain: ByteArray): ByteArray

    /** Throws when [sealed] was not made by this key (or is damaged). */
    fun decrypt(sealed: ByteArray): ByteArray

    /** Throws the key away. */
    fun destroy()
}

/** The token, encrypted, in a file of its own at [file]. The platform puts that file where backups do not look. */
class EncryptedTokenStore(private val fileSystem: FileSystem, private val file: Path, private val cipher: TokenCipher) : TokenStore {
    override suspend fun read(): String? {
        if (!fileSystem.exists(file)) return null
        val sealed = fileSystem.read(file) { readByteArray() }
        // a key that no longer fits or a damaged file means: link again, with a fresh key
        return runCatching { cipher.decrypt(sealed).decodeToString() }.getOrElse { clear(); null }
    }

    override suspend fun write(token: String) {
        val folder = file.parent!!
        fileSystem.createDirectories(folder)
        val tmp = folder / "${file.name}.tmp"
        // a key left in a bad state is replaced
        val sealed = runCatching { cipher.encrypt(token.encodeToByteArray()) }
            .getOrElse { cipher.destroy(); cipher.encrypt(token.encodeToByteArray()) }
        fileSystem.write(tmp) { write(sealed) }
        fileSystem.atomicMove(tmp, file)
    }

    override suspend fun clear() {
        fileSystem.delete(file, mustExist = false)
        // the file is gone; a key that cannot be removed must not get in the way
        runCatching { cipher.destroy() }
    }
}
