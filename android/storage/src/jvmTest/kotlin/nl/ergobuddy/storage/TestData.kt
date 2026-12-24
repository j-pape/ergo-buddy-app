package nl.ergobuddy.storage

import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind

internal val testProfile = UserProfile(
    name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.5, heightCm = 172, maxHr = 185, restHr = 55, ftpW = 200,
    ftpTestedAt = 1_700_000_000_000, hrZoneMethod = HrZoneMethod.KARVONEN, createdAt = 42, onboardingDone = true,
)

internal val realRower = RecordingSource(demo = false, machineKind = "FTMS_ROWER", heartRateSource = RecordingSource.STRAP)

internal fun testRecord(name: String = "Drempel 3×8", startedAt: Long = 1_798_000_000_000, source: RecordingSource? = realRower, seconds: Int = 20) =
    SessionRecord(
        workoutId = "drempel-3x8", workoutName = name, startedAtMs = startedAt, durationSec = 2700, distanceM = 9000, avgPowerW = 180,
        avgHeartRate = 150, avgSplitSec = 125, avgSpm = 24, timeInTargetPct = 82, ftpUsedW = 200, ftpEstimated = false, completed = true,
        ftpCandidateW = null,
        blocks = listOf(
            BlockRecord(0, "Warming-up", BlockKind.WARMUP, "110-130 bpm", 600, 70, 115, 121),
            BlockRecord(1, "Drempel 1", BlockKind.INTERVAL, "190-205 W", 480, 90, 198, 160),
        ),
        samples = List(seconds) { SamplePoint(it + 1, 100 + it, if (it == 3) null else 120, 24, 125) },
        source = source,
    )
