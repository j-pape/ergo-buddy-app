package nl.ergobuddy.core.command

import nl.ergobuddy.core.workout.WorkoutSample
import java.io.File
import kotlin.math.max
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Simulated rowers who always do the right thing, on a machine like a PM5 (every stroke reported at once, a little late) and like a WaterRower (a packet a
 * second: the stroke is seen up to a second late and the power is a smoothed figure with noise). Nobody here makes a mistake, so every verdict that puts
 * a rower out is a wrong one. The numbers go to `build/command-simulation.txt`.
 */
class CommandSimulationTest {
    private enum class Machine { PM5, WATERROWER }

    private class Behaviour(var rate: Double, var power: Double)

    /** One game of one rower; returns (calls judged, calls wrongly judged out, outcomes that were not the right ones). */
    private fun play(machine: Machine, seed: Long, baseRate: Double, basePower: Double, maxCalls: Int = 40, log: MutableMap<String, IntArray>? = null, fallForIt: Boolean = false): Pair<Int, Int> {
        val rnd = Random(seed)
        val engine = CommandEngine(CommandSeries(seed))
        fun gauss(): Double = (0 until 12).sumOf { rnd.nextDouble() } - 6.0
        var t = 0L
        var count = 0
        // what the rower does now, and when the next real stroke happens
        val now = Behaviour(baseRate, basePower)
        var nextStrokeAt = 1500L
        var lastStrokePower = basePower
        var pending: Triple<CommandCall, Long, Boolean>? = null // the order that was given, when the rower starts reacting, reacting yet
        var stopUntil = 0L
        var packetAt = 1000L
        var pm5Pending = ArrayList<Pair<Long, Double>>() // (reported at, power) of strokes not yet reported
        var pm5Power = basePower
        var calls = 0
        var wrong = 0
        engine.onSample(WorkoutSample(0, strokeCount = 0))
        var strokesSincePacket = 0
        val endAt = 25 * 60_000L
        while (t < endAt && calls < maxCalls) {
            t += 10
            // the rower reacts to an order after a human reaction time
            pending?.let { (call, reactAt, _) ->
                if (t >= reactAt && (call.withCommand || fallForIt)) {
                    when (call.order) {
                        CommandOrder.FASTER -> now.rate = baseRate + 6
                        CommandOrder.SLOWER -> now.rate = baseRate - 6
                        CommandOrder.STRONGER -> now.power = basePower * 1.3
                        CommandOrder.SOFTER -> now.power = basePower * 0.7
                        CommandOrder.FASTER_AND_STRONGER -> { now.rate = baseRate + 6; now.power = basePower * 1.3 }
                        CommandOrder.FULL_POWER -> now.power = basePower * 1.4
                        CommandOrder.STOP -> stopUntil = Long.MAX_VALUE
                        CommandOrder.HOLD -> Unit
                    }
                    pending = Triple(call, reactAt, true)
                }
            }
            if (t >= nextStrokeAt && t >= stopUntil) {
                val power = max(20.0, now.power * (1 + 0.045 * gauss() / 1.0 * 0.5))
                lastStrokePower = power
                count++
                strokesSincePacket++
                if (machine == Machine.PM5) pm5Pending += (t + 50 + rnd.nextInt(250)) to power
                val interval = 60_000.0 / now.rate * (1 + 0.04 * gauss() * 0.5)
                nextStrokeAt = t + interval.toLong()
            } else if (t >= nextStrokeAt && stopUntil != 0L) {
                nextStrokeAt = t + 200
            }
            // what the machine reports
            var judgment: CommandJudgment? = null
            if (machine == Machine.PM5) {
                val due = pm5Pending.filter { it.first <= t }
                var reported = count - pm5Pending.size
                for ((at, power) in due) {
                    pm5Pending.remove(at to power)
                    reported++
                    pm5Power = power
                    judgment = judgment ?: engine.onSample(WorkoutSample(at.coerceAtMost(t), powerW = power, strokeCount = reported)).judgment
                }
                if (due.isEmpty() && t % 250L == 0L) judgment = engine.onSample(WorkoutSample(t, powerW = pm5Power, strokeCount = count - pm5Pending.size)).judgment
            } else if (t >= packetAt) {
                packetAt = t + 950 + rnd.nextInt(100)
                val shown = lastStrokePower * (1 + 0.06 * gauss() * 0.5)
                judgment = engine.onSample(WorkoutSample(t, powerW = shown, strokeCount = count)).judgment
                strokesSincePacket = 0
            }
            judgment = judgment ?: engine.tick(t).judgment
            if (engine.nextCall() != null && pending == null) {
                val call = engine.issueNext(t)!!
                pending = Triple(call, t + 400 + rnd.nextInt(700), false)
            }
            if (judgment != null) {
                calls++
                val key = "${judgment.call.order}${if (judgment.call.withCommand) " (commando)" else " (no commando)"}"
                log?.getOrPut(key) { IntArray(2) }?.let { it[0]++; if (judgment.out) it[1]++ }
                if (judgment.out) { wrong++; break }
                // back to normal after a verdict
                now.rate = baseRate; now.power = basePower; stopUntil = 0L
                nextStrokeAt = max(nextStrokeAt, t + 800)
                pending = null
            }
        }
        return calls to wrong
    }

