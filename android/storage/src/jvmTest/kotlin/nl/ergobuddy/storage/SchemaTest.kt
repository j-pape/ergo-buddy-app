package nl.ergobuddy.storage

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The committed schema `schemas/nl.ergobuddy.storage.ErgoDatabase/1.json` must stay usable: a database created from it (as an installed v1 app would
 * have it) opens with the current code after the migrations, and its data is readable. What the migration does in detail is in [MigrationTest].
 */
class SchemaTest {
    private val dbPath: Path = Files.createTempDirectory("ergo-schema").resolve("ergo.db")

    @get:Rule val helper = MigrationTestHelper(
        Paths.get("schemas"), dbPath, BundledSQLiteDriver(), ErgoDatabase::class, { ErgoDatabaseConstructor.initialize() },
    )

    @Test fun aDatabaseCreatedFromSchemaOneOpensAndIsReadable() = runTest {
        val old = helper.createDatabase(1)
        old.execSQL("INSERT INTO profile (id, name, birthYear, weightKg, heightCm, hrZoneMethod, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 78.0, 172, 'PERCENT_MAX', 5, 1)")
        old.execSQL("INSERT INTO sessions (workoutName, startedAt, durationS, ftpEstimated, completed) VALUES ('Oud', 1000, 60, 0, 1)")
        old.close()
        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            assertEquals("Sanne", db.profile().get()?.name)
            assertEquals("Oud", db.sessions().get(1)?.workoutName)
            assertEquals(2L, db.sessions().insertWithBlocks(db.sessions().get(1)!!.copy(id = 0, workoutName = "Nieuw", uuid = "nieuw"), emptyList()))
        } finally { db.close() }
    }
}
