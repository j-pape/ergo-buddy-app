package nl.ergobuddy.storage

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Favourite workouts; they work without an account and are queued for sync once the app is linked. */
class FavoriteRepository(private val db: ErgoDatabase) {
    fun observeIds(): Flow<Set<String>> = db.favorites().observeIds().map { it.toSet() }

    suspend fun ids(): Set<String> = db.favorites().all().map { it.workoutId }.toSet()

    suspend fun set(workoutId: String, favorite: Boolean, nowMs: Long) = db.transactions().run {
        if (favorite) db.favorites().insert(FavoriteEntity(workoutId, nowMs)) else db.favorites().delete(workoutId)
        val sync = db.sync()
        val state = if (favorite) SyncState.PENDING_UPSERT else SyncState.PENDING_DELETE
        // accounts that already know this workout, and the linked one
        val linked = sync.account()?.takeIf { it.status == SyncAccountEntity.LINKED }?.accountId
        val accounts = sync.itemsOf(SyncKind.FAVORITE, workoutId).map { it.accountId }.toSet() + listOfNotNull(linked)
        for (accountId in accounts) sync.putItem(SyncItemEntity(accountId, SyncKind.FAVORITE, workoutId, state, mayBeOnServer = true))
    }
}

/** Custom ("Eigen") and shared ("Gedeeld") workouts. */
class CustomWorkoutRepository(private val dao: CustomWorkoutDao) {
    fun observeAll(): Flow<List<CustomWorkoutEntity>> = dao.observeAll()

    suspend fun all(): List<CustomWorkoutEntity> = dao.all()

    suspend fun get(id: String): CustomWorkoutEntity? = dao.get(id)

    /** A workout added from a share link, without an account. A synchronised workout with the same id is left as it is. */
    suspend fun addShared(workout: CustomWorkoutEntity) {
        if (dao.get(workout.id)?.accountId != null) return
        dao.upsert(workout.copy(origin = CustomWorkoutEntity.SHARED, accountId = null))
    }

    suspend fun remove(id: String) = dao.delete(id)
}

/** The fitness measurements of sessions. */
class FitnessRepository(private val dao: FitnessDao) {
    suspend fun all(): List<FitnessMeasurementEntity> = dao.all()

    suspend fun save(measurement: FitnessMeasurementEntity) = dao.upsert(measurement)

    /** Drops all measurements, to derive them again from the sessions (e.g. after the maximum heart rate changed). */
    suspend fun clear() = dao.deleteAll()
}

/** A stored plan with its weeks and planned workouts. */
data class StoredPlan(
    val plan: PlanEntity,
    val weeks: List<PlanWeekEntity>,
    val workouts: List<PlannedWorkoutEntity>,
    val ownWorkouts: List<PlanOwnWorkoutEntity> = emptyList(),
)

/** Training plans; [PlanMappers][toRunningPlan] maps them to the plan logic in `:core`. */
class PlanRepository(private val dao: PlanDao) {
    private suspend fun load(plan: PlanEntity) = StoredPlan(plan, dao.weeks(plan.id), dao.workouts(plan.id), dao.ownWorkouts(plan.id))

    suspend fun all(): List<StoredPlan> = dao.all().map { load(it) }

    suspend fun active(): StoredPlan? = dao.active()?.let { load(it) }

    /** The active plan, again after every change. */
    fun observeActive(): Flow<StoredPlan?> = dao.observeActive().map { plan -> plan?.let { load(it) } }

    suspend fun save(stored: StoredPlan): Long = dao.save(stored.plan, stored.weeks, stored.workouts, stored.ownWorkouts)

    suspend fun delete(id: Long) = dao.delete(id)
}

/** What the test suggestion of fitness tracking remembers; null = nothing yet. */
class TestAdviceRepository(private val dao: TestAdviceDao) {
    suspend fun get(): TestAdviceEntity? = dao.get()

    suspend fun save(state: TestAdviceEntity) = dao.save(state)
}

/**
 * The link with an account as the screens see it.
 *
 * @property undecidedSessions sessions from before the app recorded whether they were a demo, waiting for the user's choice (only when linked)
 * @property pending items still to send
 */
data class AccountStatus(
    val state: State = State.NOT_LINKED,
    val accountName: String? = null,
    val heartRateConsent: Boolean = false,
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
    val pending: Int = 0,
    val rejected: Int = 0,
    val undecidedSessions: Int = 0,
) {
    enum class State { NOT_LINKED, LINKED, REVOKED }
}

class AccountRepository(private val db: ErgoDatabase) {
    /** Changes whenever the account row does; [status] reads the rest. */
    fun observeChanges(): Flow<Unit> = db.sync().observeAccount().map { }

    suspend fun status(): AccountStatus {
        val account = db.sync().account() ?: return AccountStatus()
        val state = when (account.status) {
            SyncAccountEntity.LINKED -> AccountStatus.State.LINKED
            SyncAccountEntity.REVOKED -> AccountStatus.State.REVOKED
            else -> AccountStatus.State.NOT_LINKED
        }
        val id = account.accountId?.takeIf { state == AccountStatus.State.LINKED }
        return AccountStatus(
            state, account.accountName, account.heartRateConsent, account.lastSyncAt, account.lastError,
            pending = id?.let { db.sync().pendingCount(it) } ?: 0,
            rejected = id?.let { db.sync().rejectedCount(it) } ?: 0,
            undecidedSessions = id?.let { db.sync().countUndecided(it) } ?: 0,
        )
    }

    /** The answer to the question about older sessions: send them (they are then real sessions), or never to this account. */
    suspend fun decideOlderSessions(send: Boolean) = db.transactions().run {
        val account = db.sync().account()?.takeIf { it.status == SyncAccountEntity.LINKED } ?: return@run
        val id = account.accountId ?: return@run
        if (send) db.sessions().confirmUnknownAsReal() else db.sync().declineUndecided(id)
    }
}
