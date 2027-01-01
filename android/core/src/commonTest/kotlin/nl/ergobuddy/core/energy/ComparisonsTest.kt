package nl.ergobuddy.core.energy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComparisonsTest {
    private fun word(amount: Double) = EnergyComparisons.word(amount)
    private fun w(prefix: AmountPrefix, n: String, plural: Boolean) = WordedAmount(prefix, n, plural)
    private val first: (Int) -> Int = { 0 }
    private val last: (Int) -> Int = { it - 1 }

    @Test
    fun `the table has the twelve comparisons with unique ids`() {
        assertEquals(12, EnergyComparisons.all.size)
        assertEquals(12, EnergyComparisons.all.map { it.id }.toSet().size)
        assertEquals(28, EnergyComparisons.byId("thee")!!.whPerUnit)
        assertEquals(7000, EnergyComparisons.byId("huishouden_dag")!!.whPerUnit)
        assertEquals(listOf(8, 10, 15, 28, 65, 100, 170, 260, 400, 600, 800, 7000), EnergyComparisons.all.map { it.whPerUnit })
        assertNull(EnergyComparisons.byId("everest"), "removed ids are simply unknown")
        assertNull(EnergyComparisons.byId(null))
    }

    @Test
    fun `below one is nearly one`() {
        assertEquals(w(AmountPrefix.ALMOST, "1", false), word(0.9))
        assertEquals(w(AmountPrefix.ALMOST, "1", false), word(0.999))
    }

    @Test
    fun `one to ten by the decimal`() {
        assertEquals(w(AmountPrefix.NONE, "4", true), word(4.0))
        assertEquals(w(AmountPrefix.NONE, "4", true), word(4.14))
        assertEquals(w(AmountPrefix.MORE_THAN, "4", true), word(4.15))
        assertEquals(w(AmountPrefix.MORE_THAN, "4", true), word(4.39))
        assertEquals(w(AmountPrefix.ABOUT, "4,5", true), word(4.4))
        assertEquals(w(AmountPrefix.ABOUT, "4,5", true), word(4.74))
        assertEquals(w(AmountPrefix.ALMOST, "5", true), word(4.75))
        assertEquals(w(AmountPrefix.ALMOST, "5", true), word(4.99))
    }

    @Test
    fun `singular below two and plural otherwise`() {
        assertEquals(w(AmountPrefix.NONE, "1", false), word(1.0))
        assertEquals(w(AmountPrefix.MORE_THAN, "1", false), word(1.2))
        assertEquals(w(AmountPrefix.ABOUT, "1,5", false), word(1.5))
        assertEquals(w(AmountPrefix.ALMOST, "2", true), word(1.8))
        assertEquals(w(AmountPrefix.NONE, "2", true), word(2.0))
    }

    @Test
    fun `from ten whole numbers and nearly ten just below`() {
        assertEquals(w(AmountPrefix.ALMOST, "10", true), word(9.75))
        assertEquals(w(AmountPrefix.ALMOST, "10", true), word(9.99))
        assertEquals(w(AmountPrefix.NONE, "10", true), word(10.0))
        assertEquals(w(AmountPrefix.NONE, "10", true), word(10.4))
        assertEquals(w(AmountPrefix.NONE, "11", true), word(10.5))
        assertEquals(w(AmountPrefix.NONE, "50", true), word(49.6))
    }

    @Test
    fun `the limits survive binary rounding`() {
        // an amount that is exactly .15 .4 .75 in decimals but not in binary, made by a real division
        for ((decimal, expected) in listOf(0.15 to AmountPrefix.MORE_THAN, 0.4 to AmountPrefix.ABOUT, 0.75 to AmountPrefix.ALMOST)) {
            for (c in EnergyComparisons.all) for (n in 1..9) {
                val wh = (n + decimal) * c.whPerUnit
                val worded = word(EnergyComparisons.amount(wh, c))
                val nowhole = if (expected == AmountPrefix.ALMOST) (n + 1).toString() else if (expected == AmountPrefix.ABOUT) "$n,5" else n.toString()
                assertEquals(expected, worded.prefix, "n=$n c=${c.id}")
                assertEquals(nowhole, worded.number, "n=$n c=${c.id}")
            }
        }
        // 0.9 is the first amount that counts
        for (c in EnergyComparisons.all) assertTrue(c in EnergyComparisons.suitable(0.9 * c.whPerUnit), c.id)
        // 50 is the last
        for (c in EnergyComparisons.all) assertTrue(c in EnergyComparisons.suitable(50.0 * c.whPerUnit), c.id)
    }

    @Test
    fun `suitable is 0 point 9 to 50`() {
        assertNull(EnergyComparisons.choose(5.0, emptyList(), first))
        assertTrue(EnergyComparisons.suitable(5.0).isEmpty())
        assertTrue(EnergyComparisons.suitable(7.1).isEmpty())
        assertEquals(listOf("led_uur"), EnergyComparisons.suitable(7.2).map { it.id })
        assertEquals(listOf("led_uur"), EnergyComparisons.suitable(8.9).map { it.id })
        assertEquals(listOf("led_uur", "stofzuigen_min"), EnergyComparisons.suitable(9.0).map { it.id })
        assertTrue(EnergyComparisons.suitable(27.0).map { it.id }.containsAll(listOf("led_uur", "stofzuigen_min", "telefoon", "thee")))
        assertTrue("huishouden_dag" !in EnergyComparisons.suitable(27.0).map { it.id })
        assertTrue(EnergyComparisons.suitable(1_100_000.0).isEmpty())
    }

    @Test
    fun `the control values from the spec`() {
        assertEquals("6,9 kWh", EnergyFormat.text(6900.0).toString())
        // 2 km in 8:00 is 27.0 Wh: tea is nearly one cup
        assertEquals(w(AmountPrefix.ALMOST, "1", false), word(EnergyComparisons.amount(27.0, EnergyComparisons.byId("thee")!!)))
        // 6900 Wh: the dishwasher 8.625 times, a household nearly one day
        assertEquals(w(AmountPrefix.ABOUT, "8,5", true), word(EnergyComparisons.amount(6900.0, EnergyComparisons.byId("vaatwasser")!!)))
        assertEquals(w(AmountPrefix.ALMOST, "1", false), word(EnergyComparisons.amount(6900.0, EnergyComparisons.byId("huishouden_dag")!!)))
        // 10 km in 43:20 is 115.1 Wh: four cups of tea
        assertEquals(w(AmountPrefix.NONE, "4", true), word(EnergyComparisons.amount(115.1, EnergyComparisons.byId("thee")!!)))
        assertNull(EnergyFormat.text(0.3))
    }

    @Test
    fun `a preferred amount wins`() {
        // 115 Wh: led 14.4, vacuuming 11.5, phone 7.7 and tea 4.1 are preferred; toasties 1.77 and tv 1.15 are not
        val picked = (0 until 40).map { EnergyComparisons.choose(115.0, emptyList(), { n -> it % n })!!.id }.toSet()
        assertEquals(setOf("led_uur", "stofzuigen_min", "telefoon", "thee"), picked)
    }

    @Test
    fun `the last five shown are skipped`() {
        val recent = listOf("led_uur", "stofzuigen_min", "telefoon", "thee", "tosti")
        // only the tv is left
        for (i in 0 until 5) assertEquals("tv_uur", EnergyComparisons.choose(115.0, recent, { n -> i % n })!!.id)
        // the preferred ones are all recent: the rest (tosti and tv) is taken before a preferred one comes back
        val four = listOf("led_uur", "stofzuigen_min", "telefoon", "thee")
        for (i in 0 until 5) assertTrue(EnergyComparisons.choose(115.0, four, { n -> i % n })!!.id in setOf("tosti", "tv_uur"))
    }

    @Test
    fun `when nothing is left the one not shown for longest`() {
        // 9 Wh: only led_uur and stofzuigen_min are suitable, and both were shown lately
        assertEquals(listOf("led_uur", "stofzuigen_min"), EnergyComparisons.suitable(9.0).map { it.id })
        assertEquals("stofzuigen_min", EnergyComparisons.choose(9.0, listOf("led_uur", "stofzuigen_min"), first)!!.id) // shown longer ago
        assertEquals("led_uur", EnergyComparisons.choose(9.0, listOf("stofzuigen_min", "led_uur"), first)!!.id)
        // a longer list: the older position wins
        assertEquals("led_uur", EnergyComparisons.choose(9.0, listOf("a", "b", "c", "stofzuigen_min", "d", "led_uur"), first)!!.id)
    }

    @Test
    fun `one that was not shown is taken first`() {
        assertEquals("led_uur", EnergyComparisons.choose(9.0, listOf("stofzuigen_min"), first)!!.id)
    }

    @Test
    fun `another never returns the current one and hides when there is no other`() {
        val next = EnergyComparisons.another(115.0, "thee", emptyList(), emptyList(), first)!!
        assertNotEquals("thee", next.id)
        // one suitable only
        assertNull(EnergyComparisons.another(340_000.0, "huishouden_dag", emptyList(), emptyList(), first))
        assertNull(EnergyComparisons.another(5.0, null, emptyList(), emptyList(), first))
        // pressing on goes through the others
        val shown = mutableListOf("thee") // newest first
        repeat(8) {
            val n = EnergyComparisons.another(115.0, shown.first(), shown.drop(1), emptyList(), last)!!
            assertNotEquals(shown.first(), n.id)
            shown.add(0, n.id)
        }
        assertTrue(shown.toSet().size >= 6)
    }

    @Test
    fun `a period comparison is stable and changes only when it no longer fits`() {
        val key = PeriodId(PeriodType.SEASON, nl.ergobuddy.core.profile.CivilDate(2026, 9, 1, 0)).key
        val a = EnergyComparisons.forPeriod(6900.0, key)!!
        repeat(5) { assertEquals(a.id, EnergyComparisons.forPeriod(6900.0, key)!!.id) }
        // a slightly larger total keeps it while it still is a preferred amount
        val amount = EnergyComparisons.amount(6900.0, a)
        assertTrue(amount in 2.0..20.0)
        val bigger = 6900.0 + a.whPerUnit * 0.5
        if (EnergyComparisons.amount(bigger, a) <= 20.0) assertEquals(a.id, EnergyComparisons.forPeriod(bigger, key)!!.id)
        // another period may differ (deterministic from the key)
        val other = PeriodId(PeriodType.SEASON, nl.ergobuddy.core.profile.CivilDate(2025, 9, 1, 0)).key
        assertEquals(EnergyComparisons.forPeriod(6900.0, other)!!.id, EnergyComparisons.forPeriod(6900.0, other)!!.id)
        assertNull(EnergyComparisons.forPeriod(5.0, key))
    }

    @Test
    fun `the hash and the seeded pick are the same everywhere`() {
        assertEquals(0xE40C292C.toInt(), fnv1a("a"))
        val x = SeededPick(7); val y = SeededPick(7)
        repeat(20) { assertEquals(x.next(13), y.next(13)) }
    }
}
