package nl.ergobuddy.core.group

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GroupClockTest {
    /** A ping at own time [t0] with the reference [offset] ahead and the given one-way delays. */
    private fun ping(t0: Long, offset: Long, up: Long, down: Long) = PingSample(t0, t0 + up + offset, t0 + up + offset, t0 + up + down)

    @Test
    fun theSlowAnswersDoNotCount() {
        val sync = ClockSync()
        repeat(8) { sync.add(ping(it * 250L, 5_000, 20, 20)) }
        repeat(8) { sync.add(ping(2_000 + it * 250L, 5_000, 400, 30)) }
        val estimate = assertNotNull(sync.estimate)
        assertEquals(5_000.0, estimate.offsetMs)
        assertEquals(20, estimate.errorBoundMs)
        assertTrue(sync.isOk)
    }

    @Test
    fun theErrorStaysWithinHalfTheRoundTrip() {
        val sync = ClockSync()
        repeat(8) { sync.add(ping(it * 250L, -700, 90, 10)) }
        val estimate = assertNotNull(sync.estimate)
        assertEquals(-660.0, estimate.offsetMs)
        assertTrue(abs(estimate.offsetMs + 700) <= estimate.errorBoundMs)
    }

    @Test
    fun driftIsLearnedFromBurstsFarEnoughApart() {
        val sync = ClockSync()
        for (burst in 0..5) {
            val at = burst * 120_000L
            // the reference gains 50 ms per 1000 s
            repeat(8) { sync.add(ping(at + it * 250L, 1_000 + (at / 20_000), 10, 10)) }
            sync.endBurst()
        }
        val estimate = assertNotNull(sync.estimate)
        assertTrue(abs(estimate.drift - 50e-6) < 10e-6, "drift ${estimate.drift}")
    }

    @Test
    fun correctionCreepsFreezesAndJumpsOnlyWhenFarOff() {
        val clock = SharedClock()
        clock.update(0, ClockEstimate(0, 1_000.0, 10, 0.0), frozen = false)
        assertEquals(1_000, clock.sharedAt(0), "the first estimate is taken over at once")
        clock.update(1_000, ClockEstimate(1_000, 1_100.0, 10, 0.0), frozen = false)
        assertEquals(2_020, clock.sharedAt(1_000), "20 ms per second")
        clock.update(3_000, ClockEstimate(3_000, 1_100.0, 10, 0.0), frozen = true)
        assertEquals(4_020, clock.sharedAt(3_000))
        clock.update(4_000, ClockEstimate(4_000, 2_000.0, 10, 0.0), frozen = true)
        assertEquals(5_020, clock.sharedAt(4_000), "no jump during a countdown")
        assertEquals(0, clock.jumps)
        clock.update(5_000, ClockEstimate(5_000, 2_000.0, 10, 0.0), frozen = false)
        assertEquals(7_000, clock.sharedAt(5_000))
        assertEquals(1, clock.jumps)
        assertEquals(5_000, clock.localAt(7_000))
    }

    @Test
    fun pingsComeInBurstsAlsoBeforeABlockChange() {
        val planner = ResyncPlanner()
        fun burstsBetween(from: Long, to: Long, next: (Long) -> Long?) =
            (from until to step 50).count { planner.pingDue(it, next(it)) } / GroupConfig.PINGS_PER_BURST
        assertEquals(1, burstsBetween(0, 100_000) { null })
        assertEquals(1, burstsBetween(100_000, 180_000) { null }, "every two minutes")
        assertEquals(1, burstsBetween(180_000, 200_000) { 200_000 - it }, "before the block change, not again inside 30 s")
    }
}
