package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 7: the energy a session generated (Wh), the version of the rule that computed it (0 = not yet: the app fills it in the background) and the
 * comparison shown with it. Additive only: nothing that exists changes.
 */
object Migration6To7 : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `energyWh` REAL")
        connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `energyVersion` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `sessions` ADD COLUMN `comparisonId` TEXT")
    }
}
