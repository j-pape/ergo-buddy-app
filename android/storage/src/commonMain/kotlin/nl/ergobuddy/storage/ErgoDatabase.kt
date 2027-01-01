package nl.ergobuddy.storage

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

/**
 * The local database (Room KMP/SQLite), version 7: profile, paired devices, sessions and their block results, favourites,
 * custom and shared workouts, fitness measurements, training plans, the test suggestion state and the sync state. The schema is exported to
 * `storage/schemas/` on every build (under version control). **Schema change procedure:** increase `version`, add a `Migration(n, n+1)` to [Migrations.ALL],
 * rebuild (the new schema file appears) and add a migration test; user data must survive updates. Never use destructive migration.
 *
 * Creating a database: Android `ErgoDatabase.get(context)` (androidMain, framework SQLite), iOS `openErgoDatabase()` (bundled SQLite), tests `inMemoryErgoDatabase()`.
 */
@Database(
    entities = [
        ProfileEntity::class, DeviceEntity::class, SessionEntity::class, SessionBlockEntity::class,
        FavoriteEntity::class, CustomWorkoutEntity::class, FitnessMeasurementEntity::class, PlanEntity::class, PlanWeekEntity::class,
        PlannedWorkoutEntity::class, PlanOwnWorkoutEntity::class, ScheduleEntity::class, SyncAccountEntity::class, SyncItemEntity::class, TestAdviceEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
@ConstructedBy(ErgoDatabaseConstructor::class)
abstract class ErgoDatabase : RoomDatabase() {
    abstract fun profile(): ProfileDao
    abstract fun devices(): DeviceDao
    abstract fun sessions(): SessionDao
    abstract fun favorites(): FavoriteDao
    abstract fun workouts(): CustomWorkoutDao
    abstract fun fitness(): FitnessDao
    abstract fun plans(): PlanDao
    abstract fun schedules(): ScheduleDao
    abstract fun sync(): SyncDao
    abstract fun testAdvice(): TestAdviceDao
    abstract fun transactions(): TransactionDao

    companion object {
        const val NAME = "ergo-buddy.db"
    }
}

/** Room generates the `actual` per platform (KSP); needed because Room KMP does not create the database via reflection. */
@Suppress("KotlinNoActualForExpect")
expect object ErgoDatabaseConstructor : RoomDatabaseConstructor<ErgoDatabase> {
    override fun initialize(): ErgoDatabase
}

/** Migrations between schema versions. */
object Migrations {
    val ALL: Array<androidx.room.migration.Migration> = arrayOf(Migration1To2, Migration2To3, Migration3To4, Migration4To5, Migration5To6, Migration6To7)
}
