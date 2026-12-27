// The JSON of the sync contract (examples in contracts/sync/examples), written and read by hand. Values that are null are left out; unknown members are ignored.
package nl.ergobuddy.account

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.storage.sync.ChangesPage
import nl.ergobuddy.storage.sync.FavoriteChange
import nl.ergobuddy.storage.sync.LinkRequest
import nl.ergobuddy.storage.sync.LinkResponse
import nl.ergobuddy.storage.sync.ProfileSnapshot
import nl.ergobuddy.storage.sync.RemoteChange
import nl.ergobuddy.storage.sync.SchedulePut
import nl.ergobuddy.storage.sync.ScheduleSaved
import nl.ergobuddy.storage.sync.SessionUpload
import nl.ergobuddy.core.plan.schedule.ScheduleState
import kotlin.time.Instant

internal object SyncJson {
    private fun time(epochMs: Long) = Instant.fromEpochMilliseconds(epochMs).toString()

    private fun numbers(values: List<Int?>) = JsonArray(values.map { if (it == null) JsonNull else JsonPrimitive(it) })

    /** Leaves a member out instead of writing null. */
    private fun kotlinx.serialization.json.JsonObjectBuilder.opt(name: String, value: Number?) { if (value != null) put(name, value) }

    private fun kotlinx.serialization.json.JsonObjectBuilder.opt(name: String, value: String?) { if (value != null) put(name, value) }

    fun link(request: LinkRequest): JsonObject = buildJsonObject {
        put("code", request.code)
        put(
            "device",
            buildJsonObject {
                put("installationId", request.installationId)
                put("name", request.deviceName.take(80).ifBlank { "Telefoon" })
                put("platform", request.platform)
                put("appVersion", request.appVersion.take(20))
            },
        )
    }

    fun session(s: SessionUpload): JsonObject = buildJsonObject {
        opt("workoutId", s.workoutId)
        put("workoutName", s.workoutName)
        put("startedAt", time(s.startedAtMs))
        put("durationS", s.durationS)
        opt("distanceM", s.distanceM)
        opt("avgPowerW", s.avgPowerW)
        opt("avgSplitS", s.avgSplitS)
        opt("avgSpm", s.avgSpm)
        opt("avgHeartRate", s.avgHeartRate)
        opt("timeInTargetPct", s.timeInTargetPct)
        opt("ftpUsedW", s.ftpUsedW)
        put("ftpEstimated", s.ftpEstimated)
        opt("ftpCandidateW", s.ftpCandidateW)
        put("completed", s.completed)
        opt("machine", s.machine)
        opt("heartRateSource", s.heartRateSource)
        put(
            "blocks",
            buildJsonArray {
                for (b in s.blocks) {
                    add(
                        buildJsonObject {
                            put("index", b.index)
                            put("name", b.name)
                            put("kind", b.kind)
                            put("targetText", b.targetText)
                            put("durationS", b.durationS)
                            opt("inTargetPct", b.inTargetPct)
                            opt("avgPowerW", b.avgPowerW)
                            opt("avgHeartRate", b.avgHeartRate)
                        },
                    )
                }
            },
        )
        s.game?.let { g ->
            put(
                "game",
                buildJsonObject {
                    put("type", g.type)
                    put("v", g.v)
                    if (g.type == "slingshot") {
                        put("rules", g.rules ?: 0)
                        put("complete", g.completed)
                        put("interrupted", g.interrupted ?: false)
                        put("total", g.total ?: 0)
                        put(
                            "rounds",
                            JsonArray(
                                g.rounds.orEmpty().map { r ->
                                    buildJsonObject { put("points", r.points); put("strokes", r.strokes); put("interrupted", r.interrupted) }
                                },
                            ),
                        )
                        opt("machine", g.machine)
                    } else {
                        put("course", g.course)
                        put("timeMs", g.timeMs)
                        g.legs?.let { l -> put("legs", JsonArray(l.map { JsonPrimitive(it) })) }
                        put("completed", g.completed)
                        put("gap", g.gap)
                        opt("machine", g.machine)
                    }
                },
            )
        }
        s.series?.let { series ->
            put(
                "series",
                buildJsonObject {
                    put("format", 1)
                    put("t", numbers(series.t))
                    put("powerW", numbers(series.powerW))
                    put("spm", numbers(series.spm))
                    series.heartRate?.let { put("heartRate", numbers(it)) }
                },
            )
        }
    }

