package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.slingshot.SlingshotModel.DOUBLE_MEASURE_MS
import nl.ergobuddy.core.slingshot.SlingshotModel.JERK_MS
import nl.ergobuddy.core.slingshot.SlingshotModel.lerp

/**
 * The pull while a round runs: every stroke is one jerk of the pouch backwards (250 ms, then exactly still). Fed with the strokes of the engine
 * ([onStroke]), read per frame with [at]. Rules of the design: a stroke within 80 ms of the previous is a double measurement and is ignored; a stroke
 * during a jerk starts a new one from where the pouch is now, without speed, to the old target plus the new jerk; the jerk is at least 12 dp and never
 * takes the pouch past 354 dp. With reduced motion there is no overshoot: the pouch moves linearly to the new place in 100 ms.
 */
class SlingshotPull(var reduced: Boolean = false) {
    /** Pull length in dp behind the fork, the tension 0..1 and the seconds since the last jerk started, as of the last [at]. */
    var px = SlingshotModel.pxOf(0.0)
        private set
    var tension = 0.0
        private set
    var tauS = 99.0
        private set

    /** Before the first stroke the band hangs slack. */
    var slack = true
        private set

    /** A stroke that was much stronger than the ones before (more than 110 % of their mean, from the third stroke): sparks and dust. */
    var strong = false
        private set

    /** Where the pouch will be when the jerk that runs has finished (the pull that a shot starts from). */
    val targetPx: Double get() = toPx

    private var fromPx = px
    private var toPx = px
    private var fromF = 0.0
    private var toF = 0.0
    private var startMs = Long.MIN_VALUE / 2
    private var lastStrokeMs = Long.MIN_VALUE / 2
    private var strokes = 0
    private var sumW = 0

    fun reset() {
        px = SlingshotModel.pxOf(0.0); tension = 0.0; tauS = 99.0; slack = true; strong = false
        fromPx = px; toPx = px; fromF = 0.0; toF = 0.0
        startMs = Long.MIN_VALUE / 2; lastStrokeMs = Long.MIN_VALUE / 2; strokes = 0; sumW = 0
    }

    /** A stroke of [watts] at [nowMs], when the total of the round before it was [totalBefore]. Returns false for a double measurement. */
    fun onStroke(nowMs: Long, totalBefore: Int, watts: Int): Boolean {
        if (nowMs - lastStrokeMs < DOUBLE_MEASURE_MS) return false
        at(nowMs)
        val base = if (nowMs - startMs < JERK_MS) toPx else px
        val jerk = SlingshotModel.jerkSize(totalBefore, watts, base)
        strong = strokes >= 2 && watts * strokes > 1.10 * sumW
        strokes++; sumW += watts
        fromPx = px; fromF = tension
        toPx = base + jerk
        toF = SlingshotModel.tensionOf((totalBefore + watts).toDouble())
        startMs = nowMs; lastStrokeMs = nowMs; slack = false
        return true
    }

    /** The drawn pull at [nowMs]. */
    fun at(nowMs: Long) {
        val tau = (nowMs - startMs) / 1000.0
        tauS = tau.coerceAtMost(99.0)
        val j = if (reduced) (tau / .1).coerceIn(0.0, 1.0) else SlingshotModel.jerk(tau, .18)
        px = lerp(fromPx, toPx, j)
        tension = lerp(fromF, toF, minOf(1.0, j))
    }
}
