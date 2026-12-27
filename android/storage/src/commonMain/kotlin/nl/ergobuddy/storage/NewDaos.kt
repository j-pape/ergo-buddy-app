package nl.ergobuddy.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Runs DAO calls of several DAOs as one transaction: an exception rolls everything back. */
@Dao
interface TransactionDao {
    @Transaction
    suspend fun run(block: suspend () -> Unit) {
        block()
    }
}

@Dao
interface FavoriteDao {
    @Query("SELECT workoutId FROM favorites ORDER BY createdAt")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT * FROM favorites ORDER BY createdAt")
    suspend fun all(): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE workoutId = :workoutId")
    suspend fun delete(workoutId: String)

    @Query("DELETE FROM favorites")
    suspend fun deleteAll()
}

@Dao
interface CustomWorkoutDao {
    @Query("SELECT * FROM custom_workouts ORDER BY name")
    fun observeAll(): Flow<List<CustomWorkoutEntity>>

    @Query("SELECT * FROM custom_workouts ORDER BY id")
    suspend fun all(): List<CustomWorkoutEntity>

    @Query("SELECT * FROM custom_workouts WHERE id = :id")
    suspend fun get(id: String): CustomWorkoutEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workout: CustomWorkoutEntity)

    @Query("DELETE FROM custom_workouts WHERE id = :id")
    suspend fun delete(id: String)

    /** A deletion on the server: only workouts that came from that account. */
    @Query("DELETE FROM custom_workouts WHERE id = :id AND accountId = :accountId")
    suspend fun deleteOfAccount(id: String, accountId: String)

    @Query("DELETE FROM custom_workouts")
    suspend fun deleteAll()
}

@Dao
interface FitnessDao {
    @Query("SELECT * FROM fitness_measurements ORDER BY timeMs")
    suspend fun all(): List<FitnessMeasurementEntity>

    @Query("SELECT * FROM fitness_measurements WHERE sessionId = :sessionId")
    suspend fun ofSession(sessionId: Long): FitnessMeasurementEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(measurement: FitnessMeasurementEntity)

    @Query("DELETE FROM fitness_measurements")
    suspend fun deleteAll()
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM plans ORDER BY createdAt")
    suspend fun all(): List<PlanEntity>

    @Query("SELECT * FROM plans WHERE status = 'ACTIVE' ORDER BY createdAt DESC LIMIT 1")
    suspend fun active(): PlanEntity?

    /** Emits on every change of the plan tables ([save] always writes the plan row). */
    @Query("SELECT * FROM plans WHERE status = 'ACTIVE' ORDER BY createdAt DESC LIMIT 1")
    fun observeActive(): Flow<PlanEntity?>

    @Query("SELECT * FROM plan_weeks WHERE planId = :planId ORDER BY number")
    suspend fun weeks(planId: Long): List<PlanWeekEntity>

    @Query("SELECT * FROM planned_workouts WHERE planId = :planId ORDER BY weekNumber, position")
    suspend fun workouts(planId: Long): List<PlannedWorkoutEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlan(plan: PlanEntity): Long

    @Insert
    suspend fun insertWeeks(weeks: List<PlanWeekEntity>)

    @Insert
    suspend fun insertWorkouts(workouts: List<PlannedWorkoutEntity>)

    @Query("SELECT * FROM plan_own_workouts WHERE planId = :planId ORDER BY workoutId")
    suspend fun ownWorkouts(planId: Long): List<PlanOwnWorkoutEntity>

    @Insert
    suspend fun insertOwnWorkouts(workouts: List<PlanOwnWorkoutEntity>)

    @Query("DELETE FROM plan_weeks WHERE planId = :planId")
    suspend fun deleteWeeks(planId: Long)

    @Query("SELECT * FROM plans WHERE remoteId = :remoteId ORDER BY createdAt DESC LIMIT 1")
    suspend fun byRemoteId(remoteId: String): PlanEntity?

    /** Plans with something to tell the account, in the order they were made. */
    @Query("SELECT * FROM plans WHERE remoteState IN ('PENDING', 'TAKEOVER') ORDER BY createdAt")
    suspend fun toSend(): List<PlanEntity>

