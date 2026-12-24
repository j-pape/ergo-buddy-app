package nl.ergobuddy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.blockIntensity
import nl.ergobuddy.core.profile.PowerZones
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.ui.theme.Palette

private val warmColor = Color(0xFFABDCC4)

/** One bar of the block profile: width follows the duration, height the intensity (0..1 of the highest block). */
data class ChartBar(val durationSec: Int, val height: Float, val color: Color)

/** Bars for a resolved workout: warm-up and cool-down light green, work dark green (orange from zone 5), rests small and lavender. */
fun blockBars(blocks: List<Block>, ftpW: Int): List<ChartBar> {
    val zones = PowerZones(ftpW)
    val intensities = blocks.map { if (it.kind == BlockKind.REST) 0.0 else blockIntensity(it) }
    val max = intensities.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    return blocks.mapIndexed { i, b ->
        when (b.kind) {
            BlockKind.REST -> ChartBar(b.durationSec, 0.16f, Palette.tlDone)
            BlockKind.WARMUP, BlockKind.COOLDOWN -> ChartBar(b.durationSec, (0.28 + 0.5 * intensities[i] / max).toFloat().coerceAtMost(0.7f), warmColor)
            // a stroke rate target says nothing about power: never the "hard" colour
            else -> ChartBar(b.durationSec, (0.35 + 0.65 * intensities[i] / max).toFloat(), if (b.target !is Target.StrokeRate && zones.zoneOf(intensities[i]) >= 5) Palette.zones[3] else Palette.good)
        }
    }
}

/** The small block profile of a workout card. */
@Composable
fun BlockChart(bars: List<ChartBar>, modifier: Modifier = Modifier, height: Dp = 44.dp, onDark: Boolean = false) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val gap = minOf(3.dp.toPx(), size.width * .2f / bars.size.coerceAtLeast(1))
        val total = bars.sumOf { it.durationSec }.toFloat().coerceAtLeast(1f)
        val usable = size.width - gap * (bars.size - 1)
        var x = 0f
        for (b in bars) {
            val w = (usable * b.durationSec / total).coerceAtLeast(minOf(3.dp.toPx(), usable / bars.size))
            val h = size.height * b.height
            val c = if (onDark && b.color == Palette.tlDone) Color(0xFF5B5391) else b.color
            drawRoundRect(c, Offset(x, size.height - h), Size(w, h), CornerRadius(minOf(w, 14.dp.toPx()) / 2f, minOf(w, 14.dp.toPx()) / 2f))
            x += w + gap
        }
    }
}

/**
 * Power and heart rate over time with block shading and the power target bands (result screen). Power uses the left axis [yMin]..[yMax] W;
 * heart rate is drawn on its own 40..200 bpm scale inside the same area (like the design). [blockEnds] are cumulative block ends in seconds.
 */
@Composable
fun SessionChart(
    samples: List<SamplePoint>,
    totalSec: Int,
    blockEnds: List<Int>,
    bands: List<IntRange?>,
    modifier: Modifier = Modifier,
    yMin: Int = 50,
    yMax: Int = 300,
    height: Dp = 210.dp,
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        val total = totalSec.coerceAtLeast(1).toFloat()
        fun x(t: Int) = w * t / total
        fun yP(p: Int) = h * (1f - (p - yMin).toFloat() / (yMax - yMin)).coerceIn(0f, 1f)
        fun yH(hr: Int) = h * (1f - (hr - 40f) / 160f).coerceIn(0f, 1f)
        var start = 0
        blockEnds.forEachIndexed { i, end ->
            if (i % 2 == 0) drawRect(Color(0xFFF3EBDC), Offset(x(start), 0f), Size(x(end) - x(start), h))
            bands.getOrNull(i)?.let { band -> drawRect(Color(0xFFB8E3CD), Offset(x(start), yP(band.last)), Size(x(end) - x(start), (yP(band.first) - yP(band.last)).coerceAtLeast(3.dp.toPx()))) }
            start = end
        }
        for (g in listOf(100, 200, 300).filter { it in yMin..yMax }) drawLine(Color(0xFFE6DCC6), Offset(0f, yP(g)), Offset(w, yP(g)), 1.dp.toPx())
        fun line(values: List<Pair<Int, Int?>>, y: (Int) -> Float, color: Color, width: Float) {
            val path = Path()
            var pen = false
            for ((t, v) in values) {
                if (v == null) { pen = false; continue }
                if (!pen) { path.moveTo(x(t), y(v)); pen = true } else path.lineTo(x(t), y(v))
            }
            drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(samples.map { it.tSec to it.heartRate }, ::yH, Palette.high, 2.dp.toPx())
        line(samples.map { it.tSec to it.powerW }, ::yP, Palette.ink, 2.dp.toPx())
    }
}
