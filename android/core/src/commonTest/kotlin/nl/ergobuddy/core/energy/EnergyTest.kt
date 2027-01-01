package nl.ergobuddy.core.energy

import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnergyTest {
    private fun p(t: Int, w: Int?) = SamplePoint(t, w, null, null, null)
    private fun series(w: Int?, seconds: Int) = List(seconds) { p(it, w) }
    private fun block(i: Int, kind: BlockKind, sec: Int, w: Int?) = BlockRecord(i, "b$i", kind, "", sec, null, w, null)

    @Test
    fun `a steady series gives power times seconds over 3600`() {
        // 200 W for 480 s = 96000 Ws = 26.67 Wh
        assertEquals(480 * 200 / 3600.0, Energy.fromSamples(series(200, 480))!!, 1e-12)
    }

    @Test
    fun `a point holds until the next one and at most the hold rule`() {
        // 100 W at t=0 holds 5 s (the gap is 60 s), 100 W at t=60 holds 1 s (the last point)
        assertEquals(100 * 6 / 3600.0, Energy.fromSamples(listOf(p(0, 100), p(60, 100)))!!, 1e-12)
        // a gap of 3 s holds 3 s
        assertEquals(100 * 4 / 3600.0, Energy.fromSamples(listOf(p(0, 100), p(3, 100)))!!, 1e-12)
    }

    @Test
    fun `the clock that stands still adds no time`() {
        assertEquals(100 * 1 / 3600.0, Energy.fromSamples(listOf(p(5, 100), p(5, 100)))!!, 1e-12) // the first holds 0 s, the last 1 s
    }

    @Test
    fun `a point without power adds nothing but the others count`() {
        assertEquals(100 * 2 / 3600.0, Energy.fromSamples(listOf(p(0, 100), p(1, null), p(2, 100), p(3, null)))!!, 1e-12)
    }

    @Test
    fun `a series without any power is null`() {
        assertNull(Energy.fromSamples(listOf(p(0, null), p(1, null))))
        assertNull(Energy.fromSamples(emptyList()))
    }

    @Test
    fun `a series of zero watts is zero energy and not null`() {
        assertEquals(0.0, Energy.fromSamples(series(0, 10)))
    }

    @Test
    fun `the control values from the spec`() {
        // 2 km in 8:00 is 202.5 W: 27.0 Wh, and the empty eight up the Domtoren is nearly one
        assertNull(Energy.fromAverage(null, 480))
        val exact = 202.5 * 480 / 3600.0
        assertEquals(27.0, exact, 1e-9)
        assertEquals(WordedAmount(AmountPrefix.ALMOST, "1", false), EnergyComparisons.word(EnergyComparisons.amount(exact, EnergyComparisons.byId("acht_leeg_dom")!!)))
        // 10 km in 43:20 is 159.3 W: 115.1 Wh, and tea is 4 cups
        val tea = 159.3 * 2600 / 3600.0
        assertEquals(115.05, tea, 0.05)
        assertEquals(WordedAmount(AmountPrefix.NONE, "4", true), EnergyComparisons.word(EnergyComparisons.amount(115.1, EnergyComparisons.byId("thee")!!)))
    }

    @Test
    fun `an interval with rest counts what was rowed also in the rest`() {
        // 60 s at 300 W, 60 s of rest standing still (no power), 60 s at 300 W: the rest adds nothing
        val still = series(300, 60) + List(60) { p(60 + it, null) } + List(60) { p(120 + it, 300) }
        assertEquals(300 * 120 / 3600.0, Energy.fromSamples(still)!!, 1e-12)
        // the rest rowed lightly at 50 W adds its own power only
        val light = series(300, 60) + List(60) { p(60 + it, 50) } + List(60) { p(120 + it, 300) }
        assertEquals((300 * 120 + 50 * 60) / 3600.0, Energy.fromSamples(light)!!, 1e-12)
    }

    @Test
    fun `with a series the session average is not used`() {
        // 30 s at 300 W, then 90 s without power: average x total time (150 W x 120 s) would be twice as much
        val r = record(series(300, 30) + List(90) { p(30 + it, null) }, avg = 150, duration = 120)
        assertEquals(300 * 30 / 3600.0, Energy.of(r)!!, 1e-12)
    }

    @Test
    fun `without a usable series the blocks count then the session average`() {
        val blocks = listOf(block(0, BlockKind.WARMUP, 100, 100), block(1, BlockKind.REST, 60, null), block(2, BlockKind.INTERVAL, 100, 200))
        assertEquals((100 * 100 + 200 * 100) / 3600.0, Energy.of(emptyList(), blocks, 150, 260)!!, 1e-12)
        assertEquals(150 * 260 / 3600.0, Energy.of(emptyList(), emptyList(), 150, 260)!!, 1e-12)
        assertEquals(150 * 260 / 3600.0, Energy.of(listOf(p(0, null)), listOf(block(0, BlockKind.REST, 60, null)), 150, 260)!!, 1e-12)
    }

    @Test
    fun `no power at all is null`() {
        assertNull(Energy.of(emptyList(), emptyList(), null, 600))
    }

    @Test
    fun `the result is a pure function of the series`() {
        val a = List(500) { p(it, 100 + it % 37) }
        assertEquals(Energy.fromSamples(a), Energy.fromSamples(a.toList()))
    }

    private fun record(samples: List<SamplePoint>, avg: Int?, duration: Int) = SessionRecord(
        "x", "x", 0L, duration, null, avg, null, null, null, null, null, false, true, null, emptyList(), samples,
    )

    @Test
    fun `the display is whole Wh below 1000 and kWh with a comma above`() {
        assertEquals("115 Wh", EnergyFormat.text(115.1).toString())
        assertEquals("27 Wh", EnergyFormat.text(27.0).toString())
        assertEquals("999 Wh", EnergyFormat.text(999.4).toString())
        assertEquals("1,0 kWh", EnergyFormat.text(999.6).toString())
        assertEquals("1,0 kWh", EnergyFormat.text(1000.0).toString())
        assertEquals("6,9 kWh", EnergyFormat.text(6900.0).toString())
        assertEquals("6,9 kWh", EnergyFormat.text(6949.0).toString())
        assertEquals("7,0 kWh", EnergyFormat.text(6950.0).toString())
        assertEquals("12,3 kWh", EnergyFormat.text(12_340.0).toString())
        assertEquals("1 Wh", EnergyFormat.text(0.5).toString())
    }

    @Test
    fun `nothing that rounds to zero is shown`() {
        assertNull(EnergyFormat.text(0.0))
        assertNull(EnergyFormat.text(0.49))
    }

    @Test
    fun `the unrounded value is kept`() {
        assertTrue(Energy.fromSamples(series(101, 7))!! != 0.0)
        assertNotNull(Energy.fromSamples(series(1, 1)))
    }
}
