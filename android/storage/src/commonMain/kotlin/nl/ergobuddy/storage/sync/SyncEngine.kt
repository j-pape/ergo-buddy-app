package nl.ergobuddy.storage.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.ergobuddy.core.plan.CompletedSession
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.plan.schedule.GeneratedSchedule
import nl.ergobuddy.core.plan.schedule.ScheduleReader
import nl.ergobuddy.core.plan.schedule.ScheduleResult
import nl.ergobuddy.core.plan.schedule.ScheduleState
import nl.ergobuddy.core.plan.schedule.isoDate
import nl.ergobuddy.storage.StoredPlan
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.PlanRepository
import nl.ergobuddy.storage.applyAccountVersion
import nl.ergobuddy.storage.ScheduleEntity
import nl.ergobuddy.storage.toRunningPlan
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.FavoriteEntity
import nl.ergobuddy.storage.ProfileRepository
import nl.ergobuddy.storage.SessionRepository
import nl.ergobuddy.storage.SyncAccountEntity
import nl.ergobuddy.storage.SyncItemEntity
import nl.ergobuddy.storage.SyncKind
import nl.ergobuddy.storage.SyncState
import kotlin.uuid.Uuid

/** About this installation, sent when linking; [appVersion] also decides when refused items are tried again. */
data class DeviceInfo(val name: String, val platform: String, val appVersion: String)

sealed interface LinkResult {
    /** Show [accountName], so the user sees which account their data goes to. */
    data class Linked(val accountName: String) : LinkResult

    /** The input is not an 8 digit code (or a QR code of another site). */
    data object InvalidCode : LinkResult

    /** The server does not accept the code: wrong, expired or already used. */
    data object CodeRejected : LinkResult

    data class TooManyAttempts(val retryAfterSec: Int?) : LinkResult

    data object UpgradeRequired : LinkResult

    /** No connection or a server error; the user may try again (with a new code if this one turns out to be used). */
    data object Unavailable : LinkResult
}

sealed interface SyncResult {
    /** @property rejected items the server refused; they wait for an app update */
    data class Done(val sent: Int, val deleted: Int, val received: Int, val rejected: Int) : SyncResult

    data object NotLinked : SyncResult

    /** Another sync is running. */
    data object AlreadyRunning : SyncResult

    /** Backing off after a failure; nothing was tried. */
    data class Waiting(val untilMs: Long) : SyncResult

    /** Stopped on a failure that may pass; try again at [retryAtMs]. What was done before it stays done. */
    data class Failed(val retryAtMs: Long, val error: String) : SyncResult

    /** The server no longer knows this device: the link is gone, all data on the phone stays. */
    data object Revoked : SyncResult

    data object UpgradeRequired : SyncResult
}

/**
 * Synchronises the database with the account, following the sync contract (examples in `contracts/sync/examples`). Everything it needs to continue is in the database (the
 * cursor and the [SyncItemEntity] queue), so it can be stopped at any point, also by the death of the process. One sync at a time. Scheduling (when
 * to call [sync]) belongs to the app.
 */
