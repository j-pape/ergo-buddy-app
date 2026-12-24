package nl.ergobuddy.ui

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind

internal const val DAY_MS = 24L * 60 * 60 * 1000

internal val fitnessProfile = UserProfile(
    name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true,
)

private val strap = RecordingSource(demo = false, machineKind = "FTMS_ROWER", heartRateSource = RecordingSource.STRAP)

/** A warm-up of 5 minutes, one work block and a cool-down of 5 minutes, sampled once a second. */
internal fun TestHost.row(
    daysAgo: Double,
    power: Int = 150,
    heart: Int = 140,
    workMin: Int = 20,
    name: String = "Tempotraining 4×6",
    source: RecordingSource? = strap,
    workoutId: String = "tempotraining-4x6",
    ftpCandidate: Int? = null,
): Long = runBlocking {
    val parts = listOf(
        Triple(BlockKind.WARMUP, 300, 110 to 115),
        Triple(BlockKind.INTERVAL, workMin * 60, power to heart),
        Triple(BlockKind.COOLDOWN, 300, 100 to 120),
    )
    var t = 0
    val samples = ArrayList<SamplePoint>()
    val blocks = parts.mapIndexed { i, (kind, seconds, values) ->
        repeat(seconds) { samples += SamplePoint(t++, values.first + (it % 3 - 1) * 2, values.second, 22, null) }
        BlockRecord(i, kind.name, kind, "", seconds, null, values.first, values.second)
    }
    data.sessions.save(
        SessionRecord(
            workoutId = workoutId, workoutName = name, startedAtMs = now - (daysAgo * DAY_MS).toLong(), durationSec = t, distanceM = 8_000,
            avgPowerW = power, avgHeartRate = heart, avgSplitSec = 130, avgSpm = 22, timeInTargetPct = 80, ftpUsedW = 200, ftpEstimated = false,
            completed = true, ftpCandidateW = ftpCandidate, blocks = blocks, samples = samples, source = source,
        ),
    )
}

/** Six training days long ago and eight recent ones, with [laterHeart] at the same power: lower = fitter. */
internal fun TestHost.history(laterHeart: Int) {
    listOf(75, 72, 69, 66, 63, 60).forEachIndexed { i, day -> row(day.toDouble(), power = 148 + i % 3 * 2) }
    listOf(30, 26, 22, 18, 14, 10, 6).forEachIndexed { i, day -> row(day.toDouble(), power = 148 + i % 3 * 2, heart = laterHeart + i % 2) }
    row(0.03, heart = laterHeart, name = "Tempotraining 4×6")
}
