package nl.ergobuddy.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Version 4: height may be left empty. SQLite cannot drop NOT NULL from a column, so the profile table is rebuilt; every value is copied as it is. */
object Migration3To4 : Migration(3, 4) {
    private const val COLUMNS = "`id`, `name`, `birthYear`, `sex`, `weightKg`, `heightCm`, `maxHr`, `restHr`, `ftpW`, `ftpTestedAt`, `hrZoneMethod`, " +
        "`powerZoneBounds`, `hrZoneBounds`, `createdAt`, `onboardingDone`"

    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE `profile_new` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `birthYear` INTEGER NOT NULL, `sex` TEXT, " +
                "`weightKg` REAL NOT NULL, `heightCm` INTEGER, `maxHr` INTEGER, `restHr` INTEGER, `ftpW` INTEGER, `ftpTestedAt` INTEGER, " +
                "`hrZoneMethod` TEXT NOT NULL, `powerZoneBounds` TEXT, `hrZoneBounds` TEXT, `createdAt` INTEGER NOT NULL, " +
                "`onboardingDone` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        connection.execSQL("INSERT INTO `profile_new` ($COLUMNS) SELECT $COLUMNS FROM `profile`")
        connection.execSQL("DROP TABLE `profile`")
        connection.execSQL("ALTER TABLE `profile_new` RENAME TO `profile`")
    }
}
