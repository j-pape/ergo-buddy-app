// The server side of the sync contract (examples in contracts/sync/examples) as the sync engine sees it: typed values, no HTTP or JSON. The HTTP implementation maps these to the
// contract (dates as RFC 3339, the session body gzip compressed).
package nl.ergobuddy.storage.sync

import nl.ergobuddy.core.plan.schedule.ScheduleState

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

    suspend fun putSchedule(token: String, id: String, put: SchedulePut): ApiResult<ScheduleSaved>

    suspend fun deleteSchedule(token: String, id: String): ApiResult<Unit>
}

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    /**
     * @property status HTTP status, or null when there was no response
     * @property code the `code` of the error body, or null (also for an error that did not come from our API)
     */
    data class Failure(
        val status: Int?,
        val code: String? = null,
        val retryAfterSec: Int? = null,
        /** The `currentVersion` and `ownerDeviceId` of a refused schedule write (409). */
        val currentVersion: Int? = null,
        val ownerDeviceId: String? = null,
    ) : ApiResult<Nothing>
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
    /** What a game added; only while the server announced the game (contract 1.2), and never for a race that was not rowed to the end. */
    val game: GameUpload? = null,
)

/**
 * The result of a game as the contract has it: a race (`RaceGame`: course, time, legs, gap) or a Slingshot (rules, interrupted, total, rounds), told apart by
 * [type]. No names of others, no group rows, no checkpoints, no curves. The fields of the other game are null and not written.
 */
data class GameUpload(
    val type: String,
    val v: Int,
    val course: String? = null,
    val timeMs: Long? = null,
    /** Only for broken-2000: the hard 1000 m and the hard 500 m. */
    val legs: List<Long>? = null,
    val completed: Boolean = true,
    val gap: Boolean? = null,
    /** PM5, WATERROWER or OTHER. */
    val machine: String? = null,
    /** Slingshot: the rules version of the game, whether a round was interrupted, the points of the five rounds added up, and the rounds. */
    val rules: Int? = null,
    val interrupted: Boolean? = null,
    val total: Int? = null,
    val rounds: List<RoundUpload>? = null,
)

/** One round of a Slingshot as sent: the whole watts of its strokes added up, the number of strokes, and whether the rower went quiet in it. */
data class RoundUpload(val points: Int, val strokes: Int, val interrupted: Boolean)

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
    /** VROUW, MAN or ONBEKEND; only while the server named `sex` in `profileFields` (contract 1.2), else null and not sent. */
    val sex: String? = null,
)

/** A write of a schedule: [document] (JSON text) and/or [state]; at least one. [baseVersion] 0 for a schedule the server does not have yet. */
data class SchedulePut(val baseVersion: Int, val document: String?, val state: ScheduleState?, val takeOver: Boolean)

data class ScheduleSaved(val version: Int)

data class FavoriteChange(val workoutId: String, val favorite: Boolean)

data class ChangesPage(
    val changes: List<RemoteChange>,
    val cursor: String,
    val hasMore: Boolean,
    val heartRateConsent: Boolean,
    /** Profile fields the server asks for beyond the usual ones (contract 1.2); empty for an older server. */
    val profileFields: Set<String> = emptySet(),
    /** Since when it asks; a new value means: send the profile again. */
    val profileFieldsSince: String? = null,
    /** The games whose result a session may carry, with the highest version understood; empty for an older server. */
    val games: Map<String, Int> = emptyMap(),
)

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

    /** A schedule of the account; [document] is JSON text as received, [ownerDeviceId] the phone that runs it. */
    data class Schedule(
        val id: String,
        val version: Int,
        val source: String,
        val document: String,
        val state: ScheduleState?,
        val ownerDeviceId: String?,
    ) : RemoteChange

    data class ScheduleDeleted(val id: String) : RemoteChange

    /** A type this app does not know: skipped. */
    data object Unknown : RemoteChange
}
