package nl.ergobuddy.core.library

import java.io.File
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.library.BlockTemplate
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.WorkoutTemplate
import nl.ergobuddy.core.workout.library.resolve
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The website's library is generated from [WorkoutLibrary]: `library.json` (the exchange format, contracts/workout.schema.json)
 * and `app-library.json` (the flat blocks with resolved targets, against which the website checks its expansion).
 * This test fails when they differ. After changing the library, rewrite them (and the website's figures) with
 *
 *     docker compose --profile tools run --rm gradle :core:jvmTest --tests '*WebLibraryExportTest' -PexportLibrary=true
 */
class WebLibraryExportTest {
    private val web = File("../../contracts/library")
    private val export = System.getProperty("ergobuddy.exportLibrary") == "true"

    @Test
    fun theWebsiteLibraryMatchesTheApp() = check("library.json", WorkoutLibrary.all.map(::document))

    @Test
    fun theWebsiteFixtureMatchesTheApp() = check("app-library.json", WorkoutLibrary.all.map(::expanded))

    @Test
    fun theRepeatGroupsExpandToTheSameBlocks() {
        for (template in WorkoutLibrary.all) {
            val tree = fold(template.blocks.map(::Item))
            assertEquals(template.blocks.map { it.name to it.kind }, flatten(tree, emptyList()), template.id)
        }
    }

    private fun check(path: String, value: List<Any>) {
        val file = File(web, path)
        val json = Json.write(value) + "\n"
        if (export) file.writeText(json)
        assertEquals(file.readText(), json, "$path differs from the app's library; see the comment on this test")
    }

    // ---- the exchange format

    private fun document(template: WorkoutTemplate) = buildMap<String, Any> {
        put("schemaVersion", 1)
        put("id", template.id)
        put("name", template.name)
        put("category", template.category.name.lowercase())
        put("description", template.description)
        if (template.openEnded) put("openEnded", true)
        put("steps", fold(template.blocks.map(::Item)).map(::step))
    }

    private fun step(node: Node): Map<String, Any> = when (node) {
        is Item -> block(node.block, node.name)
        is Group -> buildMap {
            put("type", "repeat")
            put("times", node.times)
            put("steps", node.steps.map(::step))
            node.rest?.let { put("restBetween", block(it.block, it.name)) }
        }
    }

    private fun block(block: BlockTemplate, name: String) = buildMap<String, Any> {
        put("type", "block")
        put("name", name)
        put("kind", block.kind.name.lowercase())
        val distance = block.distanceM
        put("length", if (distance == null) mapOf("type" to "time", "seconds" to block.durationSec) else mapOf("type" to "distance", "meters" to distance))
        block.target?.let { put("target", target(it)) }
        block.spmRange?.let { put("strokeRate", mapOf("min" to it.first, "max" to it.last)) }
    }

    private fun target(spec: TargetSpec): Map<String, Any> {
        fun range(type: String, min: Int, max: Int) = mapOf("type" to type, "min" to min, "max" to max)
        return when (spec) {
            is TargetSpec.PowerPctFtp -> range("powerPctFtp", spec.minPct, spec.maxPct)
            is TargetSpec.PowerWatts -> range("powerWatts", spec.minW, spec.maxW)
            is TargetSpec.SplitPctFtp -> range("splitPctFtp", spec.minPct, spec.maxPct)
            is TargetSpec.HeartRateZone -> range("heartRateZone", spec.minZone, spec.maxZone)
            is TargetSpec.HeartRatePctMax -> range("heartRatePctMax", spec.minPct, spec.maxPct)
            is TargetSpec.StrokeRate -> range("strokeRate", spec.spm - spec.margin, spec.spm + spec.margin)
            is TargetSpec.StrokeRateRange -> range("strokeRate", spec.minSpm, spec.maxSpm)
            is TargetSpec.Split -> range("split", spec.fastestSec, spec.slowestSec)
        }
    }

    // ---- what the app rows, for a rower with FTP 200 and maximum heart rate 185

    private fun expanded(template: WorkoutTemplate): Map<String, Any> {
        val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones(185))
        return buildMap {
            put("id", template.id)
            put("name", template.name)
            put("category", template.category.name.lowercase())
            put("description", template.description)
            put("openEnded", template.openEnded)
            // With distance blocks the total depends on the assumed power, which the website estimates its own way.
            put("totalSeconds", if (template.isDistanceBased) null.orNull() else template.totalDurationSec)
            put("blocks", template.blocks.map { block ->
                buildMap<String, Any> {
                    put("name", block.name)
                    put("kind", block.kind.name.lowercase())
                    put("seconds", if (block.distanceM == null) block.durationSec else null.orNull())
                    put("meters", block.distanceM ?: null.orNull())
                    put("target", block.target?.let(::target) ?: null.orNull())
                    put("strokeRate", block.spmRange?.let { mapOf("min" to it.first, "max" to it.last) } ?: null.orNull())
                    put("resolved", block.target?.let { resolved(it.resolve(context)) } ?: null.orNull())
                }
            })
        }
    }

    private fun resolved(target: Target): List<Int> = when (target) {
        is Target.Power -> listOf(target.minW, target.maxW)
        is Target.HeartRate -> listOf(target.minBpm, target.maxBpm)
        is Target.StrokeRate -> listOf(target.minSpm, target.maxSpm)
        is Target.Split -> listOf(target.fastestSec, target.slowestSec)
    }

    private fun Nothing?.orNull(): Any = Json.Null

    // ---- the app's flat list back into repeat groups
    //
    // The website numbers the work blocks inside a group ("Interval 2", "Tabata 1.3"), so consecutive blocks whose only
    // difference is that number can be written once. Anything else stays as it is.

    private sealed interface Node

    private data class Item(val block: BlockTemplate, val name: String = block.name) : Node

    private data class Group(val times: Int, val steps: List<Node>, val rest: Item?) : Node

    private fun fold(items: List<Item>): List<Node> {
        val nodes = mutableListOf<Node>()
        var start = 0
        while (start < items.size) {
            val best = groupAt(items, start)
            if (best == null) {
                nodes += items[start]
                start++
            } else {
                nodes += Group(best.times, fold(best.body), best.rest)
                start += best.covered
            }
        }
        return nodes
    }

    private class Candidate(val times: Int, val body: List<Item>, val rest: Item?, val covered: Int)

    /** The repeat starting at [start] that covers the most blocks, if any. */
    private fun groupAt(items: List<Item>, start: Int): Candidate? {
        var best: Candidate? = null
        for (length in 1..(items.size - start) / 2) {
            val body = items.subList(start, start + length).map { unnumbered(it, 1) ?: return@map null }
            if (body.any { it == null }) continue
            val between = items.getOrNull(start + length)?.takeIf { it.block.kind == BlockKind.REST }
            for (rest in listOfNotNull(between).map<Item, Item?> { it } + null) {
                val gap = if (rest == null) 0 else 1
                var times = 1
                while (true) {
                    val at = start + times * (length + gap)
                    if (at + length > items.size) break
                    if (rest != null && items[at - 1] != rest) break
                    if (items.subList(at, at + length).map { unnumbered(it, times + 1) } != body) break
                    times++
                }
                val covered = times * length + (times - 1) * gap
                if (times >= 2 && covered > (best?.covered ?: 0)) best = Candidate(times, body.filterNotNull(), rest, covered)
            }
        }
        return best
    }

    /** The block without repeat number [number] in front of its numbers; a rest has none. `null` when it does not fit. */
    private fun unnumbered(item: Item, number: Int): Item? {
        if (item.block.kind == BlockKind.REST) return item
        val match = Regex("(.*) (\\d+(?:\\.\\d+)*)").matchEntire(item.name) ?: return null
        val (base, numbers) = match.destructured
        val parts = numbers.split('.')
        if (parts.first().toInt() != number) return null
        val name = if (parts.size == 1) base else "$base ${parts.drop(1).joinToString(".")}"
        return Item(item.block.copy(name = name), name)
    }

    /** What the website's expansion gives, names and kinds. */
    private fun flatten(nodes: List<Node>, counters: List<Int>): List<Pair<String, BlockKind>> = nodes.flatMap { node ->
        when (node) {
            is Item -> {
                val numbered = counters.isNotEmpty() && node.block.kind != BlockKind.REST
                listOf((if (numbered) "${node.name} ${counters.joinToString(".")}" else node.name) to node.block.kind)
            }
            is Group -> (1..node.times).flatMap { i ->
                flatten(node.steps, counters + i) + if (i < node.times && node.rest != null) listOf(node.rest.name to node.rest.block.kind) else emptyList()
            }
        }
    }

    /** Just enough JSON writing: maps keep their order, four spaces per level. */
    private object Json {
        object Null

        fun write(value: Any, indent: String = ""): String {
            val inner = "$indent    "
            return when (value) {
                is Null -> "null"
                is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
                is Int, is Boolean -> value.toString()
                is Map<*, *> -> value.entries.joinToString(",\n", "{\n", "\n$indent}") { (k, v) -> "$inner\"$k\": ${write(v!!, inner)}" }
                is List<*> -> if (value.isEmpty()) "[]" else value.joinToString(",\n", "[\n", "\n$indent]") { inner + write(it!!, inner) }
                else -> error("cannot write $value")
            }
        }
    }
}