    /** The plans of the planner no longer belong to a schedule at the account (the schedules were deleted there, or are about to be). */
    @Query("UPDATE plans SET remoteId = NULL, remoteVersion = NULL, remoteState = NULL WHERE source = 'GENERATED'")
    suspend fun forgetGeneratedRemote()

    @Query("SELECT COUNT(*) FROM plans WHERE remoteState = 'LIMIT'")
    suspend fun countLimited(): Int

    @Query("UPDATE plans SET remoteId = :remoteId, remoteVersion = :version, remoteState = :state WHERE id = :id")
    suspend fun setRemote(id: Long, remoteId: String?, version: Int?, state: String?)

    /** Stores a plan with its weeks and workouts, replacing what it had; returns its id. */
    @Transaction
    suspend fun save(
        plan: PlanEntity, weeks: List<PlanWeekEntity>, workouts: List<PlannedWorkoutEntity>, ownWorkouts: List<PlanOwnWorkoutEntity> = emptyList(),
    ): Long {
        if (plan.id != 0L) deleteWeeks(plan.id)
        // REPLACE deletes and re-inserts the row, which would cascade; the weeks are written after it
        val inserted = upsertPlan(plan)
        val id = if (plan.id != 0L) plan.id else inserted
        insertWeeks(weeks.map { it.copy(planId = id) })
        insertWorkouts(workouts.map { it.copy(planId = id) })
        insertOwnWorkouts(ownWorkouts.map { it.copy(planId = id) })
        return id
    }

    @Query("DELETE FROM plans WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM plans")
    suspend fun deleteAll()
}

@Dao
interface TestAdviceDao {
    @Query("SELECT * FROM test_advice WHERE id = 1")
    suspend fun get(): TestAdviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(state: TestAdviceEntity)

    @Query("DELETE FROM test_advice")
    suspend fun delete()
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedules ORDER BY name, remoteId")
    suspend fun all(): List<ScheduleEntity>

