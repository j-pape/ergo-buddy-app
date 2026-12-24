package nl.ergobuddy.storage.sync

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.PowerZones
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.profile.effectiveMaxHr
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord

/** The limits of the contract. */
private const val MAX_POINTS = 21_600
private const val MAX_BLOCKS = 500
private const val MAX_TEXT = 80
private const val MAX_VALUE = 65_534

/**
 * What is sent about a session. Without [heartRateConsent] no heart rate value goes along, neither as a number nor as the bounds in a heart rate
 * target text. The split is derived from the watts, as everywhere (decision G6).
 */
fun sessionUpload(record: SessionRecord, samples: List<SamplePoint>, heartRateConsent: Boolean): SessionUpload {
    fun hr(v: Int?) = v.takeIf { heartRateConsent }
    val points = samples.take(MAX_POINTS)
    fun column(f: (SamplePoint) -> Int?) = points.map { p -> f(p)?.coerceIn(0, MAX_VALUE) }
    return SessionUpload(
        workoutId = record.workoutId,
        workoutName = record.workoutName.take(MAX_TEXT).ifBlank { "Workout" },
        startedAtMs = record.startedAtMs,
        durationS = record.durationSec,
        distanceM = record.distanceM,
        avgPowerW = record.avgPowerW,
        avgSplitS = record.avgPowerW?.let { Pace.splitSec(it.toDouble()) },
        avgSpm = record.avgSpm,
        avgHeartRate = hr(record.avgHeartRate),
        timeInTargetPct = record.timeInTargetPct,
        ftpUsedW = record.ftpUsedW,
        ftpEstimated = record.ftpEstimated,
        ftpCandidateW = record.ftpCandidateW,
        completed = record.completed,
        machine = record.source?.machineKind,
        heartRateSource = record.source?.heartRateSource.takeIf { heartRateConsent },
        blocks = record.blocks.take(MAX_BLOCKS).map {
            BlockUpload(
                it.index, it.name.take(MAX_TEXT), it.kind.name,
                if (!heartRateConsent && it.targetText.endsWith("bpm")) "" else it.targetText.take(MAX_TEXT),
                it.durationSec, it.inTargetPct, it.avgPowerW, hr(it.avgHeartRate),
            )
        },
        series = if (points.isEmpty()) {
            null
        } else {
            SeriesUpload(points.map { it.tSec }, column { it.powerW }, column { it.spm }, if (heartRateConsent) column { it.heartRate } else null)
        },
    )
}

/** What the site shows under "FTP en zones", and nothing else. */
fun profileSnapshot(profile: UserProfile, heartRateConsent: Boolean, nowMs: Long): ProfileSnapshot {
    val year = civilDateOf(nowMs).year
    val ftp = profile.effectiveFtp()
    val maxHr = profile.effectiveMaxHr(year)
    return ProfileSnapshot(
        ftpW = ftp.value,
        ftpEstimated = ftp.estimated,
        ftpTestedAtMs = profile.ftpTestedAt,
        weightKg = roundHalfUpInt(profile.weightKg * 10) / 10.0,
        powerZoneLowerBoundsPct = profile.powerZoneBoundsPct ?: PowerZones.DEFAULT_PERCENTS,
        maxHeartRate = maxHr.value.takeIf { heartRateConsent },
        maxHeartRateEstimated = maxHr.estimated.takeIf { heartRateConsent },
        restingHeartRate = profile.restHr.takeIf { heartRateConsent },
        heartRateZoneLowerBounds = if (heartRateConsent) profile.heartRateZones(year).lowerBounds else null,
    )
}
