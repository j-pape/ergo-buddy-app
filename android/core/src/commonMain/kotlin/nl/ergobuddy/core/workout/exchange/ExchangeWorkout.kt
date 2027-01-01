// The exchange format of contracts/workout.schema.json (workouts built on the website) as the app uses it: parsed, expanded into the block list
// the engine works with, and the same estimates the website shows (contracts/fixtures/analysis.json holds both sides to each other).
package nl.ergobuddy.core.workout.exchange

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.language.CanonicalNames
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.BlockTemplate
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.WorkoutCategory
import kotlin.math.pow

/** The highest `schemaVersion` this app reads. */
const val EXCHANGE_SCHEMA_VERSION = 1

private const val MAX_NAME = 80
private const val MAX_DESCRIPTION = 1000
private const val MAX_DEPTH = 3
private const val MAX_NODES = 100
private const val MAX_BLOCKS = 500

/** A block of a fast interval series: inside a repeat and at most this long. */
private const val SHORT_CUE_SEC = 60

/** A parsed workout: the repeats already expanded, work blocks in them numbered ("Tabata 1.3") as the website does. */
data class ExchangeWorkout(
    val name: String,
    val category: WorkoutCategory?,
    val description: String,
    val openEnded: Boolean,
    /** Without `estimatePctFtp`: that depends on the FTP, see [templates]. */
    val blocks: List<BlockTemplate>,
) {
    val hasTestBlock: Boolean get() = blocks.any { it.kind == BlockKind.TEST }

    /** The blocks for the engine, for a user with [ftp]: distance blocks get the power the website estimates their time with. */
    fun templates(ftp: Int): List<BlockTemplate> = blocks.map { b ->
        if (b.distanceM == null) b else b.copy(estimatePctFtp = roundHalfUpInt(estimatedWatts(b, ftp) / ftp * 100).coerceAtLeast(1))
    }
}

sealed interface ExchangeResult {
    data class Readable(val workout: ExchangeWorkout) : ExchangeResult

    /** Made for a newer app (a higher schema version, or a kind of step or target this app does not know): kept, not usable. */
    data object NeedsUpdate : ExchangeResult

    /** Not a workout the contract allows: kept, not usable. */
    data class Unreadable(val reason: String) : ExchangeResult
}

private class Newer : Exception()

object ExchangeParser {
    fun parse(document: String): ExchangeResult = try {
        val root = Json.parseToJsonElement(document) as? JsonObject ?: throw IllegalArgumentException("not an object")
        val version = root.int("schemaVersion", 1..Int.MAX_VALUE)
        if (version > EXCHANGE_SCHEMA_VERSION) throw Newer()
        var nodes = 0
        val blocks = ArrayList<BlockTemplate>()

        fun expand(steps: List<JsonElement>, counters: List<Int>, depth: Int) {
            require(steps.isNotEmpty()) { "empty steps" }
            for (step in steps) {
                val node = step as JsonObject
                require(++nodes <= MAX_NODES * MAX_BLOCKS) { "too many steps" }
                when (node.text("type")) {
                    "block" -> blocks.add(block(node, counters))
                    "repeat" -> {
                        require(depth < MAX_DEPTH) { "nested too deep" }
                        val times = node.int("times", 2..50)
                        val rest = node["restBetween"]?.takeIf { it !== JsonNull }?.let { it as JsonObject }
                        for (i in 1..times) {
                            expand(node.array("steps"), counters + i, depth + 1)
                            if (i < times && rest != null) blocks.add(block(rest, counters + i))
                            require(blocks.size <= MAX_BLOCKS) { "too many blocks" }
                        }
                    }
                    else -> throw Newer()
                }
                require(blocks.size <= MAX_BLOCKS) { "too many blocks" }
            }
        }
        expand(root.array("steps"), emptyList(), 0)
        val category = root.textOrNull("category")?.let { name -> WorkoutCategory.entries.firstOrNull { it.name == name.uppercase() } ?: throw Newer() }
        ExchangeResult.Readable(
            ExchangeWorkout(
                clean(root.text("name"), MAX_NAME).ifEmpty { "Workout" },
                category,
                clean(root.textOrNull("description").orEmpty(), MAX_DESCRIPTION),
                (root["openEnded"] as? JsonPrimitive)?.content == "true",
                blocks,
            ),
        )
    } catch (_: Newer) {
        ExchangeResult.NeedsUpdate
    } catch (e: Exception) {
        ExchangeResult.Unreadable(e.message.orEmpty())
    }

