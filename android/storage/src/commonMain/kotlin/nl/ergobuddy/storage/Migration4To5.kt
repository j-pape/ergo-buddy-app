package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 5: schedules that somebody else made. Only new columns with a value for what is there and one new table, so every stored plan (also one that
 * is running) stays as it was: it is a generated plan.
 */
object Migration4To5 : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `plans` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'GENERATED'")
        for (column in listOf("title TEXT", "remoteId TEXT", "remoteVersion INTEGER", "remoteState TEXT", "doneElsewhere TEXT")) {
            connection.execSQL("ALTER TABLE `plans` ADD COLUMN $column")
        }
        connection.execSQL("ALTER TABLE `planned_workouts` ADD COLUMN `note` TEXT")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `plan_own_workouts` (`planId` INTEGER NOT NULL, `workoutId` TEXT NOT NULL, `document` TEXT NOT NULL, " +
                "PRIMARY KEY(`planId`, `workoutId`), FOREIGN KEY(`planId`) REFERENCES `plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        connection.execSQL("ALTER TABLE `plan_weeks` ADD COLUMN `note` TEXT")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `schedules` (`remoteId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `version` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, `document` TEXT NOT NULL, `state` TEXT, `ownerDeviceId` TEXT, `receivedAt` INTEGER NOT NULL, PRIMARY KEY(`remoteId`))",
        )
        connection.execSQL("ALTER TABLE `sync_account` ADD COLUMN `schedulesConsent` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `sync_account` ADD COLUMN `cursorAppVersion` TEXT")
        connection.execSQL("ALTER TABLE `sync_account` ADD COLUMN `schedulesAsked` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `sync_account` ADD COLUMN `schedulesWipe` INTEGER NOT NULL DEFAULT 0")
    }
}