class SyncEngine(
    private val db: ErgoDatabase,
    private val sessions: SessionRepository,
    private val api: SyncApi,
    private val tokens: TokenStore,
    private val device: DeviceInfo,
    /** Schedules of the account are received, run and sent; off: the sync leaves them alone. */
    private val schedulesEnabled: Boolean = false,
    /** The UTC offset in minutes at a time, to know on which day a session was rowed. */
    private val utcOffsetMinutes: (Long) -> Int = { 0 },
    /** What the account lists a plan of the planner as (the app names it as its own screens do). */
    private val scheduleName: suspend (RunningPlan) -> String = { "Schema " + isoDate(it.plan.request.startEpochDay) },
    private val clock: () -> Long,
) {
    /** Held by whatever reads or changes the link: linking, unlinking, checking the token and a sync. */
    private val mutex = Mutex()

    /** Held by the one sync that runs or is about to. */
    private val syncRunning = Mutex()
    private val dao get() = db.sync()
    private val profiles = ProfileRepository(db.profile())
    private val plans = PlanRepository(db.plans())

    /** The account row, made (with a new installation id) when there is none yet. */
    private suspend fun account(): SyncAccountEntity =
        dao.account() ?: SyncAccountEntity(installationId = Uuid.generateV7().toString()).also { dao.saveAccount(it) }

    /** Exchanges the typed or scanned [input] for a device token. Does not sync yet. */
    suspend fun link(input: String): LinkResult {
        val code = parseLinkCode(input) ?: return LinkResult.InvalidCode
        return mutex.withLock {
            val before = account()
            val oldToken = if (before.status == SyncAccountEntity.LINKED) tokens.read() else null
            val request = LinkRequest(code, before.installationId, device.name, device.platform, device.appVersion)
            when (val result = call { api.link(request) }) {
                is ApiResult.Success -> {
                    val response = result.value
                    tokens.write(response.token)
                    dao.saveAccount(
                        SyncAccountEntity(
                            installationId = before.installationId, status = SyncAccountEntity.LINKED, accountId = response.accountId,
                            accountName = response.accountName, deviceId = response.deviceId, linkedAt = clock(),
                            heartRateConsent = response.heartRateConsent,
                        ),
                    )
                    // the previous link of another account; the same account replaces the token itself
                    if (oldToken != null && before.accountId != response.accountId) call { api.unlink(oldToken) }
                    LinkResult.Linked(response.accountName)
                }
                is ApiResult.Failure -> when {
                    result.status == 429 -> LinkResult.TooManyAttempts(result.retryAfterSec)
                    result.status == 426 -> LinkResult.UpgradeRequired
                    result.status == 422 -> LinkResult.CodeRejected
                    else -> LinkResult.Unavailable
                }
            }
        }
    }

    /**
     * Unlinks. Everything on the phone stays, and so does what is on the server. The server is told if it can be reached; the token is forgotten
     * either way (the device then stays listed on the site until removed there).
     */
    suspend fun unlink() = mutex.withLock {
        val account = dao.account() ?: return@withLock
        val token = tokens.read()
        dao.saveAccount(SyncAccountEntity(installationId = account.installationId))
        // not linked: nothing may go over the network
        if (token != null && account.status == SyncAccountEntity.LINKED) call { api.unlink(token) }
        tokens.clear()
    }

    /**
     * A link without a readable token is no link: says so right away, without anything going over the network. Does nothing while a sync or a link
     * is running; those find out themselves.
     */
    suspend fun checkToken() {
        if (!mutex.tryLock()) return
        try {
            if (dao.account()?.status == SyncAccountEntity.LINKED && tokens.read() == null) revoke()
        } finally {
            mutex.unlock()
        }
    }

    /**
     * [force] ignores the waiting time after a failure (a "sync now" button). Only another sync makes this answer [SyncResult.AlreadyRunning]; while
     * something else holds the link (a token check, linking) it waits, or what the caller wanted sent would be forgotten.
     */
    suspend fun sync(force: Boolean = false): SyncResult {
        if (!syncRunning.tryLock()) return SyncResult.AlreadyRunning
        try {
            return mutex.withLock {
                // choices for the account's version made before this run began: it pulls first, so they are carried out, or they are given up
                val asked = db.plans().all().filter { it.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT }.map { it.id }.toSet()
                val result = run(force)
                if (asked.isNotEmpty()) {
                    for (plan in db.plans().all().filter { it.id in asked && it.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT }) {
                        db.plans().setRemote(plan.id, plan.remoteId, plan.remoteVersion, PlanEntity.REMOTE_CONFLICT)
                    }
                }
                result
            }
        } finally {
            syncRunning.unlock()
        }
    }

    /** Ends a run early with its result. */
    private class Stop(val result: SyncResult) : Exception()

    private class Run(val accountId: String, val token: String) {
        var sent = 0
        var deleted = 0
        var received = 0
        var rejected = 0
        /** What the last changes page said (contract 1.2). */
        var profileFields: Set<String> = emptySet()
        var profileFieldsSince: String? = null
        var games: Map<String, Int> = emptyMap()
    }

    private suspend fun run(force: Boolean): SyncResult {
        val account = dao.account() ?: return SyncResult.NotLinked
        if (account.status == SyncAccountEntity.REVOKED) return SyncResult.Revoked
        val accountId = account.accountId
        if (account.status != SyncAccountEntity.LINKED || accountId == null) return SyncResult.NotLinked
        if (account.upgradeBlockedVersion == device.appVersion) return SyncResult.UpgradeRequired
        // a waiting time longer than any we set means the clock went back: do not wait for it
        if (!force && account.notBefore > clock() && account.notBefore - clock() <= MAX_BACKOFF_MS) return SyncResult.Waiting(account.notBefore)
        val token = tokens.read() ?: return revoke()
        val run = Run(accountId, token)
        return try {
            db.transactions().run {
                dao.requeueRejected(device.appVersion)
                // before pulling, so that a favourite set while not linked is not undone by what the server has
                dao.queueFavorites(accountId)
            }
            pull(run)
            wipeSchedules(run)
            dao.queueSessions(accountId)
            pushFavorites(run, force)
            pushProfile(run, force)
            pushSchedules(run, force)
            pushDeletions(run, force)
            // a game named for the first time (or after an update): the sessions that went without it go again
            for (type in SENT_GAMES) gameMarker(run.games, device.appVersion, type)?.let { dao.requeueGameSessions(accountId, it, "%\"type\":\"$type\"%") }
            pushSessions(run, force)
            update { it.copy(failures = 0, notBefore = 0, lastSyncAt = clock(), lastError = null, upgradeBlockedVersion = null) }
            SyncResult.Done(run.sent, run.deleted, run.received, run.rejected)
        } catch (stop: Stop) {
            stop.result
        }
    }

    private suspend fun update(change: (SyncAccountEntity) -> SyncAccountEntity) {
        db.transactions().run { dao.account()?.let { dao.saveAccount(change(it)) } }
    }

    // ---- pull

    private suspend fun pull(run: Run) {
        var account = dao.account() ?: throw Stop(SyncResult.NotLinked)
        // after an update the cursor is dropped: the server hands schedules only to an app that knows them, and a cursor from before the update may be past some
        var cursor = account.cursor.takeIf { account.cursorContract == SYNC_CONTRACT && account.cursorAppVersion == device.appVersion }
        var restarted = false
        var pages = 0
        while (pages++ < MAX_PAGES) {
            when (val result = call { api.changes(run.token, cursor, PAGE_SIZE) }) {
                is ApiResult.Success -> {
                    val page = result.value
                    if (!apply(run, page)) throw Stop(SyncResult.NotLinked)
                    run.profileFields = page.profileFields
                    run.profileFieldsSince = page.profileFieldsSince
                    run.games = page.games
                    // a server that keeps saying "more" without moving on must not keep us here
                    if (!page.hasMore || page.cursor == cursor) return
                    cursor = page.cursor
                }
                is ApiResult.Failure -> {
                    if (result.status == 400 && result.code == "invalid_cursor" && !restarted) {
                        restarted = true
                        cursor = null
                        update { it.copy(cursor = null) }
                    } else {
                        fail(result)
                    }
                }
            }
        }
    }

    /** Applies a page and its cursor as one transaction, so an interrupted pull continues at the right place. False: no longer linked. */
    private suspend fun apply(run: Run, page: ChangesPage): Boolean {
        var applied = false
        db.transactions().run {
            val account = dao.account()
            if (account == null || account.status != SyncAccountEntity.LINKED || account.accountId != run.accountId) return@run
            for (change in page.changes) {
                when (change) {
                    is RemoteChange.Workout -> {
                        db.workouts().upsert(
                            CustomWorkoutEntity(
                                id = change.id,
                                origin = if (change.origin == "shared") CustomWorkoutEntity.SHARED else CustomWorkoutEntity.OWN,
                                name = change.name, category = change.category, sharedBy = change.sharedBy, version = change.version,
                                schemaVersion = change.schemaVersion, document = change.document, accountId = run.accountId,
                                shareCode = db.workouts().get(change.id)?.shareCode, updatedAt = clock(),
                            ),
                        )
                        run.received++
                    }
                    is RemoteChange.WorkoutDeleted -> {
                        db.workouts().deleteOfAccount(change.id, run.accountId)
                        run.received++
                    }
                    is RemoteChange.Favorite -> if (applyFavorite(run.accountId, change)) run.received++
                    is RemoteChange.Schedule -> if (schedulesEnabled) { applySchedule(run, account, change); run.received++ }
                    is RemoteChange.ScheduleDeleted -> if (schedulesEnabled) { applyScheduleDeleted(change); run.received++ }
                    RemoteChange.Unknown -> Unit
                }
            }
            dao.saveAccount(
                account.copy(cursor = page.cursor, cursorContract = SYNC_CONTRACT, cursorAppVersion = device.appVersion, heartRateConsent = page.heartRateConsent),
            )
            applied = true
        }
        return applied
    }

    private suspend fun applySchedule(run: Run, account: SyncAccountEntity, change: RemoteChange.Schedule) {
        val name = (ScheduleReader.read(change.document) as? ScheduleResult.Readable)?.document?.name.orEmpty()
        db.schedules().upsert(
            ScheduleEntity(
                change.id, run.accountId, change.version, change.source, name, change.document, change.state?.toJson(), change.ownerDeviceId, clock(),
            ),
        )
        // the plan that runs it here: it keeps what it has, but knows the version, and who runs the schedule now
        val plan = db.plans().byRemoteId(change.id) ?: return
        // the user chose the account's version for a conflict: here it is
        if (plan.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT && applyAccountVersion(db.plans(), plan.id, db.schedules().get(change.id)!!)) return
        val mine = change.ownerDeviceId == null || change.ownerDeviceId == account.deviceId
        val state = when {
            plan.remoteState == PlanEntity.REMOTE_CONFLICT || plan.remoteState == PlanEntity.REMOTE_TAKEOVER ||
                plan.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT -> plan.remoteState
            !mine -> PlanEntity.REMOTE_OTHER_PHONE
            plan.remoteState == PlanEntity.REMOTE_OTHER_PHONE -> PlanEntity.REMOTE_SENT
            else -> plan.remoteState
        }
        db.plans().setRemote(plan.id, change.id, change.version, state)
    }

    /** Deleted on the site: the plan that runs it here stays, as a plan of this phone only. */
    private suspend fun applyScheduleDeleted(change: RemoteChange.ScheduleDeleted) {
        db.schedules().delete(change.id)
        db.plans().byRemoteId(change.id)?.let { db.plans().setRemote(it.id, null, null, null) }
    }

    private suspend fun applyFavorite(accountId: String, change: RemoteChange.Favorite): Boolean {
        val item = dao.item(accountId, SyncKind.FAVORITE, change.workoutId)
        // a change made on this phone that still has to be sent wins
        if (item?.state == SyncState.PENDING_UPSERT || item?.state == SyncState.PENDING_DELETE) return false
        // what this phone sent itself comes back in the next pull: not news
        val known = db.favorites().all().any { it.workoutId == change.workoutId }
        if (change.favorite) {
            db.favorites().insert(FavoriteEntity(change.workoutId, clock()))
            dao.putItem(SyncItemEntity(accountId, SyncKind.FAVORITE, change.workoutId, SyncState.SENT, mayBeOnServer = true))
        } else {
            db.favorites().delete(change.workoutId)
            dao.deleteItem(accountId, SyncKind.FAVORITE, change.workoutId)
        }
        return known != change.favorite
    }

    // ---- push

    private fun due(item: SyncItemEntity, force: Boolean): Boolean =
        force || item.nextAttemptAt <= clock() || item.nextAttemptAt - clock() > MAX_BACKOFF_MS

    private suspend fun pushFavorites(run: Run, force: Boolean) {
        val (sendable, unsendable) = (
            dao.items(run.accountId, SyncKind.FAVORITE, SyncState.PENDING_UPSERT) +
                dao.items(run.accountId, SyncKind.FAVORITE, SyncState.PENDING_DELETE)
            ).partition { isWorkoutId(it.entityId) }
        // the server refuses a whole batch for one id it cannot accept: such an id stays on the phone
        for (item in unsendable) dao.finish(run.accountId, item.kind, item.entityId, item.state, SyncState.DECLINED, "invalid_id", null)
        val pending = sendable.filter { due(it, force) }
        for (batch in pending.chunked(FAVORITE_BATCH)) {
            val changes = batch.map { FavoriteChange(it.entityId, it.state == SyncState.PENDING_UPSERT) }
            when (val result = call { api.putFavorites(run.token, changes) }) {
                is ApiResult.Success -> db.transactions().run {
                    for (item in batch) {
                        if (item.state == SyncState.PENDING_UPSERT) {
                            dao.finish(run.accountId, item.kind, item.entityId, item.state, SyncState.SENT, null, null)
                        } else {
                            dao.finishDeletion(run.accountId, item.kind, item.entityId, item.state)
                        }
                    }
                    run.sent += batch.size
                }
                is ApiResult.Failure -> {
                    batch.forEach { itemFailed(run, it, result) }
                }
            }
        }
    }

    private suspend fun pushProfile(run: Run, force: Boolean) {
        val profile = profiles.get() ?: return
        val consent = dao.account()?.heartRateConsent ?: false
        val snapshot = profileSnapshot(profile, consent, clock(), run.profileFields)
        // the profile goes again whenever what the server asks for changed, also when the sex itself did not (contract 1.2)
        val value = snapshot.toString() + "|" + run.profileFields.sorted().joinToString(",") + "|" + (run.profileFieldsSince ?: "")
        val previous = dao.item(run.accountId, SyncKind.PROFILE, SyncKind.PROFILE_ID)
        // unchanged since it was sent or refused (a refusal is tried again by a newer app: requeueRejected makes it pending)
        if (previous?.sentValue == value && previous.state != SyncState.PENDING_UPSERT) return
        val item = previous?.takeIf { it.state == SyncState.PENDING_UPSERT }
            ?: SyncItemEntity(run.accountId, SyncKind.PROFILE, SyncKind.PROFILE_ID, SyncState.PENDING_UPSERT).also { dao.putItem(it) }
        if (!due(item, force)) return
        when (val result = call { api.putProfile(run.token, snapshot) }) {
            is ApiResult.Success -> {
                dao.putItem(item.copy(state = SyncState.SENT, mayBeOnServer = true, attempts = 0, nextAttemptAt = 0, lastError = null, sentValue = value))
                run.sent++
            }
            is ApiResult.Failure -> {
                itemFailed(run, item, result)
                // only reached when it was refused: remember what was refused
                dao.item(run.accountId, SyncKind.PROFILE, SyncKind.PROFILE_ID)?.let { dao.putItem(it.copy(sentValue = value)) }
            }
        }
    }

    /**
     * "Also delete" after withdrawing consent: every schedule of the planner that the account holds is deleted there. Not done in one go (offline, a
     * server error), it stays asked for and is tried again at the next sync. Nothing here needs consent: it is what the withdrawal asked for.
     */
    private suspend fun wipeSchedules(run: Run) {
        if (!schedulesEnabled || dao.account()?.schedulesWipe != true) return
        for (schedule in db.schedules().all().filter { it.source == "generated" && it.accountId == run.accountId }) {
            when (val result = call { api.deleteSchedule(run.token, schedule.remoteId) }) {
                is ApiResult.Success -> db.schedules().delete(schedule.remoteId)
                is ApiResult.Failure -> when {
                    result.status == 410 || (result.status == 404 && result.code == "not_found") -> db.schedules().delete(schedule.remoteId)
                    // schedules are off at the server (or it does not know them): nothing to delete there
                    result.status == 404 || result.status == 405 -> return
                    else -> fail(result)
                }
            }
        }
        update { it.copy(schedulesWipe = false) }
    }

    /**
     * Sends the schedules that wait, when the owner allowed it: a plan of this app's planner as a whole (document and state), an uploaded schedule only
     * with its state. A schedule that another phone runs or that the site changed waits for the user's choice (see [PlanEntity.remoteState]).
     */
    private suspend fun pushSchedules(run: Run, force: Boolean) {
        if (!schedulesEnabled) return
        val account = dao.account() ?: return
        if (!account.schedulesConsent || account.accountId != run.accountId) return
        val rowed = sessions.all().filter { !it.record.isDemo }.map {
            val at = it.record.startedAtMs
            CompletedSession(it.record.workoutId, civilDateOf(at, utcOffsetMinutes(at)).epochDay, it.record.durationSec, it.record.completed)
        }
        // what waits, and the running plans whose progress moved on since the account last heard of it (a training was done)
        val waiting = plans.toSend() + plans.all().filter {
            it.plan.remoteState == PlanEntity.REMOTE_SENT && it.plan.remoteId != null && it.plan.status == PlanEntity.ACTIVE &&
                stateOf(it, rowed) != db.schedules().get(it.plan.remoteId)?.state?.let { json -> ScheduleState.parse(json) }
        }
        for (stored in waiting) {
            val plan = stored.plan
            val running = stored.toRunningPlan() ?: continue
            val generated = plan.source == PlanEntity.GENERATED
            val remoteId = plan.remoteId ?: Uuid.generateV7().toString().also { db.plans().setRemote(plan.id, it, 0, plan.remoteState) }
            val status = when (plan.status) {
                PlanEntity.ACTIVE -> ScheduleState.ACTIVE
                "FINISHED" -> ScheduleState.FINISHED
                else -> ScheduleState.STOPPED
            }
            val put = SchedulePut(
                baseVersion = plan.remoteVersion ?: 0,
                document = if (generated) GeneratedSchedule.toDocument(running, plan.title ?: scheduleName(running)) else null,
                state = stateOf(stored, rowed, status)?.copy(updatedAtMs = clock()),
                takeOver = plan.remoteState == PlanEntity.REMOTE_TAKEOVER,
            )
            when (val result = call { api.putSchedule(run.token, remoteId, put) }) {
                is ApiResult.Success -> {
                    db.transactions().run {
                        val now = plans.get(plan.id)
                        // changed while it was being sent: it stays pending, with the version the server now has
                        val unchanged = now != null && now.content() == stored.content()
                        db.plans().setRemote(plan.id, remoteId, result.value.version, if (unchanged) PlanEntity.REMOTE_SENT else PlanEntity.REMOTE_PENDING)
                        // what the account now holds, as far as this phone knows (the next pull brings the same)
                        val known = db.schedules().get(remoteId)
                        if (known != null) {
                            db.schedules().upsert(known.copy(version = result.value.version, state = put.state?.toJson() ?: known.state))
                        } else if (put.document != null) {
                            val name = (ScheduleReader.read(put.document) as? ScheduleResult.Readable)?.document?.name.orEmpty()
                            db.schedules().upsert(
                                ScheduleEntity(remoteId, run.accountId, result.value.version, "generated", name, put.document, put.state?.toJson(), account.deviceId, clock()),
                            )
                        }
                    }
                    run.sent++
                }
                is ApiResult.Failure -> when {
                    result.status == 409 && result.code == "schedule.not_owner" ->
                        db.plans().setRemote(plan.id, remoteId, result.currentVersion ?: plan.remoteVersion, PlanEntity.REMOTE_OTHER_PHONE)
                    result.status == 409 ->
                        db.plans().setRemote(plan.id, remoteId, result.currentVersion ?: plan.remoteVersion, PlanEntity.REMOTE_CONFLICT)
                    // deleted on the site, or not ours: this phone keeps its plan and stops sending it
                    result.status == 410 || (result.status == 404 && result.code == "not_found") -> db.plans().setRemote(plan.id, null, null, null)
                    // switched off on the server, or a server that does not know schedules: nothing more of them in this run
                    result.status == 404 || result.status == 405 -> return
                    result.status == 422 && result.code == "schedules.limit" -> db.plans().setRemote(plan.id, remoteId, plan.remoteVersion, PlanEntity.REMOTE_LIMIT)
                    result.status == 413 || result.status == 422 || (result.status == 400 && result.code == "validation_failed") ->
                        db.plans().setRemote(plan.id, remoteId, plan.remoteVersion, PlanEntity.REMOTE_REJECTED)
                    else -> fail(result)
                }
            }
        }
    }

    /** The state of a stored plan as the account keeps it, without the time of writing. */
    private suspend fun stateOf(stored: StoredPlan, rowed: List<CompletedSession>, status: String = ScheduleState.ACTIVE): ScheduleState? {
        val running = stored.toRunningPlan() ?: return null
        val remoteId = stored.plan.remoteId
        val documentWeeks = if (running.plan.request.uploaded && remoteId != null) {
            (ScheduleReader.read(db.schedules().get(remoteId)?.document.orEmpty()) as? ScheduleResult.Readable)?.document?.weeks?.size
        } else {
            null
        }
        return ScheduleState.of(running, status, null, PlanProgress().doneKeys(running, rowed), documentWeeks)
    }

    private suspend fun pushDeletions(run: Run, force: Boolean) {
        for (item in dao.items(run.accountId, SyncKind.SESSION, SyncState.PENDING_DELETE)) {
            if (!due(item, force)) continue
            when (val result = call { api.deleteSession(run.token, item.entityId) }) {
                is ApiResult.Success -> {
                    dao.finishDeletion(run.accountId, item.kind, item.entityId, SyncState.PENDING_DELETE)
                    run.deleted++
                }
                is ApiResult.Failure -> itemFailed(run, item, result)
            }
        }
    }

    private suspend fun pushSessions(run: Run, force: Boolean) {
        for (item in dao.items(run.accountId, SyncKind.SESSION, SyncState.PENDING_UPSERT)) {
            if (!due(item, force)) continue
            val entity = db.sessions().byUuid(item.entityId)
            val stored = entity?.let { sessions.get(it.id) }
            if (entity == null || stored == null || entity.demo != false) {
                dao.deleteItem(run.accountId, item.kind, item.entityId)
                continue
            }
            // a damaged sample file must not block the queue: the session then goes without its series
            val samples = runCatching { sessions.loadSamples(entity.id) }.getOrElse { if (it is CancellationException) throw it else emptyList() }
            val account = dao.account()
            if (account?.accountId != run.accountId) throw Stop(SyncResult.NotLinked)
            val upload = sessionUpload(stored.record, samples, account.heartRateConsent, run.games)
            // from here on the server may have it, so a deletion has to be told; 0 = it was deleted while being read
            if (dao.markSending(run.accountId, item.kind, item.entityId, SyncState.PENDING_UPSERT) == 0) continue
            when (val result = call { api.putSession(run.token, item.entityId, upload) }) {
                is ApiResult.Success -> {
                    dao.finish(run.accountId, item.kind, item.entityId, SyncState.PENDING_UPSERT, SyncState.SENT, null, null)
                    // remember that it went with its game, so that it is not sent again for the same announcement
                    dao.setSentValue(run.accountId, item.kind, item.entityId, // also for a race that has no result to send (stopped): it was looked at under this announcement, so it is not queued again and again
                    sentGameType(stored.record)?.let { gameMarker(run.games, device.appVersion, it) })
                    run.sent++
                }
                is ApiResult.Failure ->
                    if (result.status == 410) {
                        dao.finish(run.accountId, item.kind, item.entityId, SyncState.PENDING_UPSERT, SyncState.GONE, null, null)
                    } else {
                        itemFailed(run, item, result)
                    }
            }
        }
    }

    // ---- failures

    /** A refused item is set aside and the run goes on; anything that may pass stops the run. */
    private suspend fun itemFailed(run: Run, item: SyncItemEntity, failure: ApiResult.Failure) {
        val error = errorOf(failure)
        val refused = failure.status == 413 || failure.status == 422 || (failure.status == 400 && failure.code == "validation_failed")
        when {
            refused && item.state == SyncState.PENDING_UPSERT -> {
                dao.finish(run.accountId, item.kind, item.entityId, item.state, SyncState.REJECTED, error, device.appVersion)
                run.rejected++
            }
            // a deletion is never given up
            refused -> dao.postpone(run.accountId, item.kind, item.entityId, clock() + MAX_BACKOFF_MS, error)
            else -> {
                dao.postpone(run.accountId, item.kind, item.entityId, clock() + backoff(item.attempts + 1), error)
                fail(failure)
            }
        }
    }

    /** A failure that stops the run. */
    private suspend fun fail(failure: ApiResult.Failure): Nothing {
        // only our own "unauthenticated" unlinks: a 401 from anything in between must not
        if (failure.status == 401 && failure.code == "unauthenticated") throw Stop(revoke())
        if (failure.status == 426) {
            update { it.copy(upgradeBlockedVersion = device.appVersion, lastError = errorOf(failure)) }
            throw Stop(SyncResult.UpgradeRequired)
        }
        val error = errorOf(failure)
        val failures = (dao.account()?.failures ?: 0) + 1
        val asked = (failure.retryAfterSec ?: 0).toLong() * 1000
        val retryAt = clock() + maxOf(backoff(failures), asked).coerceAtMost(MAX_BACKOFF_MS)
        update { it.copy(failures = failures, notBefore = retryAt, lastError = error) }
        throw Stop(SyncResult.Failed(retryAt, error))
    }

    private suspend fun revoke(): SyncResult {
        update { SyncAccountEntity(installationId = it.installationId, status = SyncAccountEntity.REVOKED, accountName = it.accountName) }
        tokens.clear()
        return SyncResult.Revoked
    }

    /** An implementation that throws counts as "no response". */
    private suspend fun <T> call(request: suspend () -> ApiResult<T>): ApiResult<T> = try {
        request()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ApiResult.Failure(null)
    }

    private fun errorOf(failure: ApiResult.Failure): String = failure.code ?: failure.status?.let { "http_$it" } ?: "network"

    companion object {
        const val FIRST_BACKOFF_MS = 30_000L
        const val MAX_BACKOFF_MS = 6 * 3_600_000L
        const val PAGE_SIZE = 50
        const val FAVORITE_BATCH = 200
        private const val MAX_PAGES = 1000

        /** 30 s, doubling per failure, at most 6 hours. */
        fun backoff(failures: Int): Long = (FIRST_BACKOFF_MS shl (failures - 1).coerceIn(0, 20)).coerceAtMost(MAX_BACKOFF_MS)
    }
}

/** What the user made of a plan, without what is only about the account. */
private fun StoredPlan.content() = copy(plan = plan.copy(remoteId = null, remoteVersion = null, remoteState = null))

private val WORKOUT_ID = Regex("[a-z0-9]+(-[a-z0-9]+)*")
private const val MAX_WORKOUT_ID = 80

/** Whether the contract accepts [id] as a workout id (library slug or custom workout UUID). */
fun isWorkoutId(id: String): Boolean = id.length <= MAX_WORKOUT_ID && WORKOUT_ID.matches(id)
