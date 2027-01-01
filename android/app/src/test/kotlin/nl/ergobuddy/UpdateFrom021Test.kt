package nl.ergobuddy

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import org.json.JSONObject
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.Migrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Updating from the first tester version (0.2.1, database schema 3) to the current version (schema 7): a database with a row in EVERY table, as made from the exported
 * schema of version 3, is opened with the migrations of the app. Every row must still be there with its values, and the height may now be empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateFrom021Test {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val schema3 = JSONObject(File("../storage/schemas/nl.ergobuddy.storage.ErgoDatabase/3.json").readText()).getJSONObject("database").getJSONArray("entities")

    /** One row for every table except the profile: a value per column by its type (the key columns get 1), so that every NOT NULL column is filled. */
    private fun SQLiteDatabase.oneRowInEveryOtherTable() {
        for (i in 0 until schema3.length()) {
            val entity = schema3.getJSONObject(i)
            val table = entity.getString("tableName")
            if (table == "profile") continue
            val fields = entity.getJSONArray("fields")
            val columns = (0 until fields.length()).map { fields.getJSONObject(it) }
            val values = columns.joinToString(", ") { f ->
                when (f.getString("affinity")) {
                    "INTEGER" -> "1"
                    "REAL" -> "1.5"
                    else -> "'v-$table-${f.getString("columnName")}'"
                }
            }
            execSQL("INSERT INTO `$table` (${columns.joinToString(", ") { "`${it.getString("columnName")}`" }}) VALUES ($values)")
        }
    }

    @Test
    fun everyTableKeepsItsRowsWhenUpdatingFromTheFirstTesterVersion() {
        val name = context.oldDatabase(3) {
            execSQL(
                "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                    "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', '[1,2]', '[3,4]', 5, 1)",
            )
            oneRowInEveryOtherTable()
        }
        val tables = (0 until schema3.length()).map { schema3.getJSONObject(it).getString("tableName") }
        assertEquals("the test covers every table of version 3", 13, tables.size)
        val db = Room.databaseBuilder(context, ErgoDatabase::class.java, name).addMigrations(*Migrations.ALL).build()
        try {
            val sql = db.openHelper.writableDatabase // opening runs the migrations and Room checks the result against version 7
            assertEquals(7, sql.version)
            for (table in tables) sql.query("SELECT COUNT(*) FROM `$table`").use { c -> c.moveToFirst(); assertEquals("rows in $table", 1, c.getInt(0)) }
            sql.query("SELECT name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, hrZoneBounds, onboardingDone FROM profile").use { c ->
                c.moveToFirst()
                assertEquals(listOf("Sanne", "1986", "VROUW", "78.5", "172", "185", "52", "200", "5", "KARVONEN", "[1,2]", "[3,4]", "1"), (0 until 13).map { c.getString(it) })
            }
            sql.query("SELECT workoutId, uuid FROM sessions").use { c -> c.moveToFirst(); assertEquals("v-sessions-workoutId", c.getString(0)) }
            // version 6: the game column is there and empty for the session that was already stored
            sql.query("SELECT game FROM sessions").use { c -> c.moveToFirst(); assertTrue("an old session has no game", c.isNull(0)) }
            sql.query("SELECT status FROM sync_account").use { c -> c.moveToFirst(); assertEquals("v-sync_account-status", c.getString(0)) }
            // the new freedom of version 4: no height
            sql.execSQL("UPDATE profile SET heightCm = NULL")
            sql.query("SELECT heightCm FROM profile").use { c -> c.moveToFirst(); assertNull(if (c.isNull(0)) null else c.getInt(0)) }
        } finally { db.close() }
    }
}
