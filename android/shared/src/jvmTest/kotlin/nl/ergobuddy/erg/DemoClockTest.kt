package nl.ergobuddy.erg

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.AbstractLongTimeSource
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class DemoClockTest {
    /** Simulated time of the last sample after [ms] of test time, with a real time that runs [latePerCent] faster: every timer comes that much late. */
    private fun simulatedAfter(ms: Long, latePerCent: Int, follows: Boolean): Long {
        var last = 0L
        runTest {
            val real: TimeSource? = if (!follows) null else object : AbstractLongTimeSource(DurationUnit.MICROSECONDS) {
                override fun read() = currentTime * 10 * (100 + latePerCent)
            }
            val demo = DemoErgometerSource(backgroundScope, realTime = real)
            backgroundScope.launch { demo.events.collect { if (it is ErgEvent.Sample) last = it.sample.phoneNanos / 1_000_000 } }
            demo.connect()
            advanceTimeBy(ms)
        }
        return last
    }

    @Test fun lateTimersDoNotAddUp() {
        // 60 steps of a second, each a tenth late: the real time of the last one is 66 s
        val sim = simulatedAfter(60_301, latePerCent = 10, follows = true)
        assertTrue(sim in 65_800..66_100, "$sim")
    }

    @Test fun withoutARealTimeEveryStepIsASecond() {
        val sim = simulatedAfter(60_301, latePerCent = 10, follows = false)
        assertTrue(sim in 59_900..60_000, "$sim")
    }
}
