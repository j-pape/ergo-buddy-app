package nl.ergobuddy.core.fitness

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Short, seeded run of the simulation as a regression guard. The large run is opt-in:
 * `docker compose --profile tools run --rm -e ERGOBUDDY_FITNESS_SIM=full gradle :core:jvmTest --tests '*FitnessSimulationTest' --rerun`,
 * result in core/build/fitness-simulation.txt.
 */
class FitnessSimulationTest {
    private val changes = listOf(0.0, 0.03, 0.06, 0.10, -0.06, -0.10)

    @Test
    fun seededRunStaysNearTheDocumentedResults() {
        val unchanged = FitnessSimulation.simulate(0.0, 200, seed = 1)
        val better = FitnessSimulation.simulate(0.10, 200, seed = 1)
        println(line("unchanged", unchanged))
        println(line("+10%", better))
        assertTrue(unchanged.compared > 0.8, "most rowers get a comparison")
        assertTrue(FitnessSimulation.simulate(0.0, 200, seed = 1, world = FitnessSimulation.World(temperatureAmplitudeC = 0.0..0.0)).anyHalfYear < 0.05, "few false alarms without temperature")
        assertTrue(better.found > better.wrongDirection, "a real improvement is found more often than the opposite")
    }

    @Test
    fun fullStudyWhenAskedFor() {
        if (System.getenv("ERGOBUDDY_FITNESS_SIM") != "full") return
        val out = StringBuilder()
        val worlds = listOf(
            "seasons" to FitnessSimulation.World(),
            "mild seasons" to FitnessSimulation.World(temperatureAmplitudeC = 0.5..2.0),
            "no temperature" to FitnessSimulation.World(temperatureAmplitudeC = 0.0..0.0),
        )
        out.appendLine("=== the method in use, rower takes the test, 4000 rowers")
        for ((world, w) in worlds) {
            for (c in changes) out.appendLine("$world " + line("${(c * 100).toInt()}%", FitnessSimulation.simulate(c, 4000, seed = 7, world = w)))
        }
        val old = ChangeThresholds(0.05, 2.0, 2, 0.06, 2.5, 3)
        val variants = listOf(
            "not now every time" to (ChangeThresholds() to FitnessSimulation.Variant(takesTest = false)),
            "earlier thresholds" to (old to FitnessSimulation.Variant()),
            "ask at suggestion, 2 C" to (ChangeThresholds() to FitnessSimulation.Variant(askAtSuggestionC = 2.0)),
            "ask at suggestion, 3 C" to (ChangeThresholds() to FitnessSimulation.Variant(askAtSuggestionC = 3.0)),
            "skip warm or cold workouts, 2 C" to (ChangeThresholds() to FitnessSimulation.Variant(skipWhenTooWarmC = 2.0)),
            "skip warm or cold workouts, 3 C" to (ChangeThresholds() to FitnessSimulation.Variant(skipWhenTooWarmC = 3.0)),
            "baseline max 90 days" to (ChangeThresholds() to FitnessSimulation.Variant(baselineMaxAgeDays = 90)),
            "baseline max 120 days" to (ChangeThresholds() to FitnessSimulation.Variant(baselineMaxAgeDays = 120)),
            "baseline max 180 days" to (ChangeThresholds() to FitnessSimulation.Variant(baselineMaxAgeDays = 180)),
        )
        for ((world, w) in worlds) {
            out.appendLine("=== variants, $world, 4000 rowers")
            for ((name, v) in variants) {
                out.appendLine("-- $name")
                for (c in changes) out.appendLine(line("${(c * 100).toInt()}%", FitnessSimulation.simulate(c, 4000, seed = 7, v.first, w, v.second)))
            }
        }
        File("build").mkdirs()
        File("build/fitness-simulation.txt").writeText(out.toString())
    }

    private fun line(name: String, o: FitnessSimulation.Outcome): String {
        fun pct(x: Double) = (x * 1000).toInt() / 10.0
        return "$name: any=${pct(o.anyHalfYear)}% perYear=${(o.perYear * 100).toInt() / 100.0} found=${pct(o.found)}% " +
            "wrong=${pct(o.wrongDirection)}% days=${o.medianDaysToFind} compared=${pct(o.compared)}% n=${(o.measurements * 10).toInt() / 10.0}"
    }
}
