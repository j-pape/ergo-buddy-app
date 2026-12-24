// The server side of contracts/sync/openapi.yaml as the sync engine sees it: typed values, no HTTP or JSON. The HTTP implementation maps these to the
// contract (dates as RFC 3339, the session body gzip compressed).
package nl.ergobuddy.storage.sync

/** The contract version this app speaks (header `X-Sync-Contract`). */
const val SYNC_CONTRACT = 1

interface SyncApi {
    suspend fun link(request: LinkRequest): ApiResult<LinkResponse>

    suspend fun unlink(token: String): ApiResult<Unit>

    suspend fun putSession(token: String, id: String, session: SessionUpload): ApiResult<Unit>

    suspend fun deleteSession(token: String, id: String): ApiResult<Unit>

    suspend fun putProfile(token: String, profile: ProfileSnapshot): ApiResult<Unit>

    suspend fun putFavorites(token: String, changes: List<FavoriteChange>): ApiResult<Unit>

    suspend fun changes(token: String, cursor: String?, limit: Int): ApiResult<ChangesPage>
}

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    /**
     * @property status HTTP status, or null when there was no response
     * @property code the `code` of the error body, or null (also for an error that did not come from our API)
     */
    data class Failure(val status: Int?, val code: String? = null, val retryAfterSec: Int? = null) : ApiResult<Nothing>
}

data class LinkRequest(val code: String, val installationId: String, val deviceName: String, val platform: String, val appVersion: String) {
    /** Without the code, so it cannot end up in a log. */
    override fun toString() = "LinkRequest(installationId=$installationId)"
}

data class LinkResponse(
    val token: String,
    val deviceId: String,
    val accountId: String,
    val accountName: String,
    val heartRateConsent: Boolean,
) {
    /** Without the token, so it cannot end up in a log. */
    override fun toString() = "LinkResponse(deviceId=$deviceId, accountId=$accountId)"
}

data class SessionUpload(
    val workoutId: String?,
    val workoutName: String,
    val startedAtMs: Long,
    val durationS: Int,
    val distanceM: Int?,
    val avgPowerW: Int?,
    val avgSplitS: Int?,
    val avgSpm: Int?,
    val avgHeartRate: Int?,
    val timeInTargetPct: Int?,
    val ftpUsedW: Int?,
    val ftpEstimated: Boolean,
    val ftpCandidateW: Int?,
    val completed: Boolean,
    val machine: String?,
    val heartRateSource: String?,
    val blocks: List<BlockUpload>,
    val series: SeriesUpload?,
)

data class BlockUpload(
    val index: Int,
    val name: String,
    val kind: String,
    val targetText: String,
    val durationS: Int,
    val inTargetPct: Int?,
    val avgPowerW: Int?,
    val avgHeartRate: Int?,
)

/** Series format 1: columns of equal length; [heartRate] is null without consent. */
data class SeriesUpload(val t: List<Int>, val powerW: List<Int?>, val spm: List<Int?>, val heartRate: List<Int?>?)

data class ProfileSnapshot(
    val ftpW: Int,
    val ftpEstimated: Boolean,
    val ftpTestedAtMs: Long?,
    val weightKg: Double,
    val powerZoneLowerBoundsPct: List<Int>,
    val maxHeartRate: Int?,
    val maxHeartRateEstimated: Boolean?,
    val restingHeartRate: Int?,
    val heartRateZoneLowerBounds: List<Int>?,
)

data class FavoriteChange(val workoutId: String, val favorite: Boolean)

data class ChangesPage(val changes: List<RemoteChange>, val cursor: String, val hasMore: Boolean, val heartRateConsent: Boolean)

sealed interface RemoteChange {
    data class Workout(
        val id: String,
        /** `own` or `shared`. */
        val origin: String,
        val version: Int,
        val name: String,
        val category: String?,
        val sharedBy: String?,
        val schemaVersion: Int,
        /** The workout document as JSON text, stored as received. */
        val document: String,
    ) : RemoteChange

    data class WorkoutDeleted(val id: String) : RemoteChange

    data class Favorite(val workoutId: String, val favorite: Boolean) : RemoteChange

    /** A type this app does not know: skipped. */
    data object Unknown : RemoteChange
}
