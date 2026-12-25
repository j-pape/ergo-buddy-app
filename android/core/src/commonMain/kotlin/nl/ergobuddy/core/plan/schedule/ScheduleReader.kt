package nl.ergobuddy.core.plan.schedule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.plan.Importance
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult

/** The highest `schemaVersion` of a schedule this app reads. */
const val SCHEDULE_SCHEMA_VERSION = 1

sealed interface ScheduleResult {
    data class Readable(val document: ScheduleDocument) : ScheduleResult

    /** Made for a newer app (a higher version, or a value this app does not know): kept, not usable. */
    data object NeedsUpdate : ScheduleResult

    /** Not a schedule the contract allows: kept, not usable. */
    data class Unreadable(val reason: String) : ScheduleResult
}

/**
 * Reads a schedule document. The server has judged it already, so this reader is forgiving where the contract is (unknown fields are ignored, as a later
 * version of the contract may add optional ones) and strict where the app could go wrong (types, ranges, references). Counting and judging against
 * the limits is [ScheduleJudge]. The reader never throws.
 */
object ScheduleReader {
    private class Newer : Exception()

    fun read(document: String): ScheduleResult = try {
        val root = Json.parseToJsonElement(document) as? JsonObject ?: throw IllegalArgumentException("not an object")
        val version = root.int("schemaVersion", 1..Int.MAX_VALUE)
        if (version > SCHEDULE_SCHEMA_VERSION) throw Newer()
        val source = when (root.textOrNull("source") ?: "uploaded") {
            "uploaded" -> ScheduleSource.UPLOADED
            "generated" -> ScheduleSource.GENERATED
            else -> throw Newer()
        }
        val texts = ArrayList<Pair<String, String>>()
        val name = root.text("name").also { texts += "name" to it }
        val description = root.textOrNull("description").orEmpty().also { texts += "description" to it }
        val goal = root.textOrNull("goal")?.let { g ->
            when (g) {
                "faster2k" -> ScheduleGoal.FASTER_2K
                "fitter" -> ScheduleGoal.FITTER
                "raiseFtp" -> ScheduleGoal.RAISE_FTP
                "health" -> ScheduleGoal.HEALTH
                "race" -> ScheduleGoal.RACE
                "other" -> ScheduleGoal.OTHER
                else -> throw Newer()
            }
        }
        val race = (root["race"] as? JsonObject)?.let { ScheduleRace(
                date(it.text("date")), it.int("distanceM", 100..1_000_000),
                (it["turns"] as? JsonObject)?.int("onMinutes", 1..1440), (it["turns"] as? JsonObject)?.int("offMinutes", 1..1440),
            ) }
        val ownJson = root.arrayOrNull("workouts").orEmpty()
        val broken = ArrayList<Int>()
        val own = ArrayList<ScheduleOwnWorkout>()
        ownJson.forEachIndexed { i, element ->
            val o = element as? JsonObject ?: throw IllegalArgumentException("workouts.$i is not an object")
            val id = o.text("id")
            val text = o.toString()
            when (val parsed = ExchangeParser.parse(text)) {
                is ExchangeResult.Readable -> own += ScheduleOwnWorkout(id, text, parsed.workout)
                ExchangeResult.NeedsUpdate -> throw Newer()
                is ExchangeResult.Unreadable -> broken += i
            }
        }
        val weeks = root.array("weeks").mapIndexed { wi, element ->
            val w = element as? JsonObject ?: throw IllegalArgumentException("weeks.$wi is not an object")
            val kind = when (w.text("kind")) {
                "build" -> ScheduleWeekKind.BUILD
                "light" -> ScheduleWeekKind.LIGHT
                "taper" -> ScheduleWeekKind.TAPER
                "race" -> ScheduleWeekKind.RACE
                "rest" -> ScheduleWeekKind.REST
                else -> throw Newer()
            }
            val note = w.textOrNull("note")?.also { texts += "weeks.$wi.note" to it }
            val trainings = w.arrayOrNull("days").orEmpty().mapIndexed { ti, t ->
                val o = t as? JsonObject ?: throw IllegalArgumentException("weeks.$wi.days.$ti is not an object")
                val library = o.textOrNull("library")
                val ownId = o.textOrNull("own")
                require((library != null) != (ownId != null)) { "weeks.$wi.days.$ti needs exactly one of library and own" }
                ScheduleTraining(
                    ref = if (library != null) TrainingRef.Library(library) else TrainingRef.Own(ownId!!),
                    day = o.intOrNull("day", 1..7),
                    importance = o.textOrNull("importance")?.let { i ->
                        when (i) {
                            "key" -> Importance.KEY
                            "normal" -> Importance.NORMAL
                            "easy" -> Importance.EASY
                            else -> throw Newer()
                        }
                    },
                    note = o.textOrNull("note")?.also { texts += "weeks.$wi.days.$ti.note" to it },
                    key = o.textOrNull("id"),
                )
            }
            val mondays = w.arrayOrNull("mondays").orEmpty().map { date((it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw IllegalArgumentException("mondays")) }
            ScheduleWeek(kind, note, trainings, mondays, (w["skipped"] as? JsonPrimitive)?.content == "true")
        }
        require(weeks.isNotEmpty() && weeks.size <= ScheduleLimits.MAX_WEEKS_WITH_RACE) { "weeks" }
        ScheduleResult.Readable(
            ScheduleDocument(
                source, name, description, goal, race, weeks, own, (root["request"] as? JsonObject)?.toString(), broken, texts,
            ),
        )
    } catch (_: Newer) {
        ScheduleResult.NeedsUpdate
    } catch (e: Exception) {
        ScheduleResult.Unreadable(e.message.orEmpty())
    }

    private fun date(text: String): Long {
        val m = Regex("^([0-9]{4})-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])$").find(text) ?: throw IllegalArgumentException("not a date: $text")
        val epochDay = daysFromCivil(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        // 31 February is a date in the pattern but not on the calendar
        require(civilDateOf(epochDay * 86_400_000L).day == m.groupValues[3].toInt()) { "not a date: $text" }
        return epochDay
    }

    private fun JsonObject.text(key: String): String =
        ((this[key] as? JsonPrimitive)?.takeIf { it.isString })?.content ?: throw IllegalArgumentException("$key is not text")

    private fun JsonObject.textOrNull(key: String): String? =
        this[key]?.takeIf { it !== JsonNull }?.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw IllegalArgumentException("$key is not text") }

    private fun JsonObject.int(key: String, allowed: IntRange): Int =
        ((this[key] as? JsonPrimitive)?.takeIf { !it.isString })?.content?.toIntOrNull()?.takeIf { it in allowed } ?: throw IllegalArgumentException("$key is not a number in $allowed")

    private fun JsonObject.intOrNull(key: String, allowed: IntRange): Int? = if (this[key] == null || this[key] === JsonNull) null else int(key, allowed)

    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: throw IllegalArgumentException("$key is not a list")

    private fun JsonObject.arrayOrNull(key: String): JsonArray? = this[key]?.takeIf { it !== JsonNull }?.let { it as? JsonArray ?: throw IllegalArgumentException("$key is not a list") }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
