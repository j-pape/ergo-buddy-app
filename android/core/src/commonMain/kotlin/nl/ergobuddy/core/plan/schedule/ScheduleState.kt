package nl.ergobuddy.core.plan.schedule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.daysFromCivil

/** What makes a schedule run, as the server keeps it (`ScheduleState` of the sync contract). Days are epoch days. */
data class ScheduleState(
    /** `notStarted`, `active`, `finished` or `stopped`. */
    val status: String,
    val startEpochDay: Long? = null,
    val pausedSince: Long? = null,
    val missedAnsweredThrough: Long? = null,
    val revision: Int = 0,
    val ftpAtStartW: Int? = null,
    val raceStartMinute: Int? = null,
    val updatedAtMs: Long? = null,
) {
    fun toJson(): String = buildJsonObject {
        put("status", status)
        put("startDate", startEpochDay?.let(::isoDate)?.let { JsonPrimitive(it) } ?: JsonNull)
        put("pausedSince", pausedSince?.let(::isoDate)?.let { JsonPrimitive(it) } ?: JsonNull)
        put("missedAnsweredThrough", missedAnsweredThrough?.let(::isoDate)?.let { JsonPrimitive(it) } ?: JsonNull)
        put("revision", revision)
        put("ftpAtStartW", ftpAtStartW?.let { JsonPrimitive(it) } ?: JsonNull)
        put("raceStartMinute", raceStartMinute?.let { JsonPrimitive(it) } ?: JsonNull)
        put("updatedAt", updatedAtMs?.let { JsonPrimitive(isoDateTime(it)) } ?: JsonNull)
    }.toString()

    companion object {
        const val NOT_STARTED = "notStarted"
        const val ACTIVE = "active"
        const val FINISHED = "finished"
        const val STOPPED = "stopped"

        /** The state of a running plan; [status] is one of the constants. */
        fun of(running: RunningPlan, status: String, updatedAtMs: Long?) = ScheduleState(
            status, running.plan.request.startEpochDay, running.pausedSince, running.missedAnsweredThrough, running.revision, running.ftpAtStartW,
            running.raceStartMinute, updatedAtMs,
        )

        /** Null for text that is not a state this app can read. */
        fun parse(json: String): ScheduleState? = runCatching {
            val o = Json.parseToJsonElement(json) as JsonObject
            fun text(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun number(name: String) = (o[name] as? JsonPrimitive)?.takeIf { !it.isString && it !== JsonNull }?.content?.toIntOrNull()
            ScheduleState(
                status = requireNotNull(text("status")),
                startEpochDay = text("startDate")?.let(::parseDate), pausedSince = text("pausedSince")?.let(::parseDate),
                missedAnsweredThrough = text("missedAnsweredThrough")?.let(::parseDate), revision = number("revision") ?: 0,
                ftpAtStartW = number("ftpAtStartW"), raceStartMinute = number("raceStartMinute"),
            )
        }.getOrNull()
    }
}

/** `2027-01-04` for an epoch day. */
fun isoDate(epochDay: Long): String {
    val d = civilDateOf(epochDay * 86_400_000L)
    return "${d.year.toString().padStart(4, '0')}-${d.month.toString().padStart(2, '0')}-${d.day.toString().padStart(2, '0')}"
}

private fun isoDateTime(epochMs: Long): String {
    val ms = epochMs % 86_400_000L
    fun two(v: Long) = v.toString().padStart(2, '0')
    return isoDate(epochMs / 86_400_000L) + "T" + two(ms / 3_600_000) + ":" + two(ms / 60_000 % 60) + ":" + two(ms / 1000 % 60) + "Z"
}

internal fun parseDate(text: String): Long {
    val m = requireNotNull(Regex("^([0-9]{4})-([0-9]{2})-([0-9]{2})$").find(text)) { "not a date" }
    return daysFromCivil(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
}
