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

    suspend fun get(id: Long): StoredPlan? = dao.all().firstOrNull { it.id == id }?.let { load(it) }

    /** The plans with something to tell the account. */
    suspend fun toSend(): List<StoredPlan> = dao.toSend().map { load(it) }

    suspend fun active(): StoredPlan? = dao.active()?.let { load(it) }

    /** The active plan, again after every change. */
    fun observeActive(): Flow<StoredPlan?> = dao.observeActive().map { plan -> plan?.let { load(it) } }

    /**
     * Stores a plan. A plan that goes to the account (a generated one, or one that runs a schedule of the account) is then pending again, unless it waits
     * for the user's choice about another phone or a newer version.
     */
    suspend fun save(stored: StoredPlan): Long {
        val p = stored.plan
        val state = when {
            p.remoteState == PlanEntity.REMOTE_OTHER_PHONE || p.remoteState == PlanEntity.REMOTE_CONFLICT || p.remoteState == PlanEntity.REMOTE_TAKEOVER ||
                p.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT -> p.remoteState
            p.source == PlanEntity.GENERATED || p.remoteId != null -> PlanEntity.REMOTE_PENDING
            else -> null
        }
        return dao.save(p.copy(remoteState = state), stored.weeks, stored.workouts, stored.ownWorkouts)
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /**
     * "Versie uit je account" on a conflict: remembers the choice and applies it at once when that version is already here (true), else as soon as the
     * next pull brings it (false). Only a plan that waits in a conflict can be given this choice.
     */
    suspend fun requestAccountVersion(planId: Long, schedules: ScheduleRepository): Boolean {
        val stored = get(planId) ?: return false
        val remoteId = stored.plan.remoteId ?: return false
        if (stored.plan.remoteState != PlanEntity.REMOTE_CONFLICT && stored.plan.remoteState != PlanEntity.REMOTE_TAKE_ACCOUNT) return false
        dao.setRemote(planId, remoteId, stored.plan.remoteVersion, PlanEntity.REMOTE_TAKE_ACCOUNT)
        val entity = schedules.get(remoteId) ?: return false
        return applyAccountVersion(dao, planId, entity)
    }

    /** "Mijn schema houden": replaces a waiting choice too. The plan takes the schedule over and its document is sent. */
    suspend fun keepMine(planId: Long) {
        val plan = dao.all().firstOrNull { it.id == planId } ?: return
        if (plan.remoteState == PlanEntity.REMOTE_CONFLICT || plan.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT) {
            dao.setRemote(planId, plan.remoteId, plan.remoteVersion, PlanEntity.REMOTE_TAKEOVER)
        }
    }

    /** A choice for the account's version that was not carried out (the sync failed, or the version never came): the conflict is waiting again. */
    suspend fun cancelAccountVersionRequests() {
        for (plan in dao.all().filter { it.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT }) dao.setRemote(plan.id, plan.remoteId, plan.remoteVersion, PlanEntity.REMOTE_CONFLICT)
    }
}

/**
 * Makes the plan of [planId] the schedule the account holds ([entity]): from its document and its state, so it follows the account from now on.
 * False when that version is not newer than what the phone based its plan on (it has not been pulled yet) or cannot be restored.
 */
internal suspend fun applyAccountVersion(dao: PlanDao, planId: Long, entity: ScheduleEntity): Boolean {
    val plan = dao.all().firstOrNull { it.id == planId } ?: return false
    if (entity.version < (plan.remoteVersion ?: 0)) return false
    val document = (nl.ergobuddy.core.plan.schedule.ScheduleReader.read(entity.document) as? nl.ergobuddy.core.plan.schedule.ScheduleResult.Readable)?.document ?: return false
    val state = entity.state?.let { nl.ergobuddy.core.plan.schedule.ScheduleState.parse(it) }
    val running = nl.ergobuddy.core.plan.schedule.GeneratedSchedule.restore(document, state, state?.ftpAtStartW ?: nl.ergobuddy.core.plan.schedule.ScheduleLimits.REFERENCE_FTP) ?: return false
    val stored = StoredPlan(plan, dao.weeks(planId), dao.workouts(planId), dao.ownWorkouts(planId))
    val fresh = running.toStored(plan.createdAt, id = planId, previous = stored)
    dao.save(fresh.plan.copy(remoteId = entity.remoteId, remoteVersion = entity.version, remoteState = PlanEntity.REMOTE_SENT), fresh.weeks, fresh.workouts, emptyList())
    return true
}

/** The schedules of the account as the server has them (see [ScheduleEntity]). */
class ScheduleRepository(private val dao: ScheduleDao) {
    fun observeAll(): Flow<List<ScheduleEntity>> = dao.observeAll()

    suspend fun all(): List<ScheduleEntity> = dao.all()

    suspend fun get(id: String): ScheduleEntity? = dao.get(id)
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
    /** The owner allowed schedules to go to the account. */
    val schedulesConsent: Boolean = false,
    /** This phone's id at the account: the owner of a schedule that runs here. */
    val deviceId: String? = null,
    /** A schedule did not go to the account because it holds as many as it allows. */
    val schedulesLimited: Boolean = false,
    /** The question "Schema's meesturen?" was answered. */
    val schedulesAsked: Boolean = false,
    /** Schedules of the planner are, or may still be, at the account: consent is on, or it is off but they were kept or a deletion is not finished. */
    val schedulesOnSite: Boolean = false,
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
            schedulesConsent = account.schedulesConsent, deviceId = account.deviceId, schedulesLimited = db.plans().countLimited() > 0, schedulesAsked = account.schedulesAsked,
            schedulesOnSite = id != null && (account.schedulesConsent || account.schedulesWipe || db.schedules().countGenerated(id) > 0),
        )
    }

    /** The answer to "Schema's meesturen?" (yes, no, or no with deleting what was sent); what waited for it is sent by the next sync. */
    suspend fun setSchedulesConsent(consent: Boolean, wipe: Boolean = false) = db.transactions().run {
        val account = db.sync().account()?.takeIf { it.status == SyncAccountEntity.LINKED } ?: return@run
        // the answer is remembered, also a no; withdrawing with [wipe] has the account delete what it was sent, until that worked
        db.sync().saveAccount(account.copy(schedulesConsent = consent, schedulesAsked = true, schedulesWipe = !consent && wipe))
        if (!consent && wipe) db.plans().forgetGeneratedRemote()
    }

    /** The answer to the question about older sessions: send them (they are then real sessions), or never to this account. */
    suspend fun decideOlderSessions(send: Boolean) = db.transactions().run {
        val account = db.sync().account()?.takeIf { it.status == SyncAccountEntity.LINKED } ?: return@run
        val id = account.accountId ?: return@run
        if (send) db.sessions().confirmUnknownAsReal() else db.sync().declineUndecided(id)
    }
}