    /** Free text made safe for one line on screen and for speech: no control characters or line breaks, not longer than [max]. */
    private fun clean(text: String, max: Int): String {
        val spaced = text.map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }.joinToString("")
        var cut = spaced.trim().replace(Regex(" {2,}"), " ").take(max)
        // never half of a surrogate pair
        if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut = cut.dropLast(1)
        return cut.trim()
    }

    private fun block(node: JsonObject, counters: List<Int>): BlockTemplate {
        val kind = node.text("kind").let { k -> BlockKind.entries.firstOrNull { it.name == k.uppercase() } ?: throw Newer() }
        var name = clean(node.text("name"), MAX_NAME).ifEmpty { CanonicalNames.UNNAMED_BLOCK }
        if (counters.isNotEmpty() && kind != BlockKind.REST) name += " " + counters.joinToString(".")
        val length = node["length"] as JsonObject
        val (seconds, meters) = when (length.text("type")) {
            "time" -> length.int("seconds", 1..21_600) to null
            "distance" -> 0 to length.int("meters", 10..100_000)
            else -> throw Newer()
        }
        val target = node["target"]?.takeIf { it !== JsonNull }?.let { target(it as JsonObject) }
        require(kind != BlockKind.TEST || target == null) { "a test block has no target" }
        val strokeRate = node["strokeRate"]?.takeIf { it !== JsonNull }?.let { range(it as JsonObject, 10..60) }
        return BlockTemplate(
            name, kind, seconds, target, strokeRate, meters,
            shortCues = counters.isNotEmpty() && meters == null && seconds <= SHORT_CUE_SEC,
        )
    }

    private fun range(o: JsonObject, allowed: IntRange): IntRange {
        val min = o.int("min", allowed)
        val max = o.int("max", allowed)
        require(min <= max) { "min above max" }
        return min..max
    }

    private fun target(o: JsonObject): TargetSpec {
        fun r(allowed: IntRange) = range(o, allowed)
        return when (o.text("type")) {
            "powerPctFtp" -> r(1..300).let { TargetSpec.PowerPctFtp(it.first, it.last) }
            "powerWatts" -> r(1..1500).let { TargetSpec.PowerWatts(it.first, it.last) }
            "splitPctFtp" -> r(10..300).let { TargetSpec.SplitPctFtp(it.first, it.last) }
            "split" -> r(60..300).let { TargetSpec.Split(it.first, it.last) }
            "heartRateZone" -> r(1..5).let { TargetSpec.HeartRateZone(it.first, it.last) }
            "heartRatePctMax" -> r(30..100).let { TargetSpec.HeartRatePctMax(it.first, it.last) }
            "strokeRate" -> r(10..60).let { TargetSpec.StrokeRateRange(it.first, it.last) }
            else -> throw Newer()
        }
    }

    private fun JsonObject.textOrNull(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it !== JsonNull && it.isString }?.content

    private fun JsonObject.text(name: String): String = requireNotNull(textOrNull(name)) { "missing $name" }

    private fun JsonObject.int(name: String, range: IntRange): Int {
        val v = (get(name) as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
        require(v != null && v in range) { "bad $name" }
        return v
    }

    private fun JsonObject.array(name: String): JsonArray = requireNotNull(get(name) as? JsonArray) { "missing $name" }
}

// ---- the estimates of the website

/** The website's figures for an athlete: estimates for lists and the detail page. */
data class ExchangeFigures(val durationSec: Int, val distanceM: Int, val averageIntensityPct: Int, val load: Int, val blockCount: Int)

private val ZONE_POWER_PCT = intArrayOf(0, 50, 65, 82, 97, 112)

private fun defaultPct(kind: BlockKind) = when (kind) {
    BlockKind.REST -> 30
    BlockKind.COOLDOWN -> 50
    BlockKind.WARMUP -> 55
    BlockKind.FREE -> 60
    BlockKind.INTERVAL -> 75
    BlockKind.TEST -> 100
}

/** Concept2: watts = 2.80 / pace^3, pace in seconds per metre. */
private fun secondsPerMetre(watts: Double): Double = (2.80 / watts).pow(1.0 / 3.0)

/** The power a block is assumed to be rowed at. */
internal fun estimatedWatts(block: BlockTemplate, ftp: Int): Double = when (val t = block.target) {
    is TargetSpec.PowerPctFtp -> ftp * (t.minPct + t.maxPct) / 200.0
    is TargetSpec.SplitPctFtp -> ftp * (t.minPct + t.maxPct) / 200.0
    is TargetSpec.PowerWatts -> (t.minW + t.maxW) / 2.0
    is TargetSpec.Split -> 2.80 / ((t.fastestSec + t.slowestSec) / 2.0 / 500).pow(3)
    is TargetSpec.HeartRateZone -> ftp * (ZONE_POWER_PCT[t.minZone] + ZONE_POWER_PCT[t.maxZone]) / 200.0
    is TargetSpec.HeartRatePctMax -> ftp * maxOf(30.0, 50 + ((t.minPct + t.maxPct) / 2.0 - 60) * 5 / 3) / 100
    is TargetSpec.StrokeRate, is TargetSpec.StrokeRateRange, null -> ftp * defaultPct(block.kind) / 100.0
}

fun ExchangeWorkout.figures(ftp: Int): ExchangeFigures {
    var seconds = 0.0
    var metres = 0.0
    var load = 0.0
    var work = 0.0
    for (b in blocks) {
        val watts = estimatedWatts(b, ftp)
        val s = b.distanceM?.let { it * secondsPerMetre(watts) } ?: b.durationSec.toDouble()
        seconds += s
        metres += b.distanceM?.toDouble() ?: (s / secondsPerMetre(watts))
        val factor = watts / ftp
        load += s / 3600 * factor * factor * 100
        work += s * watts
    }
    return ExchangeFigures(
        roundHalfUpInt(seconds), roundHalfUpInt(metres), if (seconds > 0) roundHalfUpInt(work / seconds / ftp * 100) else 0, roundHalfUpInt(load), blocks.size,
    )
}
