package nl.ergobuddy.storage.importing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The file is not a valid export; [message] names the place. */
internal class InvalidExport(message: String) : Exception(message)

/** Reads a JSON object strictly: every member has to be asked for with its type, and [done] refuses members nobody asked for. */
internal class Obj(element: JsonElement, val path: String) {
    private val members: JsonObject = element as? JsonObject ?: throw InvalidExport("$path: not an object")
    private val read = mutableSetOf<String>()

    fun fail(name: String, why: String): Nothing = throw InvalidExport("$path.$name: $why")

    private fun element(name: String): JsonElement {
        read += name
        return members[name] ?: fail(name, "missing")
    }

    fun has(name: String): Boolean = name in members

    fun isNull(name: String): Boolean = element(name) === JsonNull

    private fun primitive(name: String): JsonPrimitive? = element(name).let { if (it === JsonNull) null else it as? JsonPrimitive ?: fail(name, "not a value") }

    fun strOrNull(name: String, max: Int = 200): String? {
        val p = primitive(name) ?: return null
        if (!p.isString) fail(name, "not a text")
        if (p.content.length > max) fail(name, "too long")
        return p.content
    }

    fun str(name: String, max: Int = 200): String = strOrNull(name, max) ?: fail(name, "is null")

    private fun literal(name: String): String? = primitive(name)?.let { if (it.isString) fail(name, "is a text") else it.content }

    fun longOrNull(name: String, range: LongRange = 0L..Long.MAX_VALUE): Long? {
        val text = literal(name) ?: return null
        val v = text.toLongOrNull() ?: fail(name, "not a whole number")
        if (v !in range) fail(name, "out of range")
        return v
    }

    fun long(name: String, range: LongRange = 0L..Long.MAX_VALUE): Long = longOrNull(name, range) ?: fail(name, "is null")

    fun intOrNull(name: String, range: IntRange = 0..Int.MAX_VALUE): Int? = longOrNull(name, range.first.toLong()..range.last.toLong())?.toInt()

    fun int(name: String, range: IntRange = 0..Int.MAX_VALUE): Int = intOrNull(name, range) ?: fail(name, "is null")

    fun doubleOrNull(name: String): Double? {
        val text = literal(name) ?: return null
        val v = text.toDoubleOrNull() ?: fail(name, "not a number")
        if (!v.isFinite() || v < 0) fail(name, "out of range")
        return v
    }

    fun double(name: String): Double = doubleOrNull(name) ?: fail(name, "is null")

    fun boolOrNull(name: String): Boolean? = literal(name)?.let { it.toBooleanStrictOrNull() ?: fail(name, "not true or false") }

    fun bool(name: String): Boolean = boolOrNull(name) ?: fail(name, "is null")

    fun <E : Enum<E>> enum(name: String, values: List<E>): E = str(name).let { text -> values.firstOrNull { it.name == text } ?: fail(name, "unknown value") }

    fun oneOf(name: String, vararg values: String): String = str(name).also { if (it !in values) fail(name, "unknown value") }

    private fun array(name: String): JsonArray = element(name) as? JsonArray ?: fail(name, "not a list")

    fun <T> objects(name: String, f: (Obj) -> T): List<T> = array(name).mapIndexed { i, e ->
        val item = Obj(e, "$path.$name[$i]")
        f(item).also { item.done() }
    }

    /** A member that is a JSON object, as its text; the caller decides what it means. */
    fun rawObject(name: String, maxChars: Int): String {
        val o = element(name) as? JsonObject ?: fail(name, "not an object")
        return o.toString().also { if (it.length > maxChars) fail(name, "too long") }
    }

    fun obj(name: String): Obj = Obj(element(name), "$path.$name")

    /** A list of whole numbers, with null allowed per entry. */
    fun numbers(name: String, range: IntRange = 0..Int.MAX_VALUE): List<Int?> = array(name).map { e ->
        if (e === JsonNull) {
            null
        } else {
            val v = (e as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull() ?: fail(name, "not a whole number")
            if (v !in range) fail(name, "out of range")
            v
        }
    }

    fun done() {
        val unknown = members.keys - read
        if (unknown.isNotEmpty()) throw InvalidExport("$path: unknown member ${unknown.first()}")
    }
}
