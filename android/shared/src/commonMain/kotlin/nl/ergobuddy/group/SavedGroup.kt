package nl.ergobuddy.group

import nl.ergobuddy.core.group.Game
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import nl.ergobuddy.core.group.GroupCodec
import nl.ergobuddy.core.group.GroupMessage
import nl.ergobuddy.core.group.GroupProgress

/** One small text, private to the app and not in a backup: the own place in a group (it holds the ticket) or the workouts of group trainings. */
interface TextStore {
    suspend fun load(): String?

    /** Null removes it. */
    suspend fun save(text: String?)
}

/** Keeps nothing. */
object NoTextStore : TextStore {
    override suspend fun load(): String? = null
    override suspend fun save(text: String?) = Unit
}

/**
 * @property endsAtMs wall clock end of a started workout; null while it has not started
 * @property left the user left: nothing is offered, but with the same code they get the same place again instead of a second one
 */
internal data class SavedGroup(
    val code: String,
    val name: String,
    val memberId: String,
    val starter: Boolean,
    val ticket: String,
    val workoutName: String,
    val plannedAtMs: Long?,
    val savedAtMs: Long,
    val endsAtMs: Long?,
    val progress: GroupProgress,
    val left: Boolean = false,
    /** What the group does, to name it in the language of the app; null in a file of an earlier version, and for a workout that is no library one. */
    val libraryId: String? = null,
    val game: Game? = null,
) {
    fun encode(): String = buildJsonObject {
        put("version", VERSION)
        put("code", code)
        put("name", name)
        put("member", memberId)
        put("starter", starter)
        put("ticket", ticket)
        if (left) put("left", true)
        put("workout", workoutName)
        libraryId?.let { put("library", it) }
        game?.let { g ->
            put("game", buildJsonObject {
                put("type", g.type)
                when (g) {
                    is Game.Race -> put("course", g.course.id)
                    is Game.Bingo -> put("level", g.level.id)
                    is Game.Dive -> put("route", g.route.id)
                    is Game.Knockout -> put("measure", g.measure.id)
                    else -> Unit
                }
            })
        }
        plannedAtMs?.let { put("plannedAt", it) }
        put("savedAt", savedAtMs)
        endsAtMs?.let { put("endsAt", it) }
        progress.joinedAtMs?.let { put("joinedAt", it) }
        // the group's own messages, in the form they travel in
        val messages: List<GroupMessage> = progress.letters + progress.scores + listOfNotNull(progress.start, progress.end)
        put("messages", buildJsonArray { messages.forEach { add(JsonPrimitive(Base64.encode(GroupCodec.encode(it)))) } })
    }.toString()

    companion object {
        private const val VERSION = 1L

        /** Null for anything this version did not write. */
        fun decode(text: String): SavedGroup? = try {
            val o = Json.parseToJsonElement(text) as JsonObject
            fun text(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            fun number(key: String) = (o[key] as? JsonPrimitive)?.longOrNull
            val messages = (o.getValue("messages") as JsonArray).mapNotNull { GroupCodec.decode(Base64.decode((it as JsonPrimitive).content)) }
            require(number("version") == VERSION)
            SavedGroup(
                text("code")!!, text("name")!!, text("member")!!, (o["starter"] as JsonPrimitive).booleanOrNull!!, text("ticket")!!,
                text("workout")!!, number("plannedAt"), number("savedAt")!!, number("endsAt"),
                GroupProgress(
                    number("joinedAt"), messages.filterIsInstance<GroupMessage.Letters>(), messages.filterIsInstance<GroupMessage.Score>(),
                    messages.filterIsInstance<GroupMessage.Start>().firstOrNull(), messages.filterIsInstance<GroupMessage.End>().firstOrNull(),
                ),
                left = (o["left"] as? JsonPrimitive)?.booleanOrNull == true,
                libraryId = text("library"),
                game = (o["game"] as? JsonObject)?.let { g ->
                    fun part(key: String) = (g[key] as? JsonPrimitive)?.contentOrNull
                    part("type")?.let { Game.of(it, part("course"), part("level"), part("route"), part("measure")) }
                },
            )
        } catch (_: RuntimeException) {
            null
        }
    }
}
