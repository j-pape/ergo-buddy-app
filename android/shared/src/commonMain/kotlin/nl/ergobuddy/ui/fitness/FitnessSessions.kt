package nl.ergobuddy.ui.fitness

import nl.ergobuddy.core.fitness.BlockRejection
import nl.ergobuddy.core.fitness.FitnessBlock
import nl.ergobuddy.core.fitness.FitnessMeasurement
import nl.ergobuddy.core.fitness.FitnessSample
import nl.ergobuddy.core.fitness.FitnessWorkout
import nl.ergobuddy.core.fitness.HeartRateSource
import nl.ergobuddy.core.fitness.MeasurementResult
import nl.ergobuddy.core.fitness.TestAdviceState
import nl.ergobuddy.core.fitness.WorkoutRejection
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.storage.FitnessMeasurementEntity
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.storage.TestAdviceEntity

/** Stored for a session from before the app knew what recorded it. */
internal const val UNKNOWN = "UNKNOWN"

/** When the session was over (the clock time rowed; pauses are not stored). */
internal val StoredSession.endedAtMs: Long get() = record.startedAtMs + record.durationSec * 1000L

/** A finished FTP test with a result: it starts a new baseline. A stopped or failed test does not. */
internal val StoredSession.isValidFtpTest: Boolean
    get() = FtpTest.isTest(record.workoutId) && record.ftpCandidateW != null && !record.isDemo

/**
 * A stored session in the shape the fitness rules need. Blocks follow each other on the workout clock. Pauses are not stored, so no block counts as
 * paused; the evenness rule rejects a standstill inside the measured window.
 */
internal fun StoredSession.toFitnessWorkout(samples: List<SamplePoint>, maxHr: Int, restHr: Int?): FitnessWorkout {
    var at = 0
    val blocks = record.blocks.sortedBy { it.index }.map { block ->
        FitnessBlock(block.kind, at, at + block.durationSec).also { at += block.durationSec }
    }
    val source = when (record.source?.heartRateSource) {
        RecordingSource.STRAP -> HeartRateSource.STRAP
        RecordingSource.ERGOMETER -> HeartRateSource.ERGOMETER
        RecordingSource.NONE -> HeartRateSource.NONE
        // not recorded: a session with a heart rate had a source, we just do not know which
        else -> if (samples.any { it.heartRate != null }) HeartRateSource.STRAP else HeartRateSource.NONE
    }
    return FitnessWorkout(
        startedAtMs = record.startedAtMs,
        machine = record.source?.machineKind ?: "",
        heartRateSource = source,
        demo = record.isDemo,
        ftpW = record.ftpUsedW ?: 0,
        maxHr = maxHr,
        restingHr = restHr,
        blocks = blocks,
        samples = samples.map { FitnessSample(it.tSec, it.powerW?.toDouble(), it.heartRate?.toDouble(), it.spm?.toDouble()) },
        ftpTest = FtpTest.isTest(record.workoutId),
    )
}

internal fun FitnessMeasurement.toEntity(session: StoredSession) = FitnessMeasurementEntity(
    sessionId = session.id,
    timeMs = timeMs,
    machine = machine,
    heartRateSource = if (session.record.source?.heartRateSource == null) UNKNOWN else heartRateSource.name,
    avgPowerW = avgPowerW,
    avgHeartRate = avgHeartRate,
    avgSpm = avgSpm,
    ftpW = ftpW,
    blockIndex = blockIndex,
)

/**
 * Measurements in time order. One with an unknown machine or heart rate source belongs to the series of the next one that does know it (else the one
 * before), so that the first sessions on this phone are not thrown away when the app starts recording the source.
 */
internal fun List<FitnessMeasurementEntity>.toMeasurements(): List<FitnessMeasurement> {
    val sorted = sortedBy { it.timeMs }
    fun known(index: Int, value: (FitnessMeasurementEntity) -> String, unknown: String): String? {
        val own = value(sorted[index])
        if (own != unknown) return own
        return sorted.drop(index + 1).map(value).firstOrNull { it != unknown }
            ?: sorted.take(index).map(value).lastOrNull { it != unknown }
    }
    return sorted.mapIndexed { i, e ->
        val source = known(i, { it.heartRateSource }, UNKNOWN)
        FitnessMeasurement(
            timeMs = e.timeMs,
            machine = known(i, { it.machine }, "") ?: "",
            heartRateSource = HeartRateSource.entries.firstOrNull { it.name == source } ?: HeartRateSource.STRAP,
            avgPowerW = e.avgPowerW,
            avgHeartRate = e.avgHeartRate,
            avgSpm = e.avgSpm,
            ftpW = e.ftpW,
            blockIndex = e.blockIndex,
        )
    }
}

internal fun TestAdviceEntity?.toState(): TestAdviceState =
    if (this == null) TestAdviceState() else TestAdviceState(comparisonSinceMs, quietUntilMs, testPlanned)

internal fun TestAdviceState.toEntity() = TestAdviceEntity(TestAdviceEntity.ID, comparisonSinceMs, quietUntilMs, testPlanned)

/** Why the latest training did not give a measurement, in the words the screen has. */
enum class NotCounted { NO_HEART_RATE, TOO_SHORT, WARMUP, AFTER_SPRINT, UNEVEN, TOO_EASY, TOO_HARD, HEART_RATE_LOW, HEART_RATE_HIGH, NO_WORK_BLOCK }

/** The most telling reason: that of the block that got furthest through the rules. Null when it did count, or for demos and tests. */
internal fun MeasurementResult.notCounted(): NotCounted? {
    if (measurement != null) return null
    when (workoutRejection) {
        WorkoutRejection.DEMO, WorkoutRejection.TEST_WORKOUT -> return null
        WorkoutRejection.NO_HEART_RATE_SOURCE -> return NotCounted.NO_HEART_RATE
        WorkoutRejection.NO_MAX_HEART_RATE, WorkoutRejection.NO_FTP -> return NotCounted.NO_WORK_BLOCK
        null -> Unit
    }
    val furthest = blocks.mapNotNull { it.rejection }.filter { it != BlockRejection.NOT_A_WORK_BLOCK }.maxByOrNull { it.ordinal }
    return when (furthest) {
        null, BlockRejection.NOT_A_WORK_BLOCK -> NotCounted.NO_WORK_BLOCK
        BlockRejection.TOO_SHORT -> NotCounted.TOO_SHORT
        BlockRejection.NOT_ENOUGH_WARMUP -> NotCounted.WARMUP
        BlockRejection.HARD_EFFORT_BEFORE -> NotCounted.AFTER_SPRINT
        BlockRejection.HEART_RATE_GAPS -> NotCounted.NO_HEART_RATE
        BlockRejection.PAUSED, BlockRejection.POWER_GAPS, BlockRejection.UNEVEN_POWER -> NotCounted.UNEVEN
        BlockRejection.POWER_TOO_LOW -> NotCounted.TOO_EASY
        BlockRejection.POWER_TOO_HIGH -> NotCounted.TOO_HARD
        BlockRejection.HEART_RATE_TOO_LOW -> NotCounted.HEART_RATE_LOW
        BlockRejection.HEART_RATE_TOO_HIGH -> NotCounted.HEART_RATE_HIGH
    }
}
