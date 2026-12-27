package nl.ergobuddy.storage.sync

import nl.ergobuddy.core.plan.schedule.ScheduleState
import kotlinx.coroutines.CancellationException

enum class Op { LINK, UNLINK, PUT_SESSION, DELETE_SESSION, PUT_PROFILE, PUT_FAVORITES, CHANGES, PUT_SCHEDULE, DELETE_SCHEDULE }

/** How a request goes wrong. [applied]: the server did the work, only the response got lost. */
sealed interface Fault {
    val applied: Boolean

    data class Answer(val status: Int?, val code: String? = null, val retryAfterSec: Int? = null, override val applied: Boolean = false) : Fault

    /** The app's process dies during the request. */
    data class Death(override val applied: Boolean) : Fault
}

/** An in-memory server that follows the sync contract, with faults that can be planned per operation. */
class FakeSyncServer : SyncApi {
    class Account(val id: String) {
        var consent = true

        /** What the changes page says since contract 1.2. */
        var profileFields: Set<String> = emptySet()
        var profileFieldsSince: String? = null
        var games: Map<String, Int> = emptyMap()
        val sessions = LinkedHashMap<String, SessionUpload>()
        val deleted = mutableSetOf<String>()
        var profile: ProfileSnapshot? = null

        /** Workouts and favourites, each with the sequence number of its last change. */
        val rows = LinkedHashMap<String, Pair<Long, RemoteChange>>()
        private var seq = 0L

        fun publish(change: RemoteChange) {
            val key = when (change) {
                is RemoteChange.Workout -> "w:${change.id}"
                is RemoteChange.WorkoutDeleted -> "w:${change.id}"
                is RemoteChange.Favorite -> "f:${change.workoutId}"
                is RemoteChange.Schedule -> "s:${change.id}"
                is RemoteChange.ScheduleDeleted -> "s:${change.id}"
                RemoteChange.Unknown -> "u:${seq + 1}"
            }
            rows[key] = ++seq to change
        }

        /** A schedule as the server holds it. [owner] is a device id. */
        class Schedule(var version: Int, val source: String, var document: String, var state: ScheduleState?, var owner: String?)

        val schedules = LinkedHashMap<String, Schedule>()
        val goneSchedules = mutableSetOf<String>()
        var schedulesOff = false

        fun publishSchedule(id: String) {
            val s = schedules.getValue(id)
            publish(RemoteChange.Schedule(id, s.version, s.source, s.document, s.state, s.owner))
        }

        /** The website makes a schedule (an uploaded one). */
        fun uploadSchedule(id: String, document: String) {
            schedules[id] = Schedule(1, "uploaded", document, null, null)
            publishSchedule(id)
        }

        /** The website deletes a schedule. */
        fun deleteScheduleOnSite(id: String) {
            val version = schedules.remove(id)?.version ?: 0
            goneSchedules += id
            publish(RemoteChange.ScheduleDeleted(id))
            check(version >= 0)
        }

        /** Another phone writes the state of a schedule and owns it from then on. */
        fun otherPhoneRuns(id: String, state: ScheduleState) {
            schedules.getValue(id).apply { this.state = state; owner = "another-phone" }
            publishSchedule(id)
        }

        val favorites get() = rows.values.mapNotNull { it.second as? RemoteChange.Favorite }.filter { it.favorite }.map { it.workoutId }.toSet()
    }

    val accounts = mutableMapOf<String, Account>()
    private val codes = mutableMapOf<String, String>()

    /** token to (account id, installation id) */
    val tokens = mutableMapOf<String, Pair<String, String>>()
    private var issued = 0
    val log = mutableListOf<Op>()
    val faults = mutableMapOf<Op, ArrayDeque<Fault?>>()
    var pageLimit = 100

    /** Runs during a request, before the server does its work: to change things on the phone "while the request is underway". */
    var during: suspend (Op) -> Unit = {}

    fun account(id: String = "acc-1") = accounts.getOrPut(id) { Account(id) }

    fun newCode(accountId: String = "acc-1", code: String = "48291573"): String {
        account(accountId)
        codes[code] = accountId
        return code
    }

    fun fail(op: Op, vararg fault: Fault?) { faults.getOrPut(op) { ArrayDeque() }.addAll(fault) }

    private suspend fun <T> handle(op: Op, work: () -> ApiResult<T>): ApiResult<T> {
        log += op
        during(op)
        val fault = faults[op]?.removeFirstOrNull() ?: return work()
        if (fault.applied) work()
        return when (fault) {
            is Fault.Answer -> ApiResult.Failure(fault.status, fault.code, fault.retryAfterSec)
            is Fault.Death -> throw CancellationException("process died")
        }
    }

    private fun <T> authorized(token: String, work: (Account) -> ApiResult<T>): ApiResult<T> {
        val (accountId, _) = tokens[token] ?: return ApiResult.Failure(401, "unauthenticated")
        return work(account(accountId))
    }

