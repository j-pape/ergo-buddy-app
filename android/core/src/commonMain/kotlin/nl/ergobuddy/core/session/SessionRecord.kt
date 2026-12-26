package nl.ergobuddy.core.session

import nl.ergobuddy.core.workout.BlockKind

/** One point of the 1 Hz series of a session; a missing value is null (never made up). Split in whole seconds per 500 m. */
data class SamplePoint(val tSec: Int, val powerW: Int?, val heartRate: Int?, val spm: Int?, val splitSec: Int?)

/** Result of one block as it was rowed ([durationSec] is the time actually rowed in the block, shorter if the workout was stopped inside it). */
data class BlockRecord(
    val index: Int,
    val name: String,
    val kind: BlockKind,
    /** Target as text with unit, e.g. `210–230 W`; empty for a block without target. */
    val targetText: String,
    val durationSec: Int,
    /** Percentage 0..100 of the time on target; null for a block without target. */
    val inTargetPct: Int?,
    val avgPowerW: Int?,
    val avgHeartRate: Int?,
)

/**
 * A finished or stopped workout, ready to store.
 *
 * @property ftpUsedW the FTP the targets were resolved with ([ftpEstimated] = it was an estimate), so a result can be re-interpreted later
 * @property ftpCandidateW FTP derived from a valid FTP test in this session (20 minute test: average x 0.95; ramp test: its result); null otherwise
 */
data class SessionRecord(
    val workoutId: String?,
    val workoutName: String,
    val startedAtMs: Long,
    val durationSec: Int,
    val distanceM: Int?,
    val avgPowerW: Int?,
    val avgHeartRate: Int?,
    val avgSplitSec: Int?,
    val avgSpm: Int?,
    val timeInTargetPct: Int?,
    val ftpUsedW: Int?,
    val ftpEstimated: Boolean,
    val completed: Boolean,
    val ftpCandidateW: Int?,
    val blocks: List<BlockRecord>,
    val samples: List<SamplePoint>,
    /** What recorded the session; null = not known (sessions from before this was stored). */
    val source: RecordingSource? = null,
    /** Set when the session was a game (a race): its type, version and fields; null for every other session. See [GameRecord]. */
    val game: GameRecord? = null,
)

/** Where a finished session goes; implemented by the storage module. Kept as an interface so the UI layer does not depend on the database. */
interface SessionSink {
    /** Stores the session and returns its id. */
    suspend fun save(record: SessionRecord): Long
}

/**
 * Average split to show for a session: the split of the average power (Concept2 formula), the same for every device.
 * Computed on display, so sessions recorded before this rule (with the machine's own split in [SessionRecord.avgSplitSec]) show correctly too.
 * No power, no split: the stored value is never used as a fallback.
 */
val SessionRecord.displayAvgSplitSec: Int? get() = avgPowerW?.let { nl.ergobuddy.core.profile.Pace.splitSec(it.toDouble()) }

/** Split of a sample point, derived from its power (older files hold the machine's split in [SamplePoint.splitSec]). */
val SamplePoint.displaySplitSec: Int? get() = powerW?.let { nl.ergobuddy.core.profile.Pace.splitSec(it.toDouble()) }

/** Rowed on the demo (simulated) ergometer: such sessions never count in totals and suggestions. Unknown counts as not demo. */
val SessionRecord.isDemo: Boolean get() = source?.demo == true
