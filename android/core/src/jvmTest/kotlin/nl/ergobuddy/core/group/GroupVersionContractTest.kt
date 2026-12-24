package nl.ergobuddy.core.group

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * contracts/group/fixtures/versions.json: what the group version of every library workout and of the edge cases is, written by this code and checked
 * by the website, which refuses the same workouts and shows the same time. Regenerate as said at [GroupContractTest].
 */
class GroupVersionContractTest {
    private val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones())

    private fun time(kind: String, seconds: Int) = block(kind, """{"type":"time","seconds":$seconds}""")

    private fun distance(kind: String, meters: Int) = block(kind, """{"type":"distance","meters":$meters}""")

    private fun block(kind: String, length: String) = """{"type":"block","name":"b","kind":"$kind","length":$length}"""

    private fun repeat(times: Int, rest: String?, vararg steps: String) =
        """{"type":"repeat","times":$times,"steps":[${steps.joinToString(",")}]${rest?.let { ""","restBetween":$it""" }.orEmpty()}}"""

    private fun document(vararg steps: String, openEnded: Boolean = false) =
        """{"schemaVersion":1,"name":"x",${if (openEnded) """"openEnded":true,""" else ""}"steps":[${steps.joinToString(",")}]}"""

    private val cases: List<Pair<String, String>> = listOf(
        "warm-up, cool-down and the rests next to them fall away" to
            document(time("warmup", 300), time("rest", 60), time("interval", 100), time("rest", 40), time("interval", 100), time("rest", 30), time("cooldown", 300)),
        "a warm-up in the middle falls away too" to document(time("interval", 100), time("warmup", 50), time("interval", 100)),
        "free rowing stays" to document(time("free", 600)),
        "repeats, the rest between them stays" to document(time("warmup", 60), repeat(3, time("rest", 30), time("interval", 90)), time("cooldown", 60)),
        "rests at the edges inside a repeat" to document(repeat(3, null, time("rest", 10), time("interval", 20), time("rest", 10))),
        "only warm-up and cool-down" to document(time("warmup", 60), time("cooldown", 60)),
        "only rest" to document(time("rest", 60)),
        "a test over a time" to document(time("warmup", 60), time("test", 1200)),
        "a test over a distance" to document(distance("test", 2000)),
        "a distance block" to document(time("interval", 60), distance("interval", 500)),
        "a distance only in the warm-up" to document(distance("warmup", 1000), time("interval", 60)),
        "open ended" to document(time("interval", 60), openEnded = true),
        "open ended test" to document(time("test", 60), openEnded = true),
        "open ended with nothing left" to document(time("warmup", 60), openEnded = true),
        "exactly four hours" to document(time("interval", 14_400)),
        "a second over four hours" to document(time("interval", 14_400), time("interval", 1)),
        "four hours once the warm-up is gone" to document(time("warmup", 600), time("interval", 14_400)),
        "200 blocks" to document(repeat(50, null, time("interval", 10), time("rest", 5), time("interval", 10), time("free", 10))),
        "201 blocks" to document(repeat(50, null, time("interval", 10), time("free", 5), time("interval", 10), time("free", 10)), time("interval", 10)),
    )

    private fun verdict(workout: Workout, openEnded: Boolean): String {
        val group = GroupWorkout.of(workout, openEnded)
        val refusal = when (group.refusal) {
            null -> return """"refusal": null, "seconds": ${group.totalMs / 1000}"""
            GroupRefusal.TEST_WORKOUT -> "test"
            GroupRefusal.OPEN_ENDED -> "open_ended"
            GroupRefusal.EMPTY -> "empty"
            GroupRefusal.DISTANCE_BLOCKS -> "distance"
            GroupRefusal.TOO_LONG -> "too_long"
        }
        return """"refusal": "$refusal", "seconds": null"""
    }

    private fun file(): String = buildString {
        appendLine("{")
        appendLine("  \"library\": [")
        appendLine(WorkoutLibrary.all.joinToString(",\n") { """    {"id": "${it.id}", ${verdict(it.resolve(context), it.openEnded)}}""" })
        appendLine("  ],")
        appendLine("  \"cases\": [")
        appendLine(
            cases.joinToString(",\n") { (name, json) ->
                val parsed = assertIs<ExchangeResult.Readable>(ExchangeParser.parse(json), name).workout
                val workout = Workout(parsed.name, parsed.templates(200).map { it.resolve(context) })
                """    {"name": "$name", ${verdict(workout, parsed.openEnded)}, "document": $json}"""
            },
        )
        appendLine("  ]")
        appendLine("}")
    }

    @Test
    fun theFixtureMatchesTheCode() {
        val content = file()
        if (System.getenv("ERGOBUDDY_EXPORT_CONTRACTS") == "1") {
            File("build/group-fixtures").mkdirs()
            File("build/group-fixtures", "versions.json").writeText(content)
        } else {
            assertEquals(content, File("../../contracts/group/fixtures/versions.json").readText(), "versions.json is out of date; see the note on this class")
        }
    }
}
