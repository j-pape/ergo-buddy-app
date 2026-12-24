package nl.ergobuddy.share

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.unit.Density
import nl.ergobuddy.ImageSharing
import nl.ergobuddy.PngImage
import nl.ergobuddy.SaveOutcome
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.ui.settle
import nl.ergobuddy.ui.share.ShareFonts
import nl.ergobuddy.ui.share.ShareLabels
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.ubuntu
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.math.sin

/** Encodes with Skia (the desktop stand-in of Bitmap.compress) and records what the UI asks the platform to do. */
class FakeImageSharing : ImageSharing {
    val saved = ArrayList<List<PngImage>>()
    val shared = ArrayList<List<PngImage>>()
    var saveOutcome: SaveOutcome = SaveOutcome.Saved(2, "Pictures/Ergo-Buddy")
    /** When set, saving waits until it is completed (to tap twice while an action is busy). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override fun encodePng(image: ImageBitmap): ByteArray = Image.makeFromBitmap(image.asSkiaBitmap()).use { it.encodeToData(EncodedImageFormat.PNG)!!.bytes }
    override suspend fun saveToGallery(images: List<PngImage>): SaveOutcome { saved += images; gate?.await(); return saveOutcome }
    override suspend fun share(images: List<PngImage>): Boolean { shared += images; return true }
}

val testLabels = ShareLabels(
    site = "ergo-buddy.nl", time = "Tijd", avgPower = "Gem. vermogen", inTarget = "In je doel", distance = "Afstand", avgSplit = "Gem. split",
    strokeRate = "Slagen per minuut", avgHeartRate = "Gem. hartslag", timeInTarget = "Tijd in je doel", legendPower = "Vermogen (W)", legendTarget = "Doel",
    legendHeartRate = "Hartslag (bpm)", minutes = "min", seconds = "sec", perMinute = "/min", noSamples = "Geen metingen bewaard",
)

/** The app's Ubuntu font as the composition delivers it, loaded (the resources arrive asynchronously, so a few frames are drawn first). */
@OptIn(ExperimentalComposeUiApi::class)
fun loadFonts(): ShareFonts {
    var fonts by mutableStateOf<ShareFonts?>(null)
    val scene = ImageComposeScene(100, 100, Density(1f)) {
        ErgoTheme(1f) { fonts = ShareFonts(LocalFontFamilyResolver.current, ubuntu()) }
    }
    try { scene.settle(steps = 6) } finally { scene.close() }
    return fonts!!
}

fun pixels(image: ImageBitmap): IntArray = IntArray(image.width * image.height).also { image.readPixels(it) }

private fun block(i: Int, name: String, kind: BlockKind, target: String, sec: Int, pct: Int?, w: Int, hr: Int?) = BlockRecord(i, name, kind, target, sec, pct, w, hr)

/** A power series with some wobble for [plan] = (seconds, watts) per block, heart rate following slowly; every [gapEvery]th second has no value (a pause). */
fun series(plan: List<Pair<Int, Int>>, hr: Boolean, gaps: IntRange? = null): List<SamplePoint> {
    val out = ArrayList<SamplePoint>()
    var t = 0
    var heart = 84.0
    var w = plan.first().second * 0.6
    for ((sec, target) in plan) repeat(sec) {
        t++
        w += (target + 7 * sin(t * 0.09) + 4 * sin(t * 0.31) - w) * 0.25
        heart += ((88 + (w - 60) * 0.42) - heart) * 0.02
        val inGap = gaps != null && t in gaps
        out += SamplePoint(t, if (inGap) null else w.toInt(), if (hr && !inGap) heart.toInt() else null, if (inGap) null else 19, null)
    }
    return out
}

/** Tuesday 22 December 2026, 10:00 UTC. */
val DAY = 1_797_933_600_000L

/** Duurtraining 3x10 as in the design: 47:00, 114 W, 78% on target, heart rate 115. */
fun duur(hr: Boolean = true, name: String = "Duurtraining 3×10"): SessionRecord {
    val plan = listOf(360 to 88, 600 to 130, 120 to 65, 600 to 133, 120 to 65, 600 to 128, 420 to 76)
    val targets = listOf("70–100 W", "110–150 W", "50–80 W", "110–150 W", "50–80 W", "110–150 W", "60–90 W")
    val names = listOf("Warming-up", "Duur", "Rust", "Duur", "Rust", "Duur", "Cooldown")
    val blocks = plan.mapIndexed { i, (sec, w) -> block(i, names[i], if (names[i] == "Rust") BlockKind.REST else BlockKind.INTERVAL, targets[i], sec, 80, w, if (hr) 110 else null) }
    return SessionRecord(
        "duur-3x10", name, DAY, 2820, 9466, 114, if (hr) 115 else null, 140, 19, 78, 200, false, true, null, blocks, series(plan, hr), RecordingSource(false, null, null, null),
    )
}

/** Many short blocks (Tabata): sprint 20 s on, 10 s off. */
fun hiit(): SessionRecord {
    val plan = ArrayList<Pair<Int, Int>>(); val blocks = ArrayList<BlockRecord>()
    plan += 360 to 80; blocks += block(0, "Warming-up", BlockKind.WARMUP, "60–100 W", 360, 90, 80, 100)
    repeat(8) { i -> plan += 20 to 228; blocks += block(blocks.size, "Sprint", BlockKind.INTERVAL, "200–260 W", 20, 70, 228, 150); if (i < 7) { plan += 10 to 60; blocks += block(blocks.size, "Rust", BlockKind.REST, "40–80 W", 10, null, 60, 130) } }
    plan += 240 to 62; blocks += block(blocks.size, "Rust", BlockKind.REST, "50–80 W", 240, null, 62, 120)
    return SessionRecord("tabata", "Tabata-roeien", DAY, plan.sumOf { it.first }, 5318, 131, 152, 134, 31, 71, 200, false, true, null, blocks, series(plan, true))
}

/** Free rowing without any target, no stroke rate and no heart rate, a very long name. */
fun free(name: String = "Zaterdagochtend lange duurtraining met extra warming-up en cooldown", seconds: Int = 1930): SessionRecord = SessionRecord(
    null, name, DAY - 3 * 86_400_000L, seconds, 6912, 98, null, 150, null, null, 200, false, true, null,
    listOf(block(0, "Vrij", BlockKind.INTERVAL, "", seconds, null, 98, null)), series(listOf(seconds to 100), false),
)
