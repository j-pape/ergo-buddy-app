package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 2: stable ids, what recorded a session, and the tables for favourites, custom and shared workouts, fitness measurements, training plans,
 * the test suggestion state and sync. Existing data is only added to.
 *
 * Sessions from version 1 get a UUIDv7 made from their start time and random bits. Whether they were a demo cannot be told from what version 1 stored,
 * so `demo` stays null ("unknown"). Which ones were FTP tests follows from the workout.
 */
object Migration1To2 : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        STATEMENTS.forEach { connection.execSQL(it) }
    }

    private const val NEW_UUID =
        "substr(printf('%012x', startedAt), 1, 8) || '-' || substr(printf('%012x', startedAt), 9, 4) || '-7' || " +
            "substr(lower(hex(randomblob(2))), 2, 3) || '-' || substr('89ab', 1 + (random() & 3), 1) || " +
            "substr(lower(hex(randomblob(2))), 2, 3) || '-' || lower(hex(randomblob(6)))"

    private val STATEMENTS = listOf(
        "ALTER TABLE `sessions` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE `sessions` ADD COLUMN `demo` INTEGER",
        "ALTER TABLE `sessions` ADD COLUMN `machineKind` TEXT",
        "ALTER TABLE `sessions` ADD COLUMN `machineId` TEXT",
        "ALTER TABLE `sessions` ADD COLUMN `heartRateSource` TEXT",
        "ALTER TABLE `sessions` ADD COLUMN `ftpTest` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `sessions` SET `uuid` = $NEW_UUID",
        "UPDATE `sessions` SET `ftpTest` = 1 WHERE `workoutId` IN ('ramp-test', 'ftp-test-20')",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_sessions_uuid` ON `sessions` (`uuid`)",
        "CREATE TABLE IF NOT EXISTS `favorites` (`workoutId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`workoutId`))",
        "CREATE TABLE IF NOT EXISTS `custom_workouts` (`id` TEXT NOT NULL, `origin` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT, " +
            "`sharedBy` TEXT, `version` INTEGER NOT NULL, `schemaVersion` INTEGER NOT NULL, `document` TEXT NOT NULL, `accountId` TEXT, " +
            "`shareCode` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `fitness_measurements` (`sessionId` INTEGER NOT NULL, `timeMs` INTEGER NOT NULL, `machine` TEXT NOT NULL, " +
            "`heartRateSource` TEXT NOT NULL, `avgPowerW` REAL NOT NULL, `avgHeartRate` REAL NOT NULL, `avgSpm` REAL, `ftpW` INTEGER NOT NULL, " +
            "`blockIndex` INTEGER NOT NULL, PRIMARY KEY(`sessionId`), " +
            "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `plans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
            "`goal` TEXT NOT NULL, `weeks` INTEGER, `perWeek` INTEGER NOT NULL, `maxMinutes` INTEGER NOT NULL, `level` TEXT NOT NULL, " +
            "`startEpochDay` INTEGER NOT NULL, `fixedDays` TEXT NOT NULL, `raceEpochDay` INTEGER, `raceDistanceM` INTEGER, `ftpAtStartW` INTEGER, " +
            "`pausedSince` INTEGER, `missedAnsweredThrough` INTEGER, `revision` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `plan_weeks` (`planId` INTEGER NOT NULL, `number` INTEGER NOT NULL, `mondays` TEXT NOT NULL, " +
            "`kind` TEXT NOT NULL, `skipped` INTEGER NOT NULL, PRIMARY KEY(`planId`, `number`), " +
            "FOREIGN KEY(`planId`) REFERENCES `plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `planned_workouts` (`planId` INTEGER NOT NULL, `weekNumber` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
            "`workoutKey` TEXT NOT NULL, `workoutId` TEXT NOT NULL, `weekday` INTEGER, `importance` TEXT NOT NULL, `stimulus` TEXT NOT NULL, " +
            "`load` INTEGER NOT NULL, PRIMARY KEY(`planId`, `weekNumber`, `position`), " +
            "FOREIGN KEY(`planId`, `weekNumber`) REFERENCES `plan_weeks`(`planId`, `number`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS `sync_account` (`id` INTEGER NOT NULL, `installationId` TEXT NOT NULL, `status` TEXT NOT NULL, " +
            "`accountId` TEXT, `accountName` TEXT, `deviceId` TEXT, `linkedAt` INTEGER, `heartRateConsent` INTEGER NOT NULL, `cursor` TEXT, " +
            "`cursorContract` INTEGER NOT NULL, `lastSyncAt` INTEGER, `lastError` TEXT, `failures` INTEGER NOT NULL, " +
            "`notBefore` INTEGER NOT NULL, `upgradeBlockedVersion` TEXT, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `sync_items` (`accountId` TEXT NOT NULL, `kind` TEXT NOT NULL, `entityId` TEXT NOT NULL, " +
            "`state` TEXT NOT NULL, `mayBeOnServer` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, `nextAttemptAt` INTEGER NOT NULL, " +
            "`lastError` TEXT, `rejectedByVersion` TEXT, `sentValue` TEXT, PRIMARY KEY(`accountId`, `kind`, `entityId`))",
        "CREATE INDEX IF NOT EXISTS `index_sync_items_kind_entityId` ON `sync_items` (`kind`, `entityId`)",
        "CREATE TABLE IF NOT EXISTS `test_advice` (`id` INTEGER NOT NULL, `comparisonSinceMs` INTEGER, `quietUntilMs` INTEGER, " +
            "`testPlanned` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    )
}
