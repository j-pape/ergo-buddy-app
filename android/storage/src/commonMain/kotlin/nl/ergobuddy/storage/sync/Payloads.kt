package nl.ergobuddy.storage.sync

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceMachine
import nl.ergobuddy.core.slingshot.SlingshotGameJson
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
fun sessionUpload(record: SessionRecord, samples: List<SamplePoint>, heartRateConsent: Boolean, games: Map<String, Int> = emptyMap()): SessionUpload {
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
        game = gameUpload(record, games),
    )
}

/** The games this version sends a result of; every other game stays on the phone. */
val SENT_GAMES = listOf("race", "slingshot")

/**
 * The marker that says a session went out with its game ([type]): what the server announced for that game and the app that sent it (an update sends it again
 * once). Null when the server did not name the game. The marker of a race is the one of the first version that sent races, so that a phone that sent its
 * races then does not send them again for this change.
 */
fun gameMarker(games: Map<String, Int>, appVersion: String, type: String = "race"): String? =
    games[type]?.takeIf { it >= 1 && type in SENT_GAMES }?.let { "$type:$it@$appVersion" }

/** The game of a stored session as the type of [SENT_GAMES], or null for a session that is not one of them. */
fun sentGameType(record: SessionRecord): String? = record.game?.type?.takeIf { it in SENT_GAMES }

/**
 * The game of a session for the server, or null: when the server did not announce the game, for a race that was not rowed to the end (it has no time), for a
 * Slingshot that is not a whole game of the current rules, or for something this version cannot map. Only the result goes: not the names of others, the group
 * rows, the checkpoints or the curves.
 */
fun gameUpload(record: SessionRecord, games: Map<String, Int>): GameUpload? = when (record.game?.type) {
    "race" -> raceUpload(record, games)
    "slingshot" -> slingshotUpload(record, games)
    else -> null
}

private fun raceUpload(record: SessionRecord, games: Map<String, Int>): GameUpload? {
    if ((games["race"] ?: 0) < 1) return null
    val race = RaceGame.from(record.game) ?: return null
    val course = RaceCourse.byId(race.course) ?: return null
    val time = race.scoredMs?.takeIf { race.complete } ?: return null
    val legs = if (course.isBroken) {
        // the hard parts only; the easy part in between has no place on a scoreboard
        race.legMs.filterIndexed { i, _ -> course.legs.getOrNull(i)?.hard == true }.takeIf { it.size == 2 }
    } else null
    return GameUpload(
        type = "race", v = 1, course = course.id, timeMs = time, legs = legs, completed = true, gap = race.dataGap,
        // kept with the race when it was rowed; a race from before that has no name to tell a WaterRower by, so it is OTHER
        machine = race.machine ?: RaceMachine.OTHER,
    )
}

/** A whole game of Slingshot of the current rules (rules version 2, five rounds), not on the demo rower; the machine comes from how it was recorded. */
private fun slingshotUpload(record: SessionRecord, games: Map<String, Int>): GameUpload? {
    if ((games["slingshot"] ?: 0) < 1) return null
    val attempt = SlingshotGameJson.of(record) ?: return null
    if (!attempt.complete || attempt.demo) return null
    return GameUpload(
        type = "slingshot", v = SlingshotGameJson.VERSION, completed = true, machine = attempt.machine ?: RaceMachine.OTHER,
        rules = attempt.rules, interrupted = attempt.interrupted, total = attempt.total,
        rounds = attempt.rounds.map { RoundUpload(it.total, it.strokes, it.interrupted) },
    )
}

/** What the site shows under "FTP en zones", and nothing else. */
fun profileSnapshot(profile: UserProfile, heartRateConsent: Boolean, nowMs: Long, fields: Set<String> = emptySet()): ProfileSnapshot {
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
        // only while the server asks for it (who takes part in the scoreboard); otherwise the sex stays on the phone
        sex = if ("sex" in fields) (profile.sex?.name ?: Sex.ONBEKEND.name) else null,
    )
}
