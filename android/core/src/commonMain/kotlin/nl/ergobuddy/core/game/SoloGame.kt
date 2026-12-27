package nl.ergobuddy.core.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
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
 * What a game of the shared frame is called and stored as. [id] is the workout id of its sessions and the `type` of its `game` field; [rules] goes up when the
 * rules change so that older games are shown but never count as previous or best.
 */
class GameSpec(val id: String, val sessionName: String, val durationSec: Int, val version: Int = 1, val rules: Int = 1)

/**
 * How a game of the frame ended: [score] is the one number to beat (higher is better), [detail] is what the game itself wants to keep (heights, depths, rounds):
 * it is stored next to the fixed fields, so its names must not be one of [GameJson.RESERVED].
 */
data class GameOutcome(val score: Int, val complete: Boolean, val rules: Int, val detail: JsonObject = JsonObject(emptyMap()), val demo: Boolean = false)

/** The choice of the start page the game was played with (stored by the game as `option` in its detail); null for a game without choices. */
val GameOutcome.option: String? get() = (detail["option"] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The `game` field of the session of a game of the frame: `{"type", "v", "rules", "complete", "score", ...detail}`. */
object GameJson {
    val RESERVED = setOf("type", "v", "rules", "complete", "score")

    fun toRecord(spec: GameSpec, o: GameOutcome): GameRecord {
        require(o.detail.keys.none { it in RESERVED }) { "detail uses a reserved name" }
        val text = buildJsonObject {
            put("type", spec.id)
            put("v", spec.version)
            put("rules", o.rules)
            put("complete", o.complete)
            put("score", o.score)
            o.detail.forEach { (k, v) -> put(k, v) }
        }.toString()
        return GameRecord(spec.id, spec.version, text)
    }

    /** The outcome in [record]; null for another type or version, or when it is damaged. A game without `rules` is rules 1. */
    fun from(record: GameRecord?, spec: GameSpec, demo: Boolean = false): GameOutcome? {
        if (record == null || record.type != spec.id || record.version != spec.version) return null
        return try {
            val o = Json.parseToJsonElement(record.json) as JsonObject
            val score = o.int("score") ?: return null
            val complete = (o["complete"] as? JsonPrimitive)?.booleanOrNull ?: return null
            GameOutcome(score, complete, o.int("rules") ?: 1, JsonObject(o.filterKeys { it !in RESERVED }), demo)
        } catch (e: Exception) {
            null
        }
    }

    fun of(session: SessionRecord, spec: GameSpec): GameOutcome? = if (session.workoutId == spec.id) from(session.game, spec, session.isDemo) else null

    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
}

/** The previous game and the best one of a rower in a game of the frame. */
data class GameHistory(val previous: GameOutcome?, val best: GameOutcome?) {
    companion object {
        /** Previous: the newest complete game of the current rules, not on the demo rower. Best: the highest score of a complete game of the current rules, not on the demo rower. */
        fun of(sessions: List<SessionRecord>, spec: GameSpec, option: String? = null): GameHistory {
            val games = sessions.filter { it.workoutId == spec.id }.sortedByDescending { it.startedAtMs }.mapNotNull { GameJson.of(it, spec) }
                .filter { it.complete && !it.demo && it.rules == spec.rules && (option == null || it.option == option) }
            return GameHistory(games.firstOrNull(), games.maxByOrNull { it.score })
        }

        /** True when [o] counts as a record against [best]. */
        fun isNewBest(o: GameOutcome, best: GameOutcome?, spec: GameSpec) = o.complete && !o.demo && o.rules == spec.rules && (best == null || o.score > best.score)
    }
}

/** Makes the stored session of a game of the frame: one block for the whole game, a 1 Hz series of the live values, the averages while it ran. */
class GameRecorder {
    private val points = ArrayList<SamplePoint>()
    private var powerSum = 0.0; private var powerN = 0
    private var hrSum = 0.0; private var hrN = 0
    private var spmSum = 0.0; private var spmN = 0
    private var lastSecond = -1

    /** [elapsedMs] since the start of the game; samples before it are ignored. */
    fun onSample(sample: WorkoutSample, elapsedMs: Long) {
        if (elapsedMs < 0) return
        val second = (elapsedMs / 1000).toInt()
        sample.powerW?.let { powerSum += it; powerN++ }
        sample.heartRate?.let { hrSum += it; hrN++ }
        sample.spm?.let { spmSum += it; spmN++ }
        if (second > lastSecond) {
            lastSecond = second
            points += SamplePoint(second, sample.powerW?.let(::whole), sample.heartRate?.let(::whole), sample.spm?.let(::whole), sample.powerW?.let { Pace.splitSec(it) })
        }
    }

    private fun whole(v: Double) = floor(v + 0.5).toInt()

    /** The record; null when nothing was rowed. */
    fun build(spec: GameSpec, outcome: GameOutcome, startedAtMs: Long, durationSec: Int, source: RecordingSource?): SessionRecord? {
        if (durationSec <= 0 || points.isEmpty()) return null
        return SessionRecord(
            workoutId = spec.id, workoutName = spec.sessionName, startedAtMs = startedAtMs, durationSec = durationSec, distanceM = null,
            avgPowerW = if (powerN > 0) whole(powerSum / powerN) else null, avgHeartRate = if (hrN > 0) whole(hrSum / hrN) else null, avgSplitSec = null,
            avgSpm = if (spmN > 0) whole(spmSum / spmN) else null, timeInTargetPct = null, ftpUsedW = null, ftpEstimated = false, completed = outcome.complete,
            ftpCandidateW = null, blocks = listOf(BlockRecord(0, spec.sessionName, BlockKind.INTERVAL, "", spec.durationSec, null, null, null)), samples = points.toList(),
            source = source, game = GameJson.toRecord(spec, outcome),
        )
    }
}