    override suspend fun link(request: LinkRequest) = handle(Op.LINK) {
        val accountId = codes.remove(request.code) ?: return@handle ApiResult.Failure(422, "link_code_invalid")
        tokens.entries.removeAll { it.value == accountId to request.installationId }
        val token = "token-${++issued}"
        tokens[token] = accountId to request.installationId
        ApiResult.Success(LinkResponse(token, "device-$issued", accountId, "Account $accountId", account(accountId).consent))
    }

    override suspend fun unlink(token: String) = handle(Op.UNLINK) { authorized(token) { tokens.remove(token); ApiResult.Success(Unit) } }

    override suspend fun putSession(token: String, id: String, session: SessionUpload) = handle(Op.PUT_SESSION) {
        authorized(token) { a ->
            if (id in a.deleted) return@authorized ApiResult.Failure(410, "gone")
            a.sessions[id] = if (a.consent) session else session.withoutHeartRate()
            ApiResult.Success(Unit)
        }
    }

    private fun SessionUpload.withoutHeartRate() = copy(
        avgHeartRate = null, heartRateSource = null, blocks = blocks.map { it.copy(avgHeartRate = null) }, series = series?.copy(heartRate = null),
    )

    override suspend fun deleteSession(token: String, id: String) = handle(Op.DELETE_SESSION) {
        authorized(token) { a ->
            a.sessions.remove(id)
            a.deleted += id
            ApiResult.Success(Unit)
        }
    }

    override suspend fun putProfile(token: String, profile: ProfileSnapshot) = handle(Op.PUT_PROFILE) {
        authorized(token) { it.profile = profile; ApiResult.Success(Unit) }
    }

    override suspend fun putFavorites(token: String, changes: List<FavoriteChange>) = handle(Op.PUT_FAVORITES) {
        authorized(token) { a ->
            // as the real server: one bad id refuses the whole batch
            if (changes.any { !isWorkoutId(it.workoutId) }) return@authorized ApiResult.Failure(422, "validation_failed")
            changes.forEach { a.publish(RemoteChange.Favorite(it.workoutId, it.favorite)) }
            ApiResult.Success(Unit)
        }
    }

    /** token to device id, as the link response gave it */
    private fun deviceOf(token: String) = "device-" + token.removePrefix("token-")

    override suspend fun putSchedule(token: String, id: String, put: SchedulePut) = handle(Op.PUT_SCHEDULE) {
        authorized(token) { a ->
            if (a.schedulesOff) return@authorized ApiResult.Failure(404, "schedules_off")
            if (id in a.goneSchedules) return@authorized ApiResult.Failure(410, "gone")
            if (put.document == null && put.state == null) return@authorized ApiResult.Failure(422, "validation_failed")
            val device = deviceOf(token)
            val current = a.schedules[id]
            if (current == null) {
                if (put.document == null || put.state == null || put.baseVersion != 0) return@authorized ApiResult.Failure(422, "validation_failed")
                if (a.schedules.size >= 50) return@authorized ApiResult.Failure(422, "schedules.limit")
                a.schedules[id] = Account.Schedule(1, "generated", put.document, put.state, device)
                a.publishSchedule(id)
                return@authorized ApiResult.Success(ScheduleSaved(1))
            }
            if (current.owner != null && current.owner != device && !put.takeOver) {
                return@authorized ApiResult.Failure(409, "schedule.not_owner", currentVersion = current.version, ownerDeviceId = current.owner)
            }
            val newDocument = put.document != null && put.document != current.document
            if (newDocument && put.baseVersion != current.version) {
                return@authorized ApiResult.Failure(409, "schedule.conflict", currentVersion = current.version, ownerDeviceId = current.owner)
            }
            if (newDocument) { current.document = put.document!!; current.version++ }
            if (put.state != null) current.state = put.state
            current.owner = device
            a.publishSchedule(id)
            ApiResult.Success(ScheduleSaved(current.version))
        }
    }

    override suspend fun deleteSchedule(token: String, id: String) = handle(Op.DELETE_SCHEDULE) {
        authorized(token) { a ->
            a.schedules.remove(id)
            a.goneSchedules += id
            a.publish(RemoteChange.ScheduleDeleted(id))
            ApiResult.Success(Unit)
        }
    }

    override suspend fun changes(token: String, cursor: String?, limit: Int) = handle(Op.CHANGES) {
        authorized(token) { a ->
            val after = if (cursor == null) 0L else cursor.toLongOrNull() ?: return@authorized ApiResult.Failure(400, "invalid_cursor")
            val newer = a.rows.values.filter { it.first > after }.sortedBy { it.first }
            val page = newer.take(minOf(limit, pageLimit))
            ApiResult.Success(ChangesPage(page.map { it.second }, "${page.lastOrNull()?.first ?: after}", newer.size > page.size, a.consent, a.profileFields, a.profileFieldsSince, a.games))
        }
    }
}

class MemoryTokenStore : TokenStore {
    var token: String? = null
    override suspend fun read() = token
    override suspend fun write(token: String) { this.token = token }
    override suspend fun clear() { token = null }
}