    @Query("SELECT * FROM schedules ORDER BY name, remoteId")
    fun observeAll(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE remoteId = :id")
    suspend fun get(id: String): ScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(schedule: ScheduleEntity)

    /** Schedules of the planner that the account holds, as far as this phone knows. */
    @Query("SELECT COUNT(*) FROM schedules WHERE accountId = :accountId AND source = 'generated'")
    suspend fun countGenerated(accountId: String): Int

    @Query("DELETE FROM schedules WHERE remoteId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM schedules")
    suspend fun deleteAll()
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_account WHERE id = 1")
    suspend fun account(): SyncAccountEntity?

    @Query("SELECT * FROM sync_account WHERE id = 1")
    fun observeAccount(): Flow<SyncAccountEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAccount(account: SyncAccountEntity)

    @Query("DELETE FROM sync_account")
    suspend fun deleteAccount()

    @Query("SELECT * FROM sync_items ORDER BY accountId, kind, entityId")
    suspend fun allItems(): List<SyncItemEntity>

    @Query("SELECT * FROM sync_items WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId")
    suspend fun item(accountId: String, kind: String, entityId: String): SyncItemEntity?

    @Query("SELECT * FROM sync_items WHERE kind = :kind AND entityId = :entityId")
    suspend fun itemsOf(kind: String, entityId: String): List<SyncItemEntity>

    @Query("SELECT * FROM sync_items WHERE accountId = :accountId AND kind = :kind AND state = :state ORDER BY entityId")
    suspend fun items(accountId: String, kind: String, state: String): List<SyncItemEntity>

    @Query("SELECT COUNT(*) FROM sync_items WHERE accountId = :accountId AND state IN ('PENDING_UPSERT', 'PENDING_DELETE')")
    suspend fun pendingCount(accountId: String): Int

    @Query("SELECT COUNT(*) FROM sync_items WHERE accountId = :accountId AND state = 'REJECTED'")
    suspend fun rejectedCount(accountId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putItem(item: SyncItemEntity)

    @Query("DELETE FROM sync_items WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId")
    suspend fun deleteItem(accountId: String, kind: String, entityId: String)

    @Query("DELETE FROM sync_items WHERE kind = :kind")
    suspend fun deleteItems(kind: String)

    @Query("DELETE FROM sync_items")
    suspend fun deleteAllItems()

    /** Sessions of unknown origin (from before the app recorded it) that the user has not decided about for this account. */
    @Query(
        "SELECT COUNT(*) FROM sessions WHERE demo IS NULL AND uuid NOT IN " +
            "(SELECT entityId FROM sync_items WHERE accountId = :accountId AND kind = 'SESSION')",
    )
    suspend fun countUndecided(accountId: String): Int

    @Query(
        "INSERT OR IGNORE INTO sync_items (accountId, kind, entityId, state, mayBeOnServer, attempts, nextAttemptAt) " +
            "SELECT :accountId, 'SESSION', uuid, 'DECLINED', 0, 0, 0 FROM sessions WHERE demo IS NULL",
    )
    suspend fun declineUndecided(accountId: String)

    /** Queues every session that is known not to be a demo and has no entry for this account yet. */
    @Query(
        "INSERT OR IGNORE INTO sync_items (accountId, kind, entityId, state, mayBeOnServer, attempts, nextAttemptAt) " +
            "SELECT :accountId, 'SESSION', uuid, 'PENDING_UPSERT', 0, 0, 0 FROM sessions WHERE demo = 0",
    )
    suspend fun queueSessions(accountId: String)

    /**
     * Sessions of the game the server names that went out before it was named (or under an older marker) are queued again; a PUT replaces the session.
     * Only that type: other games are not the server's to know, and are never queued for this.
     */
    @Query(
        "UPDATE sync_items SET state = 'PENDING_UPSERT', attempts = 0, nextAttemptAt = 0 " +
            "WHERE accountId = :accountId AND kind = 'SESSION' AND state = 'SENT' AND (sentValue IS NULL OR sentValue != :marker) " +
            "AND entityId IN (SELECT uuid FROM sessions WHERE game LIKE :typePattern AND demo = 0)",
    )
    suspend fun requeueGameSessions(accountId: String, marker: String, typePattern: String): Int

    @Query("UPDATE sync_items SET sentValue = :value WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId")
    suspend fun setSentValue(accountId: String, kind: String, entityId: String, value: String?)

    @Query(
        "INSERT OR IGNORE INTO sync_items (accountId, kind, entityId, state, mayBeOnServer, attempts, nextAttemptAt) " +
            "SELECT :accountId, 'FAVORITE', workoutId, 'PENDING_UPSERT', 0, 0, 0 FROM favorites",
    )
    suspend fun queueFavorites(accountId: String)

    @Query(
        "UPDATE sync_items SET state = 'PENDING_UPSERT', attempts = 0, nextAttemptAt = 0, rejectedByVersion = NULL " +
            "WHERE state = 'REJECTED' AND rejectedByVersion != :appVersion",
    )
    suspend fun requeueRejected(appVersion: String)

    /** Returns 0 when the entry changed in the meantime (for instance the session was deleted). */
    @Query(
        "UPDATE sync_items SET mayBeOnServer = 1 " +
            "WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId AND state = :expected",
    )
    suspend fun markSending(accountId: String, kind: String, entityId: String, expected: String): Int

    /** Sets the outcome only if the entry is still in the state that was sent: a change made during the request wins. */
    @Query(
        "UPDATE sync_items SET state = :state, attempts = 0, nextAttemptAt = 0, lastError = :error, rejectedByVersion = :rejectedBy " +
            "WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId AND state = :expected",
    )
    suspend fun finish(accountId: String, kind: String, entityId: String, expected: String, state: String, error: String?, rejectedBy: String?)

    @Query("DELETE FROM sync_items WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId AND state = :expected")
    suspend fun finishDeletion(accountId: String, kind: String, entityId: String, expected: String)

    @Query(
        "UPDATE sync_items SET attempts = attempts + 1, nextAttemptAt = :nextAttemptAt, lastError = :error " +
            "WHERE accountId = :accountId AND kind = :kind AND entityId = :entityId",
    )
    suspend fun postpone(accountId: String, kind: String, entityId: String, nextAttemptAt: Long, error: String)
}
