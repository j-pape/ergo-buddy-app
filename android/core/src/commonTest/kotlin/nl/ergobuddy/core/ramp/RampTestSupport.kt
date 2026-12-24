package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.workout.WorkoutSample

/** A simulated rower feeding the runner one sample per second (or none, to simulate a lost connection). */
class SimRower(val runner: RampTestRunner) {
    var sec = 0
    var strokes = 0

    /** One second with a packet: [power] null = no value, [stroking] false = the stroke counter does not move. */
    fun packet(power: Double?, stroking: Boolean = true) {
        sec++
        if (stroking) strokes++
        runner.onSample(WorkoutSample(sec * 1000L, power, if (stroking) 24.0 else 0.0, 140.0, sec * 4.0, strokes))
    }

    /** One second without any packet (only the clock moves). */
    fun silence() {
        sec++
        runner.tick(sec * 1000L)
    }

    fun warmup(power: Double = 100.0, pickup: Double = 150.0) {
        var guard = 0
        while (runner.phase == RampPhase.WARMUP && guard++ < 900) {
            val name = runner.workout.blocks.getOrNull(runner.info.let { 0 })
            packet(if (sec in 488..503 || sec in 543..558) pickup else power)
        }
        check(runner.phase == RampPhase.RAMP) { "warm-up did not end" }
    }

    /** Rows the ramp: [powerFor] gets the seconds since the ramp started and the current step target. Stops when the ramp is over or after [maxSec]. */
    fun ramp(maxSec: Int = 3000, powerFor: (secInRamp: Int, targetW: Int) -> Double?) {
        val start = sec
        var n = 0
        while (runner.phase == RampPhase.RAMP && n++ < maxSec) {
            val target = runner.info.stepTargetW ?: break
            val p = powerFor(sec - start, target)
            if (p == null) silence() else packet(p, stroking = p > 0.0)
        }
    }

    fun cooldown(maxSec: Int = 700) {
        var n = 0
        while (runner.phase == RampPhase.COOLDOWN && n++ < maxSec) packet(90.0)
    }
}

fun newRunner(known: Int? = null, estimated: Int = 150, previous: StepScheme? = null) = RampTestRunner(known, estimated, previous).also { it.start(0) }
