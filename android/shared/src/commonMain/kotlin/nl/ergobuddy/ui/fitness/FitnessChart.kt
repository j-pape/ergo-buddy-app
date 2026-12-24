package nl.ergobuddy.ui.fitness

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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.fitness.FitnessConfig
import nl.ergobuddy.core.fitness.FitnessTrend
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.ceil
import kotlin.math.floor

private val monthNames = listOf(
    Res.string.ms_1, Res.string.ms_2, Res.string.ms_3, Res.string.ms_4, Res.string.ms_5, Res.string.ms_6,
    Res.string.ms_7, Res.string.ms_8, Res.string.ms_9, Res.string.ms_10, Res.string.ms_11, Res.string.ms_12,
)

private const val DAY = FitnessConfig.DAY_MS
/** The axis shows at least this long, so that a few first dots are not spread over the whole width. */
private const val MIN_SPAN_DAYS = 56

/**
 * The trend of designs 19-21: one dot per measured training, the calm line per unbroken stretch, the gaps shaded, and the two averages of the
 * comparison as dashed lines. One series, so no legend for the dots.
 */
@Composable
internal fun FitnessChart(trend: FitnessTrend, nowMs: Long, utcOffsetMinutes: Int, height: Dp, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = LocalFont.current, fontSize = 12.sp, color = Palette.mute)
    val months = monthNames.map { stringResource(it) }
    val gapLabel = stringResource(Res.string.fit_chart_gap)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val points = trend.points
        if (points.isEmpty()) return@Canvas
        val first = points.first().timeMs - 3 * DAY
        val last = maxOf(nowMs, points.last().timeMs, first + MIN_SPAN_DAYS * DAY) + DAY
        val values = points.map { it.watts } + listOfNotNull(trend.baselineW, trend.recentW)
        var low = floor((values.min() - 4) / 10) * 10
        var high = ceil((values.max() + 4) / 10) * 10
        if (high - low < 20) {
            low -= 10
            high += 10
        }
        val left = 34.dp.toPx()
        val right = size.width - 6.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 20.dp.toPx()
        fun x(t: Long) = left + (t - first).toFloat() / (last - first) * (right - left)
        fun y(w: Double) = bottom - ((w - low) / (high - low)).toFloat() * (bottom - top)
        fun text(value: String, at: Offset, color: Color = Palette.mute) {
            val layout = measurer.measure(value, style.copy(color = color))
            drawText(layout, topLeft = Offset(at.x.coerceIn(0f, size.width - layout.size.width), at.y))
        }

        // thin grid with watt values
        val step = if (high - low > 60) 20 else 10
        var grid = low
        while (grid <= high) {
            drawLine(Color.Black.copy(alpha = 0.08f), Offset(left, y(grid)), Offset(right, y(grid)), 1.dp.toPx())
            text(grid.toInt().toString(), Offset(2.dp.toPx(), y(grid) - 8.dp.toPx()))
            grid += step
        }
        // long silences are shaded, the line does not cross them
        points.zipWithNext().filter { (a, b) -> b.timeMs - a.timeMs > FitnessConfig.TREND_GAP_DAYS * DAY }.forEach { (a, b) ->
            val from = x(a.timeMs) + 8.dp.toPx()
            val to = x(b.timeMs) - 8.dp.toPx()
            if (to > from) {
                drawRoundRect(Palette.tlTodo.copy(alpha = 0.45f), Offset(from, top), Size(to - from, bottom - top), CornerRadius(8.dp.toPx()))
                val layout = measurer.measure(gapLabel, style)
                if (layout.size.width < to - from) drawText(layout, topLeft = Offset((from + to - layout.size.width) / 2, top + 4.dp.toPx()))
            }
        }
        // month names: the first month at the left, the others on their first day
        var day = first
        var month = civilDateOf(day, utcOffsetMinutes).month
        text(months[month - 1], Offset(left, bottom + 3.dp.toPx()))
        var labelEnd = left + 32.dp.toPx()
        while (day <= last) {
            val date = civilDateOf(day, utcOffsetMinutes)
            if (date.month != month) {
                month = date.month
                val at = x(day)
                if (at > labelEnd && at < right - 20.dp.toPx()) {
                    text(months[month - 1], Offset(at, bottom + 3.dp.toPx()))
                    labelEnd = at + 32.dp.toPx()
                }
            }
            day += DAY
        }
        // the averages of the comparison
        val dashed = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        val baseline = trend.baselineW
        val recent = trend.recentW
        if (baseline != null && recent != null) {
            val sorted = points.takeLast(FitnessConfig.RECENT_COUNT)
            drawLine(Palette.mute, Offset(left, y(baseline)), Offset(x(points[minOf(points.lastIndex, FitnessConfig.BASELINE_COUNT - 1)].timeMs), y(baseline)), 2.dp.toPx(), pathEffect = dashed)
            drawLine(Palette.good, Offset(x(sorted.first().timeMs), y(recent)), Offset(x(sorted.last().timeMs), y(recent)), 2.dp.toPx(), pathEffect = dashed)
        }
        for (stretch in trend.line) {
            val path = Path()
            stretch.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.timeMs), y(p.watts)) else path.lineTo(x(p.timeMs), y(p.watts)) }
            drawPath(path, Palette.ink.copy(alpha = 0.85f), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (p in points) {
            val at = Offset(x(p.timeMs), y(p.watts))
            drawCircle(Color.White, 6.dp.toPx(), at)
            drawCircle(Palette.good, 4.5.dp.toPx(), at)
        }
    }
}
