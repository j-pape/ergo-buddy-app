package nl.ergobuddy.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A favourite workout: a library slug or the id of a custom workout. */
@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val workoutId: String, val createdAt: Long)

/** A custom or shared workout: the document of `contracts/workout.schema.json` as received, plus where it came from. */
@Entity(tableName = "custom_workouts")
data class CustomWorkoutEntity(
    @PrimaryKey val id: String,
    /** `OWN` (filter "Eigen") or `SHARED` (filter "Gedeeld"). */
    val origin: String,
    val name: String,
    val category: String?,
    val sharedBy: String?,
    /** Version on the server; goes up with every edit. */
    val version: Int,
    /** `schemaVersion` of [document]. */
    val schemaVersion: Int,
    /** JSON text. */
    val document: String,
    /** The account it was synchronised from; null = added on this phone without an account. */
    val accountId: String?,
    /** Code of the share link it was added with, or null. */
    val shareCode: String?,
    val updatedAt: Long,
) {
    companion object {
        const val OWN = "OWN"
        const val SHARED = "SHARED"
    }
}

/** The fitness measurement of a session (at most one): the raw means; the index is computed from them. */
@Entity(
    tableName = "fitness_measurements",
    foreignKeys = [ForeignKey(SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class FitnessMeasurementEntity(
    @PrimaryKey val sessionId: Long,
    val timeMs: Long,
    val machine: String,
    val heartRateSource: String,
    val avgPowerW: Double,
    val avgHeartRate: Double,
    val avgSpm: Double?,
    val ftpW: Int,
    val blockIndex: Int,
)

/** A training plan: the answers of the wizard and the state of the running plan. Progress is derived from the sessions, not stored. */
@Entity(tableName = "plans")
data class PlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** [ACTIVE], `FINISHED` or `STOPPED`. */
    val status: String,
    val createdAt: Long,
    val goal: String,
    /** Number of weeks asked for; null for a race plan. */
    val weeks: Int?,
    val perWeek: Int,
    val maxMinutes: Int,
    val level: String,
    val startEpochDay: Long,
    /** JSON array of weekdays 1..7; empty = no fixed days. */
    val fixedDays: String,
    val raceEpochDay: Long?,
    val raceDistanceM: Int?,
    val ftpAtStartW: Int?,
    val pausedSince: Long?,
    val missedAnsweredThrough: Long?,
    val revision: Int,
    // ---- version 3: long-distance races
    /** Minutes rowing and minutes off per turn of a race rowed in turns; both null when rowed alone. */
    val turnOnMinutes: Int? = null,
    val turnOffMinutes: Int? = null,
    /** Weekday 1..7 of the long day; null for a plan without one. */
    val longDay: Int? = null,
    /** The longest spell of the long day; null for a plan without one. */
    val longDayMinutes: Int? = null,
    /** Start on race day in minutes after midnight, if the rower filled it in. */
    val raceStartMinute: Int? = null,
    // ---- version 5: schedules that somebody else made
    /** [GENERATED] (made by the planner of this app) or [UPLOADED] (a schedule document). */
    @ColumnInfo(defaultValue = "'GENERATED'") val source: String = GENERATED,
    /** The name of an uploaded schedule; null for a generated plan. */
    val title: String? = null,
    /** The id of the schedule on the server, once it is in the account. */
    val remoteId: String? = null,
    /** The version of the schedule the server has of this plan. */
    val remoteVersion: Int? = null,
    /** What is left to do for the server: null, [REMOTE_PENDING] or [REMOTE_SENT]. */
    val remoteState: String? = null,
    /** Keys of trainings done on the phone that ran the plan before (a plan taken over), comma separated; null for none. */
    val doneElsewhere: String? = null,
) {
    companion object {
        const val ACTIVE = "ACTIVE"
        const val GENERATED = "GENERATED"
        const val UPLOADED = "UPLOADED"
        const val REMOTE_PENDING = "PENDING"
        const val REMOTE_SENT = "SENT"
        /** Pending, and this phone takes the schedule over from the phone that runs it. */
        const val REMOTE_TAKEOVER = "TAKEOVER"
        /** Another phone runs it: nothing is sent until the user takes it over here. */
        const val REMOTE_OTHER_PHONE = "OTHER_PHONE"
        /** The account has a newer version of the document: the user chooses before anything is sent. */
        const val REMOTE_CONFLICT = "CONFLICT"
        /** The account refused the schedule: it is tried again after the next change of the plan. */
        const val REMOTE_REJECTED = "REJECTED"
        /** The user chose the version at the account for a conflict; it is applied as soon as it has been pulled. */
        const val REMOTE_TAKE_ACCOUNT = "TAKE_ACCOUNT"
        /** The account holds as many schedules as it allows: this one stays on the phone. */
        const val REMOTE_LIMIT = "LIMIT"
    }
}

/** An own workout of an uploaded schedule: the workout document as the schedule had it. [workoutId] is the id the sessions and the plan use. */
@Entity(
    tableName = "plan_own_workouts",
    primaryKeys = ["planId", "workoutId"],
    foreignKeys = [ForeignKey(PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE)],
)
data class PlanOwnWorkoutEntity(
    val planId: Long,
    val workoutId: String,
    val document: String,
)

@Entity(
    tableName = "plan_weeks",
    primaryKeys = ["planId", "number"],
    foreignKeys = [ForeignKey(PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE)],
)
data class PlanWeekEntity(
    val planId: Long,
    val number: Int,
    /** JSON array of the epoch days of the Mondays in which this week was or is active. */
    val mondays: String,
    val kind: String,
    val skipped: Boolean,
    /** Version 5: what the maker of an uploaded schedule wrote with this week. */
    val note: String? = null,
)

@Entity(
    tableName = "planned_workouts",
    primaryKeys = ["planId", "weekNumber", "position"],
    foreignKeys = [ForeignKey(PlanWeekEntity::class, parentColumns = ["planId", "number"], childColumns = ["planId", "weekNumber"], onDelete = ForeignKey.CASCADE)],
)
data class PlannedWorkoutEntity(
    val planId: Long,
    val weekNumber: Int,
    val position: Int,
    /** Stable key within the plan. */
    val workoutKey: String,
    val workoutId: String,
    val weekday: Int?,
    val importance: String,
    val stimulus: String,
    val load: Int,
    /** Version 5: the note a schedule has with this training. */
    val note: String? = null,
)

/** The single row ([ID] = 1) about the link with an account. The device token is not here but in the platform's `TokenStore`. */
@Entity(tableName = "sync_account")
data class SyncAccountEntity(
    @PrimaryKey val id: Int = ID,
    /** Made at first use, sent when linking. */
    val installationId: String,
    /** [NOT_LINKED], [LINKED] or [REVOKED] (the server no longer accepts the token). */
    val status: String = NOT_LINKED,
    val accountId: String? = null,
    val accountName: String? = null,
    val deviceId: String? = null,
    val linkedAt: Long? = null,
    val heartRateConsent: Boolean = false,
    val cursor: String? = null,
    /** The contract version [cursor] was obtained with; another version pulls everything again. */
    val cursorContract: Int = 0,
    val lastSyncAt: Long? = null,
    /** Code of the last failure, or null after a successful sync. */
    val lastError: String? = null,
    val failures: Int = 0,
    val notBefore: Long = 0,
    /** The app version the server refused with "upgrade required". */
    val upgradeBlockedVersion: String? = null,
    /** Version 5: the owner allowed schedules to go to the account. */
    @ColumnInfo(defaultValue = "0") val schedulesConsent: Boolean = false,
    /** The app version [cursor] was obtained with: after an update the cursor is dropped, or schedules pulled past before it would stay unseen. */
    val cursorAppVersion: String? = null,
    /** The question "Schema's meesturen?" was answered (yes or no); it is not asked again. */
    @ColumnInfo(defaultValue = "0") val schedulesAsked: Boolean = false,
    /** Withdrawn with "also delete": every schedule this account was sent is deleted at the account, tried again until it worked. */
    @ColumnInfo(defaultValue = "0") val schedulesWipe: Boolean = false,
) {
    companion object {
        const val ID = 1
        const val NOT_LINKED = "NOT_LINKED"
        const val LINKED = "LINKED"
        const val REVOKED = "REVOKED"
    }
}

/**
 * What has to be or has been sent to an account: the outbox, the sync state and the tombstones in one. Rows stay after unlinking, so linking the same
 * account again continues where it was.
 */
@Entity(tableName = "sync_items", primaryKeys = ["accountId", "kind", "entityId"], indices = [Index("kind", "entityId")])
data class SyncItemEntity(
    val accountId: String,
    /** [SyncKind]. */
    val kind: String,
    /** Session uuid, workout id, or [SyncKind.PROFILE_ID]. */
    val entityId: String,
    /** [SyncState]. */
    val state: String,
    /** A request about it may have reached the server, so deleting it locally must be told. */
    val mayBeOnServer: Boolean = false,
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0,
    val lastError: String? = null,
    val rejectedByVersion: String? = null,
    /** For the profile: what was last sent, to see whether it changed. */
    val sentValue: String? = null,
)

object SyncKind {
    const val SESSION = "SESSION"
    const val FAVORITE = "FAVORITE"
    const val PROFILE = "PROFILE"
    const val PROFILE_ID = "profile"
}

object SyncState {
    const val PENDING_UPSERT = "PENDING_UPSERT"
    const val PENDING_DELETE = "PENDING_DELETE"
    const val SENT = "SENT"

    /** Deleted on the server: never sent again. */
    const val GONE = "GONE"

    /** Refused by the server; tried again by a newer app version. */
    const val REJECTED = "REJECTED"

    /** A session the user chose not to send to this account. */
    const val DECLINED = "DECLINED"
}

/** The single row ([ID] = 1) of what the test suggestion of fitness tracking remembers (`TestAdviceState`). */
@Entity(tableName = "test_advice")
data class TestAdviceEntity(
    @PrimaryKey val id: Int = ID,
    /** The comparison starts over after this moment; null = since the first measurement. */
    val comparisonSinceMs: Long?,
    /** No suggestion before this time. */
    val quietUntilMs: Long?,
    /** A test is the next workout. */
    val testPlanned: Boolean,
) {
    companion object {
        const val ID = 1
    }
}

/**
 * A schedule of the account as the server has it (an uploaded one from the website, or a generated one of this or another phone). Whether it runs here
 * is in the plan with the same [remoteId]. [state] is the JSON of the contract's `ScheduleState`, null as long as no phone has written one.
 */
@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey val remoteId: String,
    val accountId: String,
    val version: Int,
    val source: String,
    val name: String,
    val document: String,
    val state: String? = null,
    val ownerDeviceId: String? = null,
    val receivedAt: Long = 0,
)
