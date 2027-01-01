package nl.ergobuddy.storage

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1")
    fun observe(): Flow<ProfileEntity?>

    @Query("SELECT * FROM profile WHERE id = 1")
    suspend fun get(): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Query("DELETE FROM profile")
    suspend fun delete()
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY lastSeen DESC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices ORDER BY lastSeen DESC")
    suspend fun all(): List<DeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: DeviceEntity)

    @Query("DELETE FROM devices WHERE address = :address")
    suspend fun delete(address: String)

    @Query("DELETE FROM devices")
    suspend fun deleteAll()
}

/** A session with its block results. */
data class SessionWithBlocks(
    @Embedded val session: SessionEntity,
    @Relation(parentColumn = "id", entityColumn = "sessionId") val blocks: List<SessionBlockEntity>,
)

@Dao
interface SessionDao {
    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Insert
    suspend fun insertBlocks(blocks: List<SessionBlockEntity>)

    @Transaction
    suspend fun insertWithBlocks(session: SessionEntity, blocks: List<SessionBlockEntity>): Long {
        val id = insertSession(session)
        insertBlocks(blocks.map { it.copy(sessionId = id) })
        return id
    }

    @Query("UPDATE sessions SET samplesPath = :path WHERE id = :id")
    suspend fun setSamplesPath(id: Long, path: String?)

    /** Newest first. */
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: Long): SessionEntity?

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getWithBlocks(id: Long): SessionWithBlocks?

    @Query("SELECT * FROM session_blocks WHERE sessionId = :id ORDER BY idx")
    suspend fun blocksOf(id: Long): List<SessionBlockEntity>

    /** Sessions whose energy is not computed by the current rule, oldest first. */
    @Query("SELECT * FROM sessions WHERE energyVersion < :version ORDER BY startedAt, id LIMIT :limit")
    suspend fun pendingEnergy(version: Int, limit: Int): List<SessionEntity>

    @Query("UPDATE sessions SET energyWh = :wh, energyVersion = :version, comparisonId = :comparisonId WHERE id = :id")
    suspend fun setEnergy(id: Long, wh: Double?, version: Int, comparisonId: String?)

    /** Several at once in one transaction, so what observes the sessions is told once. */
    @Transaction
    suspend fun setEnergies(stamps: List<Triple<Long, Double?, String?>>) {
        for ((id, wh, comparisonId) in stamps) setEnergy(id, wh, nl.ergobuddy.core.energy.Energy.VERSION, comparisonId)
    }

    @Query("UPDATE sessions SET comparisonId = :comparisonId WHERE id = :id")
    suspend fun setComparison(id: Long, comparisonId: String?)

    /** The comparisons shown for the newest sessions, newest first. */
    @Query("SELECT comparisonId FROM sessions WHERE comparisonId IS NOT NULL ORDER BY startedAt DESC, id DESC LIMIT :limit")
    suspend fun recentComparisonIds(limit: Int): List<String>

    /** The comparisons of the sessions that started before [before], newest first. */
    @Query("SELECT comparisonId FROM sessions WHERE comparisonId IS NOT NULL AND startedAt < :before ORDER BY startedAt DESC, id DESC LIMIT :limit")
    suspend fun comparisonIdsBefore(before: Long, limit: Int): List<String>

    @Query("SELECT samplesPath FROM sessions WHERE samplesPath IS NOT NULL")
    suspend fun allSamplesPaths(): List<String>

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM sessions")
    suspend fun deleteAll()

    @Query("SELECT * FROM sessions ORDER BY startedAt")
    suspend fun allEntities(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): SessionEntity?

    @Query("SELECT COUNT(*) FROM sessions WHERE demo IS NULL")
    suspend fun countUnknownOrigin(): Int

    @Query("UPDATE sessions SET demo = 0 WHERE demo IS NULL")
    suspend fun confirmUnknownAsReal()

    /** Removes queue entries of a session that the server cannot have. */
    @Query(
        "DELETE FROM sync_items WHERE kind = 'SESSION' AND entityId = (SELECT uuid FROM sessions WHERE id = :id) AND (mayBeOnServer = 0 OR state = 'GONE')",
    )
    suspend fun forgetUnsent(id: Long)

    /** Turns the other queue entries of a session into pending deletions (the tombstones). */
    @Query(
        "UPDATE sync_items SET state = 'PENDING_DELETE', attempts = 0, nextAttemptAt = 0, rejectedByVersion = NULL " +
            "WHERE kind = 'SESSION' AND entityId = (SELECT uuid FROM sessions WHERE id = :id)",
    )
    suspend fun queueDeletion(id: Long)

    @Transaction
    suspend fun deleteAndQueue(id: Long) {
        forgetUnsent(id)
        queueDeletion(id)
        delete(id)
    }
}
