package nl.ergobuddy.core.ramp

/**
 * The simulated rower of the demo mode, so the ramp test can be tried without a rowing machine: easy in the warm-up (with two pickups), then it holds each
 * step 2 W above the target until [CAPACITY_W], and beyond that it falls [FADE_BELOW_W] W under the step, which the end detection notices.
 */
object RampDemo {
    const val CAPACITY_W = 190
    const val HOLD_ABOVE_W = 2
    const val FADE_BELOW_W = 20
    const val WARMUP_W = 100.0
    const val PICKUP_W = 160.0
    const val COOLDOWN_W = 80.0

    /** [blockName] is the name of the current block (the pickups are called "Versnelling ..."); [stepTargetW] is set during the ramp. */
    fun powerW(phase: RampPhase, blockName: String, stepTargetW: Int?): Double = when (phase) {
        RampPhase.WARMUP -> if (blockName.startsWith("Versnelling")) PICKUP_W else WARMUP_W
        RampPhase.RAMP -> stepTargetW?.let { if (it <= CAPACITY_W) it + HOLD_ABOVE_W.toDouble() else (it - FADE_BELOW_W).toDouble() } ?: WARMUP_W
        else -> COOLDOWN_W
    }
}
