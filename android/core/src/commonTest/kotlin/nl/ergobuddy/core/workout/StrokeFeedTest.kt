package nl.ergobuddy.core.workout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeFeedTest {
    private fun s(t: Long, count: Int, power: Double?, dist: Double? = null) = WorkoutSample(t, powerW = power, strokeCount = count, distanceM = dist)

    @Test fun aMachineWithPowerFromTheFirstStrokeIsAsBefore() {
        val feed = StrokeFeed()
        assertTrue(feed.onSample(s(0, 5, 150.0)).strokes.isEmpty(), "the first counter is the base")
        val one = feed.onSample(s(2500, 6, 180.0))
        assertEquals(listOf(180), one.strokes.map { it.watts })
        assertTrue(one.strokes.none { it.estimated })
        assertTrue(one.corrections.isEmpty())
        // two strokes in a packet: the mean of the power before and after, as it was
        val two = feed.onSample(s(7500, 8, 200.0))
        assertEquals(listOf(190, 190), two.strokes.map { it.watts })
        // a counter that goes back starts over without a credit
        assertTrue(feed.onSample(s(10_000, 0, 200.0)).strokes.isEmpty())
        assertEquals(listOf(210), feed.onSample(s(12_500, 1, 210.0)).strokes.map { it.watts })
    }

    @Test fun aMachineThatNeverHasAPowerFieldCreditsNothingAsBefore() {
        val feed = StrokeFeed()
        feed.onSample(s(0, 0, null, 0.0))
        val step = feed.onSample(s(2500, 1, null, 9.0))
        assertEquals(listOf<Int?>(null), step.strokes.map { it.watts })
        assertNull(feed.heldPower(s(2500, 1, null, 9.0)))
    }

    @Test fun aStrokeWithZeroWattsIsUnknownGetsAnEstimateAndIsCorrectedOnceByTheFirstRealPower() {
        val feed = StrokeFeed()
        feed.onSample(s(0, 0, 0.0, 0.0))
        feed.onSample(s(1000, 0, 0.0, 0.0))
        // stroke 1: counted, no distance yet: nothing to estimate from
        val first = feed.onSample(s(2000, 1, 0.0, 0.0))
        assertEquals(listOf<Int?>(null), first.strokes.map { it.watts })
        assertTrue(first.strokes.single().estimated)
        assertTrue(feed.unknown)
        // the distance grows in the next packet: the estimate for stroke 1 is there
        val next = feed.onSample(s(3000, 1, 0.0, 4.0))
        assertEquals(1, next.corrections.size)
        val estimate = next.corrections.single().watts
        assertTrue(estimate in 40..200, "estimate $estimate")
        assertTrue(!next.corrections.single().final)
        // stroke 2 gets an estimate at once
        val second = feed.onSample(s(4000, 2, 0.0, 8.0))
        assertTrue(second.strokes.single().watts!! > 0)
        // the first real power: both earlier strokes are corrected, to at most that power, once
        val real = feed.onSample(s(6000, 3, 116.0, 14.0))
        assertEquals(listOf(116), real.strokes.map { it.watts })
        assertEquals(2, real.corrections.size)
        assertTrue(real.corrections.all { it.final && it.watts <= 116 })
        assertTrue(!feed.unknown)
        // nothing is corrected again
        assertTrue(feed.onSample(s(8000, 4, 259.0, 21.0)).corrections.isEmpty())
    }

    @Test fun anEstimateIsNeverHigherThanTheFirstRealPowerAndKeepsToItWhenLower() {
        val feed = StrokeFeed()
        feed.onSample(s(0, 0, 0.0, 0.0))
        feed.onSample(s(1000, 1, 0.0, 0.0))
        // a very fast machine distance: a high estimate
        val e = feed.onSample(s(2000, 1, 0.0, 12.0)).corrections.single().watts
        val real = feed.onSample(s(3000, 2, 90.0, 20.0))
        assertTrue(e > 90, "the estimate was higher ($e)")
        assertEquals(90, real.corrections.single().watts)
    }

    @Test fun theHeldPowerForTheMetresIsTheEstimateOnlyWhileTheRowerRows() {
        val feed = StrokeFeed()
        feed.onSample(s(0, 0, 0.0, 0.0))
        feed.onSample(s(1000, 1, 0.0, 0.0))
        val moving = s(2000, 1, 0.0, 4.0)
        feed.onSample(moving)
        assertTrue(feed.heldPower(moving)!! > 20.0)
        // no stroke for longer than the stale time: the rower has stopped, 0 stays 0
        val later = s(12_000, 1, 0.0, 4.0)
        feed.onSample(later)
        assertEquals(0.0, feed.heldPower(later))
        // a real power is always itself
        val real = s(13_000, 2, 150.0, 10.0)
        feed.onSample(real)
        assertEquals(150.0, feed.heldPower(real))
    }

    @Test fun aRestOfTheMachineStartsTheUnknownStrokesAgain() {
        val feed = StrokeFeed()
        feed.onSample(s(0, 0, 0.0, 0.0))
        feed.onSample(s(1000, 1, 0.0, 0.0))
        feed.onSample(s(2000, 1, 0.0, 4.0))
        feed.onSample(s(4000, 2, 150.0, 9.0)) // real power: known
        assertTrue(!feed.unknown)
        // after a rest the machine says 0 again with the next stroke
        feed.onSample(s(30_000, 2, 0.0, 9.0))
        val again = feed.onSample(s(31_000, 3, 0.0, 9.0))
        assertTrue(again.strokes.single().estimated)
        assertTrue(feed.unknown)
        // the distance grows: the estimate comes, and the real power corrects it
        assertEquals(1, feed.onSample(s(32_000, 3, 0.0, 13.0)).corrections.size)
        assertEquals(1, feed.onSample(s(34_000, 4, 130.0, 19.0)).corrections.size)
    }
}
