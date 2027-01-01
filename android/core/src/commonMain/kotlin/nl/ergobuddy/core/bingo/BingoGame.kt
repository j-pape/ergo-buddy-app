package nl.ergobuddy.core.bingo

import nl.ergobuddy.core.language.CanonicalNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.floor

/**
 * What a Bingo game stores in the `game` field of its session: the level, the five targets and the round scores.
 *
 * Version 2 is the draw with stroke rates from 20 to 30. A game of version 1 was another game (other targets, other rates): it is kept as a session and in
 * exports, but it is not read back here, so it counts neither as a best nor as the previous attempt to compare with.
 */
object BingoGameJson {
    const val TYPE = "bingo"
    const val VERSION = 2

    fun toRecord(a: BingoAttempt): GameRecord {
        val text = buildJsonObject {
            put("type", TYPE)
            put("v", VERSION)
            put("level", a.level.id)
            put("complete", a.complete)
            put("interrupted", a.interrupted)
            put("points", a.points)
            put("targets", buildJsonArray { a.targets.forEach { t -> add(buildJsonObject { put("split", t.splitSec); put("spm", t.spm) }) } })
            put(
                "rounds",
                buildJsonArray {
                    a.rounds.forEach { r ->
                        add(
                            buildJsonObject {
                                put("points", r.points); put("strokes", r.strokes); put("hits", r.hits); put("streak", r.streakBest); put("interrupted", r.interrupted)
                            },
                        )
                    }
                },
            )
        }.toString()
        return GameRecord(TYPE, VERSION, text)
    }

    fun from(record: GameRecord?, demo: Boolean = false): BingoAttempt? {
        if (record == null || record.type != TYPE || record.version != VERSION) return null
        return try {
            val o = Json.parseToJsonElement(record.json) as JsonObject
            val level = BingoLevel.of((o["level"] as JsonPrimitive).contentOrNull ?: return null) ?: return null
            val targets = (o["targets"] as JsonArray).map { e -> val t = e as JsonObject; BingoTarget(t.int("split") ?: return null, t.int("spm") ?: return null) }
            val rounds = (o["rounds"] as JsonArray).mapIndexed { i, e ->
                val r = e as JsonObject
                BingoRound(
                    i + 1, r.int("points") ?: return null, r.int("strokes") ?: return null, r.int("hits") ?: return null, r.int("streak") ?: return null,
                    (r["interrupted"] as? JsonPrimitive)?.booleanOrNull ?: return null,
                )
            }
            BingoAttempt(level, targets, rounds, demo)
        } catch (e: Exception) {
            null
        }
    }

    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    fun of(session: SessionRecord): BingoAttempt? = from(session.game, session.isDemo)
}

object BingoNames {
    const val WORKOUT_ID = "bingo"
    const val SESSION_NAME = "Bingo"
    fun isBingo(workoutId: String?) = workoutId == WORKOUT_ID
}

/** Makes the stored session of a game of Bingo, like [nl.ergobuddy.core.slingshot.SlingshotRecorder]: the rounds as blocks, no target, the game in `game`. */
class BingoRecorder {
    private val points = ArrayList<SamplePoint>()
    private var powerSum = 0.0; private var powerN = 0
    private var hrSum = 0.0; private var hrN = 0
    private var spmSum = 0.0; private var spmN = 0
    private var lastSecond = -1

    fun onSample(sample: WorkoutSample, elapsedMs: Long, rowing: Boolean) {
        if (elapsedMs < 0) return
        val second = (elapsedMs / 1000).toInt()
        if (rowing) {
            sample.powerW?.let { powerSum += it; powerN++ }
            sample.heartRate?.let { hrSum += it; hrN++ }
            sample.spm?.let { spmSum += it; spmN++ }
        }
        if (second > lastSecond) {
            lastSecond = second
            points += SamplePoint(second, sample.powerW?.let(::whole), sample.heartRate?.let(::whole), sample.spm?.let(::whole), sample.powerW?.let { Pace.splitSec(it) })
        }
    }

    private fun whole(v: Double) = floor(v + 0.5).toInt()

    fun build(attempt: BingoAttempt, startedAtMs: Long, durationSec: Int, source: RecordingSource?): SessionRecord? {
        if (attempt.rounds.isEmpty() || durationSec <= 0) return null
        val config = BingoConfig(attempt.level)
        val blocks = ArrayList<BlockRecord>()
        for (r in attempt.rounds) {
            blocks += BlockRecord(blocks.size, "${CanonicalNames.ROUND} ${r.round}", BlockKind.INTERVAL, "", (config.roundMs / 1000).toInt(), null, null, null)
            if (r.round < config.rounds) blocks += BlockRecord(blocks.size, CanonicalNames.REST, BlockKind.REST, "", (config.restMs / 1000).toInt(), null, null, null)
        }
        return SessionRecord(
            workoutId = BingoNames.WORKOUT_ID, workoutName = BingoNames.SESSION_NAME, startedAtMs = startedAtMs, durationSec = durationSec, distanceM = null,
            avgPowerW = if (powerN > 0) whole(powerSum / powerN) else null, avgHeartRate = if (hrN > 0) whole(hrSum / hrN) else null, avgSplitSec = null,
            avgSpm = if (spmN > 0) whole(spmSum / spmN) else null, timeInTargetPct = null, ftpUsedW = null, ftpEstimated = false, completed = attempt.complete,
            ftpCandidateW = null, blocks = blocks, samples = points.toList(), source = source, game = BingoGameJson.toRecord(attempt),
        )
    }
}

/** The previous attempt and the best of a rower on one level (points of another level cannot be compared). */
data class BingoHistory(val previous: BingoAttempt?, val best: BingoAttempt?) {
    companion object {
        fun of(sessions: List<SessionRecord>, level: BingoLevel): BingoHistory {
            val games = sessions.filter { BingoNames.isBingo(it.workoutId) }.sortedByDescending { it.startedAtMs }.mapNotNull { BingoGameJson.of(it) }.filter { it.level == level }
            return BingoHistory(games.firstOrNull(BingoRecords::isPreviousAttempt), games.filter(BingoRecords::countsAsRecord).maxByOrNull { it.points })
        }
    }
}
