package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Version 6: what a game (the race) leaves on a session, as JSON. Existing sessions get null. */
object Migration5To6 : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `game` TEXT")
    }
}
