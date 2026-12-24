package nl.ergobuddy

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.SyncAccountEntity
import nl.ergobuddy.storage.appData
import nl.ergobuddy.storage.get
import nl.ergobuddy.storage.keystoreTokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.Cipher
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Stands in for the Android Keystore, which Robolectric does not have: keys by alias, in memory. */
private val keys = HashMap<String, Key>()

class FakeKeyStore : KeyStoreSpi() {
    override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
    override fun engineDeleteEntry(alias: String) { keys.remove(alias) }
    override fun engineContainsAlias(alias: String) = alias in keys
    override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys)
    override fun engineSize() = keys.size
    override fun engineIsKeyEntry(alias: String) = alias in keys
    override fun engineIsCertificateEntry(alias: String) = false
    override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
    override fun engineGetCertificate(alias: String): Certificate? = null
    override fun engineGetCertificateAlias(cert: Certificate?): String? = null
    override fun engineGetCreationDate(alias: String): Date? = null
    override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) { keys[alias] = key }
    override fun engineSetKeyEntry(alias: String, key: ByteArray?, chain: Array<out Certificate>?) = Unit
    override fun engineSetCertificateEntry(alias: String, cert: Certificate?) = Unit
    override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
}

class FakeKeyGenerator : KeyGeneratorSpi() {
    private var alias = ""
    override fun engineInit(random: SecureRandom?) = Unit
    override fun engineInit(params: AlgorithmParameterSpec, random: SecureRandom?) { alias = (params as KeyGenParameterSpec).keystoreAlias }
    override fun engineInit(keysize: Int, random: SecureRandom?) = Unit
    override fun engineGenerateKey(): SecretKey = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES").also { keys[alias] = it }
}

@Suppress("DEPRECATION")
private class FakeAndroidKeyStore : Provider("AndroidKeyStore", 1.0, "test") {
    init {
        put("KeyStore.AndroidKeyStore", FakeKeyStore::class.java.name)
        put("KeyGenerator.AES", FakeKeyGenerator::class.java.name)
    }
}

/**
 * An app update must keep the link with the account. This writes what the first build with the account (installed on a phone, 22 December 2026)
 * leaves behind, spelled out here on purpose: the Keystore alias, the file in `no_backup`, its format, the database name and schema 2. The app's own
 * code must read it, after the migrations to the current schema. Changing any of these needs a way over from the old form; do not just change this test.
 *
 * Robolectric has no Android Keystore and does not install packages: the real update on a phone is checked by hand.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UpdateKeepsLinkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun keystore() {
        Security.removeProvider("AndroidKeyStore")
        Security.addProvider(FakeAndroidKeyStore())
    }

    @Test fun aTokenAndSyncStateFromTheFirstAccountBuildAreStillThere() = runBlocking {
        // the Keystore entry and the token file: initialisation vector (12 bytes) and AES-256-GCM ciphertext with tag
        val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        keys["ergo-buddy-sync-token"] = key
        val iv = ByteArray(12) { (it + 1).toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        val file = File(context.noBackupFilesDir, "sync-token")
        file.writeBytes(iv + cipher.doFinal("device-token-of-the-link".toByteArray()))

        val state = SyncAccountEntity(
            installationId = "01a29ef0-2e63-7536-a979-51bba483c111", status = SyncAccountEntity.LINKED, accountId = "account-1", accountName = "Sanne",
            deviceId = "device-1", linkedAt = 1, heartRateConsent = true, cursor = "cursor-42", cursorContract = 1, lastSyncAt = 2,
        )
        context.oldDatabase(2, "ergo-buddy.db") {
            execSQL(
                "INSERT INTO sync_account (id, installationId, status, accountId, accountName, deviceId, linkedAt, heartRateConsent, cursor, " +
                    "cursorContract, lastSyncAt, lastError, failures, notBefore, upgradeBlockedVersion) VALUES (1, " +
                    "'01a29ef0-2e63-7536-a979-51bba483c111', 'LINKED', 'account-1', 'Sanne', 'device-1', 1, 1, 'cursor-42', 1, 2, NULL, 0, 0, NULL)",
            )
            execSQL(
                "INSERT INTO custom_workouts (id, origin, name, category, sharedBy, version, schemaVersion, document, accountId, shareCode, updatedAt) " +
                    "VALUES ('workout-1', 'OWN', 'Eigen', NULL, NULL, 1, 1, '{}', 'account-1', NULL, 1)",
            )
        }
        val database = ErgoDatabase.get(context)
        assertEquals(5, database.openHelper.readableDatabase.version)

        assertEquals("device-token-of-the-link", keystoreTokenStore(context).read())
        assertTrue("reading must not throw the link away", file.exists())
        assertEquals(state, database.sync().account())
        assertEquals(AccountStatus.State.LINKED, appData(context).account.status().state)
        assertEquals("Eigen", appData(context).workouts.all().single().name)
    }
}
