package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.language.CanonicalNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.floor

/** What a Slingshot game stores in the `game` field of its session: the round scores and, per round, the running total per second (the ghost). */
object SlingshotGameJson {
    const val TYPE = "slingshot"
    const val VERSION = 1

    fun toRecord(a: SlingshotAttempt): GameRecord {
        val text = buildJsonObject {
            put("type", TYPE)
            put("v", VERSION)
            put("rules", a.rules)
            put("complete", a.complete)
            put("interrupted", a.interrupted)
            put("total", a.total)
            a.machine?.let { put("machine", it) }
            put(
                "rounds",
                buildJsonArray {
                    a.rounds.forEach { r ->
                        add(buildJsonObject { put("points", r.total); put("strokes", r.strokes); put("interrupted", r.interrupted) })
                    }
                },
            )
            put("curves", buildJsonArray { a.curves.forEach { c -> add(buildJsonArray { c.forEach { add(JsonPrimitive(it)) } }) } })
        }.toString()
        return GameRecord(TYPE, VERSION, text)
    }

    /** The attempt in [record]; null when it is another type, a newer version or damaged. [demo] comes from how the session was recorded. */
    fun from(record: GameRecord?, demo: Boolean = false): SlingshotAttempt? {
        if (record == null || record.type != TYPE || record.version != VERSION) return null
        return try {
            val o = Json.parseToJsonElement(record.json) as JsonObject
            val rounds = (o["rounds"] as JsonArray).mapIndexed { i, e ->
                val r = e as JsonObject
                RoundScore(i + 1, r.int("points") ?: return null, r.int("strokes") ?: return null, (r["interrupted"] as? JsonPrimitive)?.booleanOrNull ?: return null)
            }
            val curves = (o["curves"] as JsonArray).map { c -> (c as JsonArray).map { (it as JsonPrimitive).intOrNull ?: return null } }
            // a game without a rules field is one of the first test builds (10 rounds): it can be shown, it never counts
            SlingshotAttempt(rounds, curves, demo, o.int("rules") ?: 1, (o["machine"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
        } catch (e: Exception) {
            null
        }
    }

    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    /** The attempt of a stored session; null for any other session. */
    fun of(session: SessionRecord): SlingshotAttempt? = from(session.game, session.isDemo)
}

/** The names of a game of Slingshot in what is stored and sent to the website. */
object SlingshotNames {
    const val WORKOUT_ID = "slingshot"
    const val SESSION_NAME = "Slingshot"
    fun isSlingshot(workoutId: String?) = workoutId == WORKOUT_ID
}

/**
 * Makes the stored session of a game: the rounds as blocks (INTERVAL for the 30 s, REST for the 20 s, no target), a 1 Hz series of the live values, the
 * averages over the rounds. No target, so no in-target percentage and no FTP candidate. The game itself goes into `game`.
 */
class SlingshotRecorder {
    private val points = ArrayList<SamplePoint>()
    private var powerSum = 0.0; private var powerN = 0
    private var hrSum = 0.0; private var hrN = 0
    private var spmSum = 0.0; private var spmN = 0
    private var lastSecond = -1

    /** [elapsedMs] since the start of the first round; [pulling] = a round is running. */
    fun onSample(sample: WorkoutSample, elapsedMs: Long, pulling: Boolean) {
        if (elapsedMs < 0) return
        val second = (elapsedMs / 1000).toInt()
        if (pulling) {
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

    /** The record; null when nothing was rowed. */
    fun build(attempt: SlingshotAttempt, startedAtMs: Long, durationSec: Int, source: RecordingSource?): SessionRecord? {
        if (attempt.rounds.isEmpty() || durationSec <= 0) return null
        val blocks = ArrayList<BlockRecord>()
        for (r in attempt.rounds) {
            blocks += BlockRecord(blocks.size, "${CanonicalNames.ROUND} ${r.round}", BlockKind.INTERVAL, "", (SlingshotConfig.ROUND_MS / 1000).toInt(), null, null, null)
            if (r.round < SlingshotConfig.ROUNDS) blocks += BlockRecord(blocks.size, CanonicalNames.REST, BlockKind.REST, "", (SlingshotConfig.REST_MS / 1000).toInt(), null, null, null)
        }
        return SessionRecord(
            workoutId = SlingshotNames.WORKOUT_ID, workoutName = SlingshotNames.SESSION_NAME, startedAtMs = startedAtMs, durationSec = durationSec, distanceM = null,
            avgPowerW = if (powerN > 0) whole(powerSum / powerN) else null, avgHeartRate = if (hrN > 0) whole(hrSum / hrN) else null, avgSplitSec = null,
            avgSpm = if (spmN > 0) whole(spmSum / spmN) else null, timeInTargetPct = null, ftpUsedW = null, ftpEstimated = false, completed = attempt.complete,
            ftpCandidateW = null, blocks = blocks, samples = points.toList(), source = source, game = SlingshotGameJson.toRecord(attempt),
        )
    }
}

/** The previous attempt and the best of a rower, from their stored sessions (newest first or not: the order does not matter, the start time does). */
data class SlingshotHistory(val previous: SlingshotAttempt?, val best: SlingshotAttempt?) {
    companion object {
        fun of(sessions: List<SessionRecord>): SlingshotHistory {
            val games = sessions.filter { SlingshotNames.isSlingshot(it.workoutId) }.sortedByDescending { it.startedAtMs }.mapNotNull { SlingshotGameJson.of(it) }
            val previous = games.firstOrNull(SlingshotRecords::isPreviousAttempt)
            val best = games.filter(SlingshotRecords::countsAsRecord).maxByOrNull { it.total }
            return SlingshotHistory(previous, best)
        }
    }
}