    private fun rate(machine: Machine, baseRate: Double, basePower: Double, log: MutableMap<String, IntArray>, games: Int = 300, fallForIt: Boolean = false): Pair<Double, Int> {
        var calls = 0
        var wrong = 0
        for (s in 1..games) { val (c, w) = play(machine, s.toLong(), baseRate, basePower, log = log, fallForIt = fallForIt); calls += c; wrong += w }
        return wrong / calls.toDouble() to calls
    }

    /** A WaterRower does not reach a high rate (the owner: it cannot go fast), and reports about once a second: a stroke rate of 28 does not exist there. */
    private fun ratesOf(machine: Machine) = if (machine == Machine.PM5) listOf(24.0 to 150.0, 18.0 to 110.0, 28.0 to 230.0) else listOf(24.0 to 150.0, 18.0 to 110.0)

    @Test fun aRowerWhoDoesItRightIsNotWronglyPutOut() {
        val lines = ArrayList<String>()
        val limits = mapOf(Machine.PM5 to 0.02, Machine.WATERROWER to 0.06)
        val failures = ArrayList<String>()
        for (machine in Machine.entries) for ((rateS, power) in ratesOf(machine)) {
            val log = HashMap<String, IntArray>()
            val (r, calls) = rate(machine, rateS, power, log)
            lines += "$machine at $rateS spm, $power W: ${"%.1f".format(r * 100)} % of $calls calls wrongly out"
            for ((k, v) in log.toSortedMap()) lines += "    $k: ${v[1]} of ${v[0]} wrongly out"
            if (r > limits.getValue(machine)) failures += lines.first { it.startsWith("$machine at $rateS") }
        }
        File("build").mkdirs()
        File("build/command-simulation.txt").writeText(lines.joinToString("\n") + "\n")
        println(lines.joinToString("\n"))
        assertTrue(failures.isEmpty(), failures.joinToString("; "))
    }

    /** A rower who does every order, also those without commando (falls for it): the game has to catch them, or it is no game. */
    @Test fun aRowerWhoFallsForItIsCaught() {
        val lines = ArrayList<String>()
        val failures = ArrayList<String>()
        for (machine in Machine.entries) for ((rateS, power) in ratesOf(machine).take(2)) {
            val log = HashMap<String, IntArray>()
            rate(machine, rateS, power, log, games = 200, fallForIt = true)
            for ((k, v) in log.toSortedMap()) if (k.contains("no commando")) {
                val share = v[1] / v[0].toDouble()
                lines += "$machine at $rateS spm: $k: ${v[1]} of ${v[0]} caught (${"%.0f".format(share * 100)} %)"
                if (share < 0.8) failures += lines.last()
            }
        }
        File("build").mkdirs()
        File("build/command-fooled.txt").writeText(lines.joinToString("\n") + "\n")
        assertTrue(failures.isEmpty(), failures.joinToString("; "))
    }
}
