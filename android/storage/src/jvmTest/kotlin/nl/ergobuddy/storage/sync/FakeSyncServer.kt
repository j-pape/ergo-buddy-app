package nl.ergobuddy.storage.sync

import kotlinx.coroutines.CancellationException

enum class Op { LINK, UNLINK, PUT_SESSION, DELETE_SESSION, PUT_PROFILE, PUT_FAVORITES, CHANGES }

/** How a request goes wrong. [applied]: the server did the work, only the response got lost. */
sealed interface Fault {
    val applied: Boolean

    data class Answer(val status: Int?, val code: String? = null, val retryAfterSec: Int? = null, override val applied: Boolean = false) : Fault

    /** The app's process dies during the request. */
    data class Death(override val applied: Boolean) : Fault
}

/** An in-memory server that follows `contracts/sync/openapi.yaml`, with faults that can be planned per operation. */
class FakeSyncServer : SyncApi {
    class Account(val id: String) {
        var consent = true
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
                RemoteChange.Unknown -> "u:${seq + 1}"
            }
            rows[key] = ++seq to change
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

    override suspend fun changes(token: String, cursor: String?, limit: Int) = handle(Op.CHANGES) {
        authorized(token) { a ->
            val after = if (cursor == null) 0L else cursor.toLongOrNull() ?: return@authorized ApiResult.Failure(400, "invalid_cursor")
            val newer = a.rows.values.filter { it.first > after }.sortedBy { it.first }
            val page = newer.take(minOf(limit, pageLimit))
            ApiResult.Success(ChangesPage(page.map { it.second }, "${page.lastOrNull()?.first ?: after}", newer.size > page.size, a.consent))
        }
    }
}

class MemoryTokenStore : TokenStore {
    var token: String? = null
    override suspend fun read() = token
    override suspend fun write(token: String) { this.token = token }
    override suspend fun clear() { token = null }
}
