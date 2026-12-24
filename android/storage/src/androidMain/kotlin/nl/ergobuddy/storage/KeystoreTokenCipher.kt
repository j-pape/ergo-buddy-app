package nl.ergobuddy.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import nl.ergobuddy.storage.sync.EncryptedTokenStore
import nl.ergobuddy.storage.sync.TokenCipher
import nl.ergobuddy.storage.sync.TokenStore
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val PROVIDER = "AndroidKeyStore"
private const val ALIAS = "ergo-buddy-sync-token"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

/** AES-256-GCM with a key that never leaves the Android Keystore. The stored form is the initialisation vector followed by the ciphertext. */
internal class KeystoreTokenCipher : TokenCipher {
    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(): SecretKey = keyStore().getKey(ALIAS, null) as SecretKey? ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    override fun destroy() {
        keyStore().deleteEntry(ALIAS)
    }
}

/** The device token in `noBackupFilesDir`: neither in cloud backups nor in a transfer to another phone, where its key would not be anyway. */
fun keystoreTokenStore(context: Context): TokenStore =
    EncryptedTokenStore(FileSystem.SYSTEM, context.noBackupFilesDir.resolve("sync-token").toOkioPath(), KeystoreTokenCipher())
