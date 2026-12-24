package nl.ergobuddy

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.SampleFile
import nl.ergobuddy.storage.get
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.sessionsRoot
import okio.FileSystem
import okio.buffer
import okio.use
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The database as the phone uses it: Room on Android's own SQLite (no bundled driver), which the JVM tests of `:storage` do not go through. A
 * version 1 database is made from the committed schema and filled, then opened by the app's own code. Robolectric provides Android's SQLite; its
 * version is newer than that of the oldest supported phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AndroidSqliteTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val samples = List(30) { SamplePoint(it + 1, 120, 118, 22, 143) }

    private fun createVersionOne() {
        val schema = JSONObject(File("../storage/schemas/nl.ergobuddy.storage.ErgoDatabase/1.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath(ErgoDatabase.NAME)
        file.parentFile!!.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val name = entity.getString("tableName")
            fun sql(text: String) = db.execSQL(text.replace("\${TABLE_NAME}", name))
            sql(entity.getString("createSql"))
            val indices = entity.optJSONArray("indices")
            for (j in 0 until (indices?.length() ?: 0)) sql(indices!!.getJSONObject(j).getString("createSql"))
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, hrZoneMethod, createdAt, onboardingDone) " +
                "VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 'PERCENT_MAX', 5, 1)",
        )
        val root = sessionsRoot(context)
        FileSystem.SYSTEM.createDirectories(root)
        for (i in 1..50) {
            val workout = if (i == 50) "ramp-test" else "duur-45"
            db.execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgSplitS, ftpEstimated, completed, samplesPath) " +
                    "VALUES ($i, '$workout', 'Duur 45 min', ${1_798_300_000_000 + i}, 2700, 9000, 151, 0, 1, 's$i.ebs')",
            )
            db.execSQL("INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS) VALUES ($i, 0, 'Warming-up', 'WARMUP', '', 600)")
            FileSystem.SYSTEM.sink(root / "s$i.ebs").buffer().use { SampleFile.write(it, samples) }
        }
        db.version = 1
        db.close()
    }

    @Test
    fun aVersionOneDatabaseIsMigratedAndTheNewCodeWorksOnIt() = runBlocking {
        createVersionOne()
        val db = ErgoDatabase.get(context)
        val data = AppData(db, FileSystem.SYSTEM, sessionsRoot(context))

        // the first query opens the database: migration and Room's check of the resulting schema
        val sessions = db.sessions().allEntities()
        assertEquals(50, sessions.size)
        assertEquals(50, sessions.map { it.uuid }.toSet().size)
        assertTrue(sessions.all { it.uuid.length == 36 && it.uuid[14] == '7' && it.uuid[19] in "89ab" && it.demo == null })
        assertEquals(listOf("ramp-test"), sessions.filter { it.ftpTest }.map { it.workoutId })
        assertEquals("Sanne", data.profile.get()?.name)
        assertEquals(samples, data.sessions.loadSamples(1))
        assertEquals(151, data.sessions.get(1)?.record?.avgSplitSec)

        // transactions that span DAOs, including rolling back (the preview of an import)
        val export = data.exportJson(1, "1")
        data.favorites.set("duur-45", true, 1)
        data.sessions.delete(2)
        val preview = data.previewImport(export) as ImportReport.Imported
        assertEquals(1, preview.added.values.sum())
        assertNull("a preview changes nothing", data.sessions.get(2))
        assertEquals(49, db.sessions().allEntities().size)
        data.importJson(export)
        assertEquals(50, db.sessions().allEntities().size)
        data.wipeAll()
        assertTrue(db.sessions().allEntities().isEmpty() && data.favorites.ids().isEmpty())
        db.close()
    }
}
