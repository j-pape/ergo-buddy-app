package nl.ergobuddy.ui.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The fixed QR code is read back the way a scanner reads it (version 2, byte mode) and must say the address. */
class AppQrTest {
    private val n = AppQr.SIZE
    private fun dark(x: Int, y: Int) = AppQr.dark(x, y)

    @Test fun isASquareOfTheRightSizeWithOnlyTwoKindsOfModule() {
        assertEquals(n, AppQr.modules.size)
        assertTrue(AppQr.modules.all { it.length == n && it.all { c -> c == '#' || c == '.' } })
    }

    @Test fun hasTheThreeFindersAndTheTimingLines() {
        val finder = listOf("#######", "#.....#", "#.###.#", "#.###.#", "#.###.#", "#.....#", "#######")
        for ((ox, oy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            for (y in 0 until 7) for (x in 0 until 7) assertEquals(finder[y][x] == '#', dark(ox + x, oy + y), "finder at $ox,$oy: $x,$y")
        }
        // the timing patterns alternate between the finders, starting dark
        for (i in 8 until n - 8) {
            assertEquals(i % 2 == 0, dark(i, 6), "row timing $i")
            assertEquals(i % 2 == 0, dark(6, i), "column timing $i")
        }
        assertTrue(dark(8, 4 * 2 + 9), "the always dark module")
    }

    @Test fun saysTheAddressAndNothingElse() {
        assertEquals(AppLink.URL, decode())
    }

    @Test fun theAddressIsTheOneOfThePageAndTheSharedTextHasNoGroupCode() {
        assertEquals("https://ergo-buddy.nl/app", AppLink.URL)
        assertTrue(AppLink.URL.endsWith(AppLink.SHOWN))
    }

    // ---- a small reader for exactly this kind of code (no error correction needed: the code is read as it is)

    private fun isFunction(x: Int, y: Int) =
        (x <= 8 && y <= 8) || (x >= n - 8 && y <= 8) || (x <= 8 && y >= n - 8) || x == 6 || y == 6 || (x in 16..20 && y in 16..20)

    private fun formatBits(): Int {
        var bits = 0
        fun add(x: Int, y: Int) { bits = (bits shl 1) or if (dark(x, y)) 1 else 0 }
        for (i in 0..5) add(i, 8)
        add(7, 8); add(8, 8); add(8, 7)
        for (j in 5 downTo 0) add(8, j)
        return bits xor 0x5412
    }

    private fun masked(mask: Int, i: Int, j: Int) = when (mask) {
        0 -> (i + j) % 2 == 0
        1 -> i % 2 == 0
        2 -> j % 3 == 0
        3 -> (i + j) % 3 == 0
        4 -> (i / 2 + j / 3) % 2 == 0
        5 -> (i * j) % 2 + (i * j) % 3 == 0
        6 -> ((i * j) % 2 + (i * j) % 3) % 2 == 0
        else -> ((i + j) % 2 + (i * j) % 3) % 2 == 0
    }

    private fun decode(): String {
        val format = formatBits() shr 10
        assertEquals(0, format shr 3, "error correction M")
        val mask = format and 7
        val bits = ArrayList<Int>()
        var x = n - 1
        var up = true
        while (x > 0) {
            if (x == 6) x--
            val ys = if (up) (n - 1 downTo 0) else (0 until n)
            for (y in ys) for (dx in 0..1) {
                val cx = x - dx
                if (isFunction(cx, y)) continue
                bits += (if (dark(cx, y)) 1 else 0) xor (if (masked(mask, y, cx)) 1 else 0)
            }
            up = !up
            x -= 2
        }
        // version 2, M: 28 data codewords, one block
        val data = bits.take(28 * 8)
        fun take(from: Int, count: Int) = data.subList(from, from + count).fold(0) { a, b -> a * 2 + b }
        assertEquals(0b0100, take(0, 4), "byte mode")
        val length = take(4, 8)
        return buildString { for (k in 0 until length) append(take(12 + k * 8, 8).toChar()) }
    }
}
