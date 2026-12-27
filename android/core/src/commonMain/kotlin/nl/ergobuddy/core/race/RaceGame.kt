package nl.ergobuddy.core.race

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import nl.ergobuddy.core.session.GameRecord

/** Who or what a solo race was against. */
data class RaceOpponent(
    /** [GHOST] = the own best time, [TARGET] = a target time, [NONE]. */
    val kind: String,
    /** The time of the ghost or the target in ms. */
    val timeMs: Long? = null,
) {
    companion object {
        const val GHOST = "ghost"
        const val TARGET = "target"
        const val NONE = "none"
    }
}

/** One row of the result of a group race, as this phone saw it at the end. */
data class RaceGroupRow(val name: String, val place: Int, val finished: Boolean, val scoredMs: Long?, val hardMetres: Double?)

data class RaceGroupResult(val place: Int, val starters: Int, val rows: List<RaceGroupRow>)

/**
 * What is stored with a race session (`game` of the session, type `race`, version 1). Everything the race needs is in here, so the session itself is
 * an ordinary one: no compliance, no target. [complete] = the course was rowed to the end; [dataGap] = the link was silent for 5 s or more.
 * Neither a stopped race nor one with a gap is ever a record, see [RaceRecords].
 */
data class RaceGame(
    val course: String,
    val complete: Boolean,
    val dataGap: Boolean,
    /** The whole time in ms, easy legs included; null unless complete. */
    val finishMs: Long?,
    /** The time that counts, in ms; null unless complete. */
    val scoredMs: Long?,
    val legMs: List<Long>,
    /** The times at every 100 m along the course (a ghost for next time); empty unless complete. */
    val checkpointsMs: List<Long>,
    /** Where a stopped race stopped, in course decimetres (as in a group message); null when complete. */
    val stoppedDm: Int? = null,
    /** What the machine counted, never used, only kept to compare with our metres. */
    val machineMetres: Double? = null,
    /** The kind of machine, [RaceMachine]: PM5, WATERROWER or OTHER; null for a race stored before it was kept. */
    val machine: String? = null,
    val opponent: RaceOpponent? = null,
    val group: RaceGroupResult? = null,
) {
    fun toRecord(): GameRecord {
        val text = buildJsonObject {
            put("type", TYPE)
            put("v", VERSION)
            put("course", course)
            put("complete", complete)
            put("dataGap", dataGap)
            finishMs?.let { put("finishMs", it) }
            scoredMs?.let { put("scoredMs", it) }
            putJsonArray("legMs") { legMs.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("checkpointsMs") { checkpointsMs.forEach { add(JsonPrimitive(it)) } }
            stoppedDm?.let { put("stoppedDm", it) }
            machineMetres?.let { put("machineM", it) }
            machine?.let { put("machine", it) }
            opponent?.let { o ->
                putJsonObject("opponent") {
                    put("kind", o.kind)
                    o.timeMs?.let { put("timeMs", it) }
                }
            }
            group?.let { g ->
                putJsonObject("group") {
                    put("place", g.place)
                    put("starters", g.starters)
                    put(
                        "rows",
                        buildJsonArray {
                            g.rows.forEach { r ->
                                add(
                                    buildJsonObject {
                                        put("name", r.name)
                                        put("place", r.place)
                                        put("finished", r.finished)
                                        r.scoredMs?.let { put("scoredMs", it) }
                                        r.hardMetres?.let { put("hardM", it) }
                                    },
                                )
                            }
                        },
                    )
                }
            }
        }.toString()
        return GameRecord(TYPE, VERSION, text)
    }

    companion object {
        const val TYPE = "race"
        const val VERSION = 1

        /** The race in [record]; null when it is another type, a newer version or damaged (the session is then shown as a plain one). */
        fun from(record: GameRecord?): RaceGame? {
            if (record == null || record.type != TYPE || record.version != VERSION) return null
            return try {
                read(Json.parseToJsonElement(record.json) as JsonObject)
            } catch (e: Exception) {
                null
            }
        }

        private fun JsonObject.long(name: String): Long? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        private fun JsonObject.bool(name: String): Boolean? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.longs(name: String): List<Long>? = (this[name] as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.longOrNull ?: return null }

        private fun read(o: JsonObject): RaceGame? {
            val course = o.text("course")?.takeIf { RaceCourse.byId(it) != null } ?: return null
            val complete = o.bool("complete") ?: return null
            val opponent = (o["opponent"] as? JsonObject)?.let { RaceOpponent(it.text("kind") ?: return null, it.long("timeMs")) }
            val group = (o["group"] as? JsonObject)?.let { g ->
                val rows = (g["rows"] as? JsonArray)?.map { e ->
                    val r = e as? JsonObject ?: return null
                    RaceGroupRow(
                        r.text("name") ?: return null, r.int("place") ?: return null, r.bool("finished") ?: return null, r.long("scoredMs"),
                        (r["hardM"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull,
                    )
                } ?: return null
                RaceGroupResult(g.int("place") ?: return null, g.int("starters") ?: return null, rows)
            }
            return RaceGame(
                course = course, complete = complete, dataGap = o.bool("dataGap") ?: return null, finishMs = o.long("finishMs"), scoredMs = o.long("scoredMs"),
                legMs = o.longs("legMs") ?: return null, checkpointsMs = o.longs("checkpointsMs") ?: return null, stoppedDm = o.int("stoppedDm"),
                machineMetres = (o["machineM"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull,
                machine = o.text("machine")?.takeIf { it in RaceMachine.ALL }, opponent = opponent, group = group,
            )
        }
    }
}

/** A race session as the record rules need it. */
data class RaceRecordItem(val key: String, val startedAtMs: Long, val game: RaceGame, val demo: Boolean)

data class RaceBest(val course: String, val scoredMs: Long, val startedAtMs: Long, val key: String)

/**
 * The best time per course. A race can be a record when it was rowed to the end, without a gap of 5 s or more and not on the demo rower, whatever the
 * opponent was (a ghost, a target time or nobody). A stopped race is never one. Equal to the best is not better: the earlier one keeps it.
 */
object RaceRecords {
    fun counts(game: RaceGame, demo: Boolean): Boolean = !demo && game.complete && !game.dataGap && game.scoredMs != null

    fun bests(items: List<RaceRecordItem>): Map<String, RaceBest> {
        val out = HashMap<String, RaceBest>()
        for (i in items.sortedWith(compareBy({ it.startedAtMs }, { it.key }))) {
            if (!counts(i.game, i.demo)) continue
            val scored = i.game.scoredMs ?: continue
            val best = out[i.game.course]
            if (best == null || scored < best.scoredMs) out[i.game.course] = RaceBest(i.game.course, scored, i.startedAtMs, i.key)
        }
        return out
    }

    /** Whether a race that has just been rowed is a new best time (the first complete one on a course is). */
    fun isNewBest(bests: Map<String, RaceBest>, game: RaceGame, demo: Boolean): Boolean {
        if (!counts(game, demo)) return false
        val best = bests[game.course] ?: return true
        return game.scoredMs!! < best.scoredMs
    }
}