    fun profile(p: ProfileSnapshot): JsonObject = buildJsonObject {
        put("ftpW", p.ftpW)
        put("ftpEstimated", p.ftpEstimated)
        opt("ftpTestedAt", p.ftpTestedAtMs?.let(::time))
        put("weightKg", p.weightKg)
        put("powerZoneLowerBoundsPct", numbers(p.powerZoneLowerBoundsPct))
        opt("maxHeartRate", p.maxHeartRate)
        p.maxHeartRateEstimated?.let { put("maxHeartRateEstimated", it) }
        opt("restingHeartRate", p.restingHeartRate)
        p.heartRateZoneLowerBounds?.let { put("heartRateZoneLowerBounds", numbers(it)) }
        opt("sex", p.sex)
    }

    fun favorites(changes: List<FavoriteChange>): JsonObject = buildJsonObject {
        put(
            "changes",
            buildJsonArray {
                for (c in changes) add(buildJsonObject { put("workoutId", c.workoutId); put("favorite", c.favorite) })
            },
        )
    }

    // ---- reading; anything unexpected throws

    private fun JsonElement.obj() = this as JsonObject

    private fun JsonObject.value(name: String): JsonPrimitive? = (get(name) as? JsonPrimitive)?.takeIf { it !== JsonNull }

    private fun JsonObject.textOrNull(name: String): String? = value(name)?.takeIf { it.isString }?.content

    private fun JsonObject.text(name: String): String = requireNotNull(textOrNull(name)) { "missing $name" }

    private fun JsonObject.int(name: String): Int = requireNotNull(value(name)?.content?.toIntOrNull()) { "missing $name" }

    private fun JsonObject.bool(name: String): Boolean = requireNotNull(value(name)?.content?.toBooleanStrictOrNull()) { "missing $name" }

    private fun JsonObject.consent(): Boolean = getValue("consent").obj().bool("heartRate")

    fun linkResponse(body: String): LinkResponse {
        val o = Json.parseToJsonElement(body).obj()
        val token = o.text("token")
        require(token.isNotBlank() && token.all { it.code in 0x21..0x7E }) { "bad token" }
        return LinkResponse(token, o.text("deviceId"), o.text("accountId"), o.text("accountName"), o.consent())
    }

    fun changes(body: String): ChangesPage {
        val o = Json.parseToJsonElement(body).obj()
        val changes = (o.getValue("changes") as JsonArray).map { change(it.obj()) }
        val fields = (o["profileFields"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }?.toSet().orEmpty()
        val games = (o["games"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.toIntOrNull()?.let { k to it } }?.toMap().orEmpty()
        return ChangesPage(changes, o.text("cursor"), o.bool("hasMore"), o.consent(), fields, o.textOrNull("profileFieldsSince"), games)
    }

    private fun change(o: JsonObject): RemoteChange = when (o.textOrNull("type")) {
        "workout" -> RemoteChange.Workout(
            o.text("id"), o.text("origin"), o.int("version"), o.text("name"), o.textOrNull("category"), o.textOrNull("sharedBy"),
            o.int("schemaVersion"), o.getValue("document").obj().toString(),
        )
        "workoutDeleted" -> RemoteChange.WorkoutDeleted(o.text("id"))
        "favorite" -> RemoteChange.Favorite(o.text("workoutId"), o.bool("favorite"))
        "schedule" -> if (o.value("deleted")?.content == "true") {
            RemoteChange.ScheduleDeleted(o.text("id"))
        } else {
            RemoteChange.Schedule(
                o.text("id"), o.int("version"), o.text("source"), o.getValue("document").obj().toString(),
                (o["state"] as? JsonObject)?.let { ScheduleState.parse(it.toString()) }, o.textOrNull("ownerDeviceId"),
            )
        }
        else -> RemoteChange.Unknown
    }

    fun schedulePut(p: SchedulePut): JsonObject = buildJsonObject {
        put("baseVersion", p.baseVersion)
        p.document?.let { put("document", Json.parseToJsonElement(it)) }
        p.state?.let { put("state", Json.parseToJsonElement(it.toJson())) }
        if (p.takeOver) put("takeOver", true)
    }

    fun scheduleSaved(body: String): ScheduleSaved = ScheduleSaved(Json.parseToJsonElement(body).obj().int("version"))

    /** What a 409 holds: the version and owner the server has. */
    fun refusal(body: String): Pair<Int?, String?> = runCatching {
        val o = Json.parseToJsonElement(body).obj()
        (o.value("currentVersion")?.content?.toIntOrNull()) to o.textOrNull("ownerDeviceId")
    }.getOrDefault(null to null)

    /** The `code` of an error body; null when it is not one of ours. */
    fun errorCode(body: String): String? = runCatching { Json.parseToJsonElement(body).obj().textOrNull("code") }.getOrNull()
}
