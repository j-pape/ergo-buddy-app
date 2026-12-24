package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Version 3: what a plan for a long-distance race needs. Only new empty columns, so every stored plan stays as it was. */
object Migration2To3 : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        for (column in listOf("turnOnMinutes", "turnOffMinutes", "longDay", "longDayMinutes", "raceStartMinute")) {
            connection.execSQL("ALTER TABLE `plans` ADD COLUMN `$column` INTEGER")
        }
    }
}
