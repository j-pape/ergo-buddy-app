package nl.ergobuddy.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** The single profile row ([ID] = 1). Enum fields are stored by name; zone bounds as JSON text (an array of integers) or null for the defaults. */
@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: Int = ID,
    val name: String,
    val birthYear: Int,
    /** `VROUW`, `MAN` or `ONBEKEND`; null = not asked. */
    val sex: String?,
    val weightKg: Double,
    val heightCm: Int?,
    val maxHr: Int?,
    val restHr: Int?,
    val ftpW: Int?,
    val ftpTestedAt: Long?,
    /** `PERCENT_MAX` or `KARVONEN`. */
    val hrZoneMethod: String,
    /** JSON array of 5 percentages (lower bounds of power zones 2..6 as percent of FTP), or null. */
    val powerZoneBounds: String?,
    /** JSON array of 4 bpm values (lower bounds of heart rate zones 2..5), or null. */
    val hrZoneBounds: String?,
    val createdAt: Long,
    val onboardingDone: Boolean,
) {
    companion object {
        const val ID = 1
    }
}

/** A paired ergometer or heart rate strap (remembered after pairing). */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val address: String,
    val name: String,
    /** Name of `BleDeviceKind`: `FTMS_ROWER`, `PM5` or `HEART_RATE`. */
    val kind: String,
    val lastSeen: Long,
)

/** A finished or stopped workout. The 1 Hz series lives in a file ([samplesPath], relative to the storage root); null if there is none. */
@Entity(tableName = "sessions", indices = [Index("startedAt"), Index("uuid", unique = true)])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable id of the library workout; null for a workout that is not from the library. */
    val workoutId: String?,
    val workoutName: String,
    /** Epoch milliseconds. */
    val startedAt: Long,
    val durationS: Int,
    val distanceM: Int?,
    val avgPowerW: Int?,
    val avgHr: Int?,
    val avgSplitS: Int?,
    val avgSpm: Int?,
    val timeInTargetPct: Int?,
    /** The FTP the targets were resolved with, so the result can be re-interpreted after the FTP changes. */
    val ftpUsedW: Int?,
    val ftpEstimated: Boolean,
    val completed: Boolean,
    /** FTP derived from a valid FTP test in this session; null otherwise. The app offers it as the new FTP. */
    val ftpCandidateW: Int?,
    val samplesPath: String?,
    /** Stable id across devices and the server (UUIDv7 layout); [id] is only the local key. */
    @ColumnInfo(defaultValue = "") val uuid: String,
    /** True: rowed on the simulated rower. Null: not known (sessions from schema version 1). Only `false` is ever sent to the server. */
    val demo: Boolean? = null,
    /** Name of the `ErgDeviceKind`, or null. */
    val machineKind: String? = null,
    /** Stable identifier of the machine where known; stays on the device. */
    val machineId: String? = null,
    /** `STRAP`, `ERGOMETER`, `NONE`, or null = not known. */
    val heartRateSource: String? = null,
    /** The workout was an FTP test: it never counts for fitness tracking. */
    @ColumnInfo(defaultValue = "0") val ftpTest: Boolean = false,
    /** What a game left on the session (type, version and its own fields, as JSON); null for every other session. Not sent to the server. */
    val game: String? = null,
    /**
     * The energy generated in the session in Wh, unrounded; null = none could be computed (no power at all). Local only: not sent to the server and
     * not in the export. Read it only when [energyVersion] is current.
     */
    val energyWh: Double? = null,
    /** The version of the rule that computed [energyWh] (`Energy.VERSION`); 0 = not computed yet (a session from before, or just imported). */
    @ColumnInfo(defaultValue = "0") val energyVersion: Int = 0,
    /** Id of the comparison shown with the energy (`EnergyComparisons`); null = none. Local only. */
    val comparisonId: String? = null,
)

/** Result of one block of a session. */
@Entity(
    tableName = "session_blocks",
    foreignKeys = [ForeignKey(SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class SessionBlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    @ColumnInfo(name = "idx") val index: Int,
    val name: String,
    /** Name of the `BlockKind`. */
    val kind: String,
    val targetText: String,
    val durationS: Int,
    val inTargetPct: Int?,
    val avgPowerW: Int?,
    val avgHr: Int?,
)
