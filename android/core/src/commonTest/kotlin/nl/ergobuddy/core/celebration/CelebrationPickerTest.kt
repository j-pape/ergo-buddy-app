package nl.ergobuddy.core.celebration

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CelebrationPickerTest {
    @Test
    fun `there are at least five celebrations`() {
        assertTrue(CelebrationKind.entries.size >= 5)
    }

    @Test
    fun `never the same celebration twice in a row`() {
        val picker = CelebrationPicker(Random(7))
        var prev: CelebrationKind? = null
        repeat(2_000) {
            val k = picker.next()
            assertTrue(k != prev, "repeated $k")
            prev = k
        }
    }

    @Test
    fun `all celebrations come up`() {
        val picker = CelebrationPicker(Random(3))
        val seen = HashSet<CelebrationKind>()
        repeat(500) { seen.add(picker.next()) }
        assertEquals(CelebrationKind.entries.toSet(), seen)
    }

    @Test
    fun `a given previous pick is respected`() {
        repeat(200) { seed ->
            val picker = CelebrationPicker(Random(seed), last = CelebrationKind.UNICORN)
            assertTrue(picker.next() != CelebrationKind.UNICORN)
        }
    }
}
