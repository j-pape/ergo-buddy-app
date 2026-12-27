package nl.ergobuddy.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * What a session carries when it was a game: the [type] ("race"), the [version] of that type's own fields, and [json], the whole JSON object as it is
 * stored and exported. Only the type's own code reads the fields. A type this version of the app does not know is kept exactly as it is (it may be
 * from a newer version, or from another phone) and the session is shown as any other session.
 */
data class GameRecord(val type: String, val version: Int, val json: String) {
    companion object {
        /** A stored game is small: a few hundred numbers. */
        const val MAX_CHARS = 16_000
        private val TYPE = Regex("[a-z][a-z0-9-]{0,23}")

        /** The record in [text], or null when it is not a JSON object with a `type` and a `v` (version, 1 or more) or is too big. */
        fun parse(text: String): GameRecord? {
            if (text.length > MAX_CHARS) return null
            val obj = try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (e: Exception) {
                null
            } ?: return null
            val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { TYPE.matches(it) } ?: return null
            val version = (obj["v"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it >= 1 } ?: return null
            return GameRecord(type, version, text)
        }
    }
}
