package nl.ergobuddy.ui.share

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

/** Where somebody who does not have the app yet goes; the page recognises the phone and shows how to install. */
object AppLink {
    const val URL = "https://ergo-buddy.nl/app"

    /** The address as it is read aloud or typed: without the scheme. */
    const val SHOWN = "ergo-buddy.nl/app"
}

/**
 * The QR code of [AppLink.URL]: version 2, error correction M, mask chosen by the generator, 25 x 25 modules, `#` is a dark one. Made once with the
 * npm package `qrcode` (the same code as on the website); no code in the app makes or reads QR codes, and nothing here uses the network.
 * `AppQrTest` decodes it again and checks the address.
 */
object AppQr {
    val modules: List<String> = listOf(
        "#######..###.##.#.#######",
        "#.....#..#..#..#..#.....#",
        "#.###.#.####..###.#.###.#",
        "#.###.#.#..#.#.#..#.###.#",
        "#.###.#.###..#..#.#.###.#",
        "#.....#.#....###..#.....#",
        "#######.#.#.#.#.#.#######",
        "........#.#.#..##........",
        "#.#####..#.#.###..#####..",
        "#.#.....#..#.#..##.#...#.",
        "##.#..#.##..#####.##.#.##",
        "#...##..##..#..##..#....#",
        ".#.##.###...#######.#.###",
        "#..#.....##..#..#..#.#.#.",
        "#..##.#....##.##.#####.##",
        "#...#..#####.....#.##...#",
        "#..######..###.######.#..",
        "........###.##.##...##...",
        "#######.....###.#.#.#.###",
        "#.....#.##..#.#.#...##.##",
        "#.###.#.###..########.#..",
        "#.###.#.####.....##.#####",
        "#.###.#.###.#...#....##.#",
        "#.....#..#..#.####.###..#",
        "#######.##...###.#.######",
    )

    const val SIZE = 25

    /** The white border around the modules that a scanner needs, in modules. */
    const val QUIET_ZONE = 4

    fun dark(x: Int, y: Int): Boolean = modules[y][x] == '#'
}

/**
 * The code, dark on light with its quiet zone, in fixed colours: it does not follow the theme or a dimmed screen, because scanners want contrast.
 * Every module is drawn on whole pixels, so that nothing blurs.
 */
@Composable
fun QrCode(size: Dp, modifier: Modifier = Modifier, description: String = "") {
    val cells = AppQr.SIZE + 2 * AppQr.QUIET_ZONE
    Canvas(
        modifier.size(size).aspectRatio(1f).background(Color.White).semantics { contentDescription = description },
    ) {
        val cell = this.size.width / cells
        fun edge(i: Int) = (i * cell).roundToInt().toFloat()
        for (y in 0 until AppQr.SIZE) for (x in 0 until AppQr.SIZE) {
            if (!AppQr.dark(x, y)) continue
            val left = edge(x + AppQr.QUIET_ZONE)
            val top = edge(y + AppQr.QUIET_ZONE)
            drawRect(Color.Black, Offset(left, top), Size(edge(x + AppQr.QUIET_ZONE + 1) - left, edge(y + AppQr.QUIET_ZONE + 1) - top))
        }
    }
}
