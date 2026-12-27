package nl.ergobuddy.storage

import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import kotlin.uuid.Uuid

/** A JSON array of integers as text: `[55,75,90]`. */
internal fun encodeIntList(values: List<Int>?): String? = values?.joinToString(",", "[", "]")

internal fun decodeIntList(json: String?): List<Int>? {
    if (json == null) return null
    val body = json.trim().removePrefix("[").removeSuffix("]").trim()
    if (body.isEmpty()) return emptyList()
    return body.split(',').map { it.trim().toInt() }
}

internal fun UserProfile.toEntity() = ProfileEntity(
    name = name, birthYear = birthYear, sex = sex?.name, weightKg = weightKg, heightCm = heightCm,
    maxHr = maxHr, restHr = restHr, ftpW = ftpW, ftpTestedAt = ftpTestedAt, hrZoneMethod = hrZoneMethod.name,
    powerZoneBounds = encodeIntList(powerZoneBoundsPct), hrZoneBounds = encodeIntList(hrZoneBounds),
    createdAt = createdAt, onboardingDone = onboardingDone,
)

internal fun ProfileEntity.toDomain() = UserProfile(
    name = name, birthYear = birthYear, sex = sex?.let { s -> Sex.entries.firstOrNull { it.name == s } }, weightKg = weightKg, heightCm = heightCm,
    maxHr = maxHr, restHr = restHr, ftpW = ftpW, ftpTestedAt = ftpTestedAt,
    hrZoneMethod = HrZoneMethod.entries.firstOrNull { it.name == hrZoneMethod } ?: HrZoneMethod.PERCENT_MAX,
    powerZoneBoundsPct = decodeIntList(powerZoneBounds), hrZoneBounds = decodeIntList(hrZoneBounds),
    createdAt = createdAt, onboardingDone = onboardingDone,
)

internal fun SessionRecord.toEntity(samplesPath: String?, uuid: String = newSessionUuid()) = SessionEntity(
    workoutId = workoutId, workoutName = workoutName, startedAt = startedAtMs, durationS = durationSec, distanceM = distanceM,
    avgPowerW = avgPowerW, avgHr = avgHeartRate, avgSplitS = avgSplitSec, avgSpm = avgSpm, timeInTargetPct = timeInTargetPct,
    ftpUsedW = ftpUsedW, ftpEstimated = ftpEstimated, completed = completed, ftpCandidateW = ftpCandidateW, samplesPath = samplesPath,
    uuid = uuid, demo = source?.demo, machineKind = source?.machineKind, machineId = source?.machineId, heartRateSource = source?.heartRateSource,
    ftpTest = FtpTest.isTest(workoutId), game = game?.json,
)

/** A new session id: a UUIDv7, as the sync contract expects. */
internal fun newSessionUuid(): String = Uuid.generateV7().toString()

internal fun BlockRecord.toEntity(sessionId: Long) = SessionBlockEntity(
    sessionId = sessionId, index = index, name = name, kind = kind.name, targetText = targetText, durationS = durationSec,
    inTargetPct = inTargetPct, avgPowerW = avgPowerW, avgHr = avgHeartRate,
)

internal fun SessionBlockEntity.toDomain() = BlockRecord(
    index = index, name = name, kind = BlockKind.entries.firstOrNull { it.name == kind } ?: BlockKind.FREE, targetText = targetText,
    durationSec = durationS, inTargetPct = inTargetPct, avgPowerW = avgPowerW, avgHeartRate = avgHr,
)

internal fun SessionEntity.toDomain(blocks: List<SessionBlockEntity>, samples: List<SamplePoint> = emptyList()) = SessionRecord(
    workoutId = workoutId, workoutName = workoutName, startedAtMs = startedAt, durationSec = durationS, distanceM = distanceM,
    avgPowerW = avgPowerW, avgHeartRate = avgHr, avgSplitSec = avgSplitS, avgSpm = avgSpm, timeInTargetPct = timeInTargetPct,
    ftpUsedW = ftpUsedW, ftpEstimated = ftpEstimated, completed = completed, ftpCandidateW = ftpCandidateW,
    blocks = blocks.sortedBy { it.index }.map { it.toDomain() }, samples = samples, source = recordingSource(),
    game = game?.let(GameRecord::parse),
)

private fun SessionEntity.recordingSource(): RecordingSource? =
    if (demo == null && machineKind == null && machineId == null && heartRateSource == null) null
    else RecordingSource(demo, machineKind, machineId, heartRateSource)
