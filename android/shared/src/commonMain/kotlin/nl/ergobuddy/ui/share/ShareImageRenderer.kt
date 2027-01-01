package nl.ergobuddy.ui.share

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.present.formatClock
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The font the images are drawn with, taken from the composition (the app's Ubuntu) together with the resolver that loads it. */
class ShareFonts(val resolver: FontFamily.Resolver, val family: FontFamily)

/**
 * Draws the two share images, 1080 x 1350 px each, on an off-screen bitmap. Everything is in pixels of that bitmap: the density, the font scale, the
 * theme and the orientation of the phone play no part, so the pictures are the same on every phone.
 * Safe to call from a background thread (one [TextMeasurer] per call).
 */
object ShareImageRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    private val INK = Color(0xFF1F1B3A)
    private val MUTE = Color(0xFF5F5A7E)
    private val BG = Color(0xFFFFF1DE)
    private val GOOD = Color(0xFF11A05A)
    private val HEART = Color(0xFFD6336C)
    private val LIGHT_ON_DARK = Color(0xFFD9D3EE)
    private val BAR_BACK = Color(0xFFE9E1CF)
    private val SHADE_A = Color(0xFFF1E8D6)
    private val SHADE_B = Color(0xFFFAF4E8)
    private val BAND = Color(0x4D11A05A)
    private val GRID = Color(0x1F1F1B3A)
    private val LOGO_BORDER = Color(0xFFE3D6BD)

    private val density = Density(1f, 1f)

    /** The picture with the chart. [heartRate] adds the heart-rate line with its own axis and legend (only when the session has heart rate). */
    fun renderChart(data: ShareImageData, labels: ShareLabels, fonts: ShareFonts, heartRate: Boolean): ImageBitmap =
        draw(fonts) { c -> chartImage(c, if (heartRate) data else data.withoutHeartRate(), labels, heartRate && data.hasHeartRate) }

    /** The picture with the figures as tiles. */
    fun renderTotals(data: ShareImageData, labels: ShareLabels, fonts: ShareFonts, heartRate: Boolean): ImageBitmap =
        draw(fonts) { c -> totalsImage(c, if (heartRate) data else data.withoutHeartRate(), labels) }

    // ---------------------------------------------------------------- plumbing

    private class Ctx(val scope: DrawScope, val measurer: TextMeasurer, val family: FontFamily)

    private fun draw(fonts: ShareFonts, body: (Ctx) -> Unit): ImageBitmap {
        val bitmap = ImageBitmap(WIDTH, HEIGHT)
        val measurer = TextMeasurer(fonts.resolver, density, LayoutDirection.Ltr, 32)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
            drawRect(BG)
            body(Ctx(this, measurer, fonts.family))
        }
        return bitmap
    }

    private fun style(c: Ctx, size: Float, weight: FontWeight, color: Color, letterSpacing: Float = 0f, lineHeight: Float = size * 1.2f) = TextStyle(
        fontFamily = c.family, fontSize = size.sp, fontWeight = weight, color = color, letterSpacing = letterSpacing.sp, lineHeight = lineHeight.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    private fun measure(c: Ctx, text: String, st: TextStyle, maxWidth: Float = 100_000f, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip): TextLayoutResult =
        c.measurer.measure(text, st, overflow, softWrap = maxLines > 1 || maxWidth < 100_000f, maxLines = maxLines, constraints = Constraints(maxWidth = ceil(maxWidth).toInt().coerceAtLeast(1)))

    private fun put(c: Ctx, layout: TextLayoutResult, x: Float, y: Float) = c.scope.drawText(layout, topLeft = Offset(x, y))

    /** One line of text at [x] (left edge) / [right] (right edge) and top [y]; returns the layout for its measures. */
    private fun line(c: Ctx, text: String, x: Float, y: Float, size: Float, weight: FontWeight, color: Color, ls: Float = 0f, right: Boolean = false, lineHeight: Float = size * 1.2f): TextLayoutResult {
        val l = measure(c, text, style(c, size, weight, color, ls, lineHeight))
        put(c, l, if (right) x - l.size.width else x, y)
        return l
    }

    private fun roundRect(c: Ctx, x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) =
        c.scope.drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r, r))

    /** A soft shadow (0 6px 18px, 14 %) built from a few translucent layers: there is no blur in a plain draw scope. */
    private fun card(c: Ctx, x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) {
        for (i in 0 until 9) {
            val grow = i * 2f
            roundRect(c, x - grow + 2f, y - grow + 6f + 2f, w + 2 * grow - 4f, h + 2 * grow - 4f, r + grow, Color(0x055A3C14))
        }
        roundRect(c, x, y, w, h, r, color)
    }

    private fun logo(c: Ctx, x: Float, y: Float, size: Float) {
        val s = c.scope
        val k = size / 108f
        s.drawRoundRect(BG, Offset(x + 2 * k, y + 2 * k), Size(104 * k, 104 * k), CornerRadius(24 * k, 24 * k))
        s.drawRoundRect(LOGO_BORDER, Offset(x + 2 * k, y + 2 * k), Size(104 * k, 104 * k), CornerRadius(24 * k, 24 * k), style = Stroke(4 * k))
        fun pt(px: Float, py: Float) = Offset(x + (54f + 0.9283f * (px - 53.75f)) * k, y + (54f + 0.9283f * (py - 54.35f)) * k)
        fun sw(w: Float) = w * 0.9283f * k
        fun poly(color: Color, width: Float, vararg p: Pair<Float, Float>) {
            val path = Path().apply { moveTo(pt(p[0].first, p[0].second).x, pt(p[0].first, p[0].second).y); for (i in 1 until p.size) lineTo(pt(p[i].first, p[i].second).x, pt(p[i].first, p[i].second).y) }
            s.drawPath(path, color, style = Stroke(sw(width), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val orange = Color(0xFFFF9A4A)
        poly(INK, 5f, 24f to 79f, 86f to 79f)
        s.drawCircle(INK, sw(10f), pt(29f, 66f))
        s.drawRoundRect(INK, pt(58f, 71f), Size(sw(16f), sw(5f)), CornerRadius(sw(2.5f)))
        poly(INK, 6f, 66f to 69f, 50f to 61f, 39f to 69f)
        poly(INK, 7f, 66f to 69f, 70f to 47f)
        poly(INK, 5f, 69f to 49f, 49f to 53f)
        poly(orange, 2.5f, 37f to 61f, 49f to 53f)
        poly(orange, 4.5f, 49f to 49f, 49f to 57f)
        s.drawCircle(orange, sw(7.8f), pt(72f, 35f))
    }

    // ---------------------------------------------------------------- header

    private class Header(val titleLines: Int, val dateBottom: Float)

    /** Logo, site, title (one line up to 76 px, else two lines shrinking down to 40 px, then cut off with "…") and date. */
    private fun header(c: Ctx, data: ShareImageData, labels: ShareLabels): Header {
        logo(c, 60f, 60f, 64f)
        line(c, labels.site, 1020f, 76f, 34f, FontWeight.Bold, MUTE, 0.3f, right = true)
        val width = 960f
        var size = 76f
        var lines = 1
        var chosen: TextLayoutResult? = null
        // one line: from 76 px down to 56 px
        while (size >= 56f) {
            val l = measure(c, data.title, style(c, size, FontWeight.Bold, INK, -1f, size * 1.08f), maxLines = Int.MAX_VALUE)
            if (l.lineCount == 1 && l.size.width <= width) { chosen = l; break }
            size -= 2f
        }
        if (chosen == null) {
            // two lines: the largest size from 56 px down to 40 px that fits; else 40 px, cut off after two lines
            lines = 2
            size = 56f
            while (size >= 40f) {
                val l = measure(c, data.title, style(c, size, FontWeight.Bold, INK, -1f, size * 1.08f), maxWidth = width)
                if (l.lineCount <= 2) { chosen = l; break }
                size -= 2f
            }
            if (chosen == null) {
                size = 40f
                chosen = measure(c, data.title, style(c, size, FontWeight.Bold, INK, -1f, size * 1.08f), maxWidth = width, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (chosen.lineCount < 2) lines = 1
        }
        put(c, chosen, 60f, 160f)
        val dateY = 160f + if (lines == 2) size * 2.2f else size * 1.18f
        line(c, data.dateText, 60f, dateY, 36f, FontWeight.Normal, MUTE)
        return Header(lines, dateY + 44f)
    }

    // ---------------------------------------------------------------- chart image

    private fun chartImage(c: Ctx, data: ShareImageData, labels: ShareLabels, heartRate: Boolean) {
        val head = header(c, data, labels)
        val cy = if (head.titleLines == 2) 392f else 318f
        val cardTop = cy + 20f
        val cardH = 1030f - cardTop
        card(c, 60f, cardTop, 960f, cardH, 40f, Color.White)
        val chartH = cardH - 36f - 50f
        if (data.hasChart) {
            plot(c, 78f, cardTop + 18f, 924f, chartH, data, labels, heartRate)
            legend(c, data, labels, heartRate, 98f, 1030f - 54f)
        } else {
            val l = measure(c, labels.noSamples, style(c, 34f, FontWeight.Normal, MUTE), maxWidth = 800f)
            put(c, l, 60f + (960f - l.size.width) / 2f, cardTop + (cardH - l.size.height) / 2f)
        }
        // three figures under the chart; what is missing is left out and the others share the width
        val figs = ArrayList<Pair<String, String>>()
        figs += labels.time to formatClock(data.durationSec)
        data.avgPowerW?.let { figs += labels.avgPower to "$it W" }
        if (data.inTargetPct != null) figs += labels.inTarget to "${data.inTargetPct}%"
        else data.distanceM?.let { figs += labels.distance to "${formatShareNumber(it)} m" }
        val gap = 24f
        val w = (960f - gap * (figs.size - 1)) / figs.size
        figs.forEachIndexed { i, (label, value) ->
            val x = 60f + i * (w + gap)
            card(c, x, 1060f, w, 200f, 32f, if (i == 0) INK else Color.White)
            line(c, label, x + 28f, 1060f + 22f, 30f, FontWeight.Normal, if (i == 0) LIGHT_ON_DARK else MUTE)
            // the value fits its tile: 84 px, smaller for a long one, never wider than the tile
            var vs = if (value.length > 6) 70f else 84f
            var l = measure(c, value, style(c, vs, FontWeight.Bold, if (i == 0) Color.White else INK, -1f, vs))
            while (l.size.width > w - 52f && vs > 40f) { vs -= 2f; l = measure(c, value, style(c, vs, FontWeight.Bold, if (i == 0) Color.White else INK, -1f, vs)) }
            put(c, l, x + 26f, 1060f + 200f - 24f - vs)
        }
    }

    private fun niceStep(maxValue: Int): Int = when { maxValue > 600 -> 200; maxValue > 300 -> 100; else -> 50 }

    private fun plot(c: Ctx, left: Float, top: Float, width: Float, height: Float, data: ShareImageData, labels: ShareLabels, heartRate: Boolean) {
        val s = c.scope
        val rightPad = if (heartRate) 96f else 14f
        val l = 86f
        val t = 8f
        val bottom = 52f
        val pw = width - l - rightPad
        val ph = height - t - bottom
        val seconds = data.durationSec < 180
        val total = maxOf(1, data.durationSec, data.samples.maxOfOrNull { it.tSec } ?: 0, data.blocks.maxOfOrNull { it.endSec } ?: 0).toFloat()
        val maxData = max(data.samples.maxOfOrNull { it.powerW ?: 0 } ?: 0, data.blocks.maxOfOrNull { it.bandW?.last ?: 0 } ?: 0)
        val step = niceStep(maxData)
        val maxW = max(step * 2, (ceil(maxData * 1.08f / step) * step).toInt())
        fun x(tSec: Float) = left + l + tSec / total * pw
        fun y(w: Float) = top + t + ph - w / maxW * ph
        // block shading and target bands
        data.blocks.forEachIndexed { i, b ->
            val xa = x(b.startSec.toFloat()); val xb = x(b.endSec.toFloat())
            s.drawRect(if (i % 2 == 1) SHADE_B else SHADE_A, Offset(xa, top + t), Size(xb - xa, ph))
            b.bandW?.let { band -> s.drawRect(BAND, Offset(xa, y(band.last.toFloat())), Size(max(1.5f, xb - xa), y(band.first.toFloat()) - y(band.last.toFloat()))) }
        }
        if (data.blocks.isEmpty()) s.drawRect(SHADE_A, Offset(left + l, top + t), Size(pw, ph))
        // grid and left axis (watts)
        var v = 0
        while (v <= maxW) {
            s.drawLine(GRID, Offset(left + l, y(v.toFloat())), Offset(left + l + pw, y(v.toFloat())), 2f)
            val tl = measure(c, v.toString(), style(c, 26f, FontWeight.Normal, MUTE))
            put(c, tl, left + l - 12f - tl.size.width, y(v.toFloat()) - tl.size.height / 2f)
            v += step
        }
        // time axis: minutes (seconds for a very short session), at most about six labels
        val unitSec = if (seconds) 1 else 60
        val totalUnits = total / unitSec
        val tick = listOf(1, 2, 5, 10, 15, 20, 30, 60, 120).firstOrNull { totalUnits / it <= 6.5f } ?: 120
        var tk = 0
        val unitLabel = if (seconds) labels.seconds else labels.minutes
        val labelY = top + height - 14f
        while (tk <= totalUnits + 0.001f) {
            val px = x(tk * unitSec.toFloat())
            if (px < left + l + pw - 70f) {
                val tl = measure(c, tk.toString(), style(c, 26f, FontWeight.Normal, MUTE))
                val lx = if (tk == 0) px else px - tl.size.width / 2f
                put(c, tl, lx, labelY - tl.firstBaseline)
            }
            tk += tick
        }
        val ul = measure(c, unitLabel, style(c, 26f, FontWeight.Normal, MUTE))
        put(c, ul, left + l + pw - ul.size.width, labelY - ul.firstBaseline)
        // heart rate axis on the right: its own range, labels in the heart-rate colour
        var hrLo = 0
        var hrHi = 0
        if (heartRate) {
            val hrs = data.samples.mapNotNull { it.heartRate }
            if (hrs.size >= 2) {
                val lo = hrs.min(); val hi = hrs.max()
                val span = max(40, ((hi - lo) / 10 + 3) * 10)
                hrLo = max(30, (lo - 5) / 10 * 10)
                hrHi = hrLo + ceil(span / 10f).toInt() * 10
                if (hrHi < hi + 5) hrHi = ((hi + 5) / 10 + 1) * 10
                val hstep = if (hrHi - hrLo <= 60) 20 else if (hrHi - hrLo <= 120) 40 else 50
                var hv = (hrLo + hstep - 1) / hstep * hstep
                while (hv <= hrHi) {
                    val yy = top + t + ph - (hv - hrLo).toFloat() / (hrHi - hrLo) * ph
                    // a small tick at the edge of the plot and the value in bold in the colour of the line
                    s.drawLine(HEART, Offset(left + l + pw, yy), Offset(left + l + pw + 8f, yy), 3f)
                    val tl = measure(c, hv.toString(), style(c, 26f, FontWeight.Bold, HEART))
                    put(c, tl, left + l + pw + 14f, yy - tl.size.height / 2f)
                    hv += hstep
                }
                val unitLabel2 = measure(c, "bpm", style(c, 24f, FontWeight.Bold, HEART))
                put(c, unitLabel2, left + l + pw + 14f, top + t + 26f - unitLabel2.firstBaseline)
            }
        }
        // the lines; a gap in the measurements breaks the line
        // moving average over at least 4 pixels of the time axis: a long session stays a line (not a solid bar), a short block of 10 to 20 s keeps its peak
        val smooth = max(1, ceil(4f * total / pw).toInt())
        fun polyline(values: List<Pair<Int, Float?>>, toY: (Float) -> Float, color: Color, widthPx: Float, effect: PathEffect? = null) {
            val path = Path()
            var pen = false
            for ((ts, value) in values) {
                if (value == null) { pen = false; continue }
                val px = x(ts.toFloat()); val py = toY(value)
                if (!pen) { path.moveTo(px, py); pen = true } else path.lineTo(px, py)
            }
            s.drawPath(path, color, style = Stroke(widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
        }
        val power = if (smooth == 1) data.samples.map { it.tSec to it.powerW?.toFloat() } else smoothByTime(data.samples, smooth) { it.powerW }
        s.clipRect(left + l, top + t - 4f, left + l + pw, top + t + ph + 4f) {
        if (heartRate && hrHi > hrLo) {
            val hr = if (smooth == 1) data.samples.map { it.tSec to it.heartRate?.toFloat() } else smoothByTime(data.samples, smooth) { it.heartRate }
            polyline(hr, { hv -> top + t + ph - (hv - hrLo) / (hrHi - hrLo) * ph }, HEART, 5f, PathEffect.dashPathEffect(floatArrayOf(0.1f, 11f)))
        }
        polyline(power, { pv -> y(pv) }, INK, if (smooth > 8) 4f else 6f)
        }
    }

    /**
     * Moving average in time. For a point at time t the average of the values of all points with |other.t - t| <= window / 2 (integer division, [window]
     * in seconds); points without a value are skipped and a point without a value stays a gap. The app records a sample when the rower sends a message,
     * so the points are not one per second: the window counts seconds, not list positions. Linear in the number of points (sliding window over the
     * points ordered by time). The same rule is used for the images of the website.
     */
    internal fun smoothByTime(samples: List<ShareSample>, window: Int, pick: (ShareSample) -> Int?): List<Pair<Int, Float?>> {
        val sorted = if (samples.zipWithNext().all { (x, y) -> x.tSec <= y.tSec }) samples else samples.sortedBy { it.tSec }
        val n = sorted.size
        val half = window / 2
        val prefix = DoubleArray(n + 1)
        val count = IntArray(n + 1)
        for (i in 0 until n) {
            val v = pick(sorted[i])
            prefix[i + 1] = prefix[i] + (v ?: 0)
            count[i + 1] = count[i] + if (v != null) 1 else 0
        }
        var a = 0
        var b = 0
        return List(n) { i ->
            val t = sorted[i].tSec
            while (sorted[a].tSec < t - half) a++
            while (b < n && sorted[b].tSec <= t + half) b++
            if (pick(sorted[i]) == null) t to null
            else t to ((prefix[b] - prefix[a]) / (count[b] - count[a])).toFloat()
        }
    }

    /**
     * Loads the font weights on the calling thread. The pictures are drawn on a background thread; registering a typeface the first time is not safe next to
     * text being laid out on another thread (on the desktop it crashed the JVM in Skia), so the first use happens here, before.
     */
    fun prepare(fonts: ShareFonts) {
        val m = TextMeasurer(fonts.resolver, density, LayoutDirection.Ltr, 8)
        for (w in listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)) m.measure("0", TextStyle(fontFamily = fonts.family, fontSize = 20.sp, fontWeight = w))
    }

    private fun legend(c: Ctx, data: ShareImageData, labels: ShareLabels, heartRate: Boolean, x0: Float, y: Float) {
        val s = c.scope
        var x = x0
        fun entry(text: String, swatch: (Float, Float) -> Float) {
            val l = measure(c, text, style(c, 28f, FontWeight.Normal, INK))
            val sw = swatch(x, y + l.size.height / 2f)
            put(c, l, x + sw + 12f, y)
            x += sw + 12f + l.size.width + 34f
        }
        entry(labels.legendPower) { sx, cy -> s.drawLine(INK, Offset(sx + 3f, cy), Offset(sx + 43f, cy), 6f, StrokeCap.Round); 46f }
        if (data.hasBands) entry(labels.legendTarget) { sx, cy -> s.drawRoundRect(Color(0x7311A05A), Offset(sx, cy - 11f), Size(34f, 22f), CornerRadius(4f, 4f)); 34f }
        if (heartRate) entry(labels.legendHeartRate) { sx, cy ->
            s.drawLine(HEART, Offset(sx + 3f, cy), Offset(sx + 43f, cy), 5f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.1f, 11f))); 46f
        }
    }

    // ---------------------------------------------------------------- totals image

    private fun tile(c: Ctx, x: Float, y: Float, w: Float, h: Float, label: String, value: String, unit: String, dark: Boolean, valueSize: Float, labelSize: Float = 32f, bottom: Float = 26f, extra: ((Float, Float) -> Unit)? = null) {
        card(c, x, y, w, h, 36f, if (dark) INK else Color.White)
        line(c, label, x + 36f, y + 26f, labelSize, FontWeight.Normal, if (dark) LIGHT_ON_DARK else MUTE)
        var vs = valueSize
        var vl = measure(c, value, style(c, vs, FontWeight.Bold, if (dark) Color.White else INK, -2f, vs))
        while (vl.size.width > w - 72f - (if (unit.isNotEmpty()) vs * 1.4f else 0f) && vs > 40f) { vs -= 2f; vl = measure(c, value, style(c, vs, FontWeight.Bold, if (dark) Color.White else INK, -2f, vs)) }
        val top = y + h - bottom - vs
        put(c, vl, x + 34f, top)
        if (unit.isNotEmpty()) {
            val ul = measure(c, unit, style(c, vs * 0.36f, FontWeight.Medium, if (dark) LIGHT_ON_DARK else MUTE, 0f, vs * 0.36f))
            put(c, ul, x + 34f + vl.size.width + 12f, top + vl.firstBaseline - ul.firstBaseline)
        }
        extra?.invoke(x, y)
    }

    private fun totalsImage(c: Ctx, data: ShareImageData, labels: ShareLabels) {
        val head = header(c, data, labels)
        val y0 = if (head.titleLines == 2) 400f else 330f
        var yy = y0
        if (data.distanceM != null) {
            tile(c, 60f, y0, 960f, 230f, labels.distance, formatShareNumber(data.distanceM), "m", true, 140f, 34f, 36f)
            yy = y0 + 254f
        }
        // (label, value, unit, bar fraction)
        class T(val label: String, val value: String, val unit: String, val bar: Int? = null)
        val tiles = ArrayList<T>()
        tiles += T(labels.time, formatClock(data.durationSec), "")
        data.avgPowerW?.let { tiles += T(labels.avgPower, it.toString(), "W") }
        data.splitSec?.let { tiles += T(labels.avgSplit, formatClock(it), "/500 m") }
        data.strokeRate?.let { tiles += T(labels.strokeRate, it.toString(), labels.perMinute) }
        data.avgHeartRate?.let { tiles += T(labels.avgHeartRate, it.toString(), "bpm") }
        data.inTargetPct?.let { tiles += T(labels.timeInTarget, it.toString(), "%", it) }
        val rows = (tiles.size + 1) / 2
        val avail = 1290f - yy
        val th = min(220f, (avail - (rows - 1) * 24f) / rows)
        tiles.forEachIndexed { i, t ->
            val last = i == tiles.lastIndex
            val full = last && tiles.size % 2 == 1
            val col = i % 2
            val row = i / 2
            val x = if (full) 60f else 60f + col * 488f
            val w = if (full) 960f else 472f
            val y = yy + row * (th + 24f)
            val extra: ((Float, Float) -> Unit)? = t.bar?.let { pct -> { bx, by ->
                val bw = if (full) 430f else 200f
                val bl = bx + w - 36f - bw
                roundRect(c, bl, by + th / 2f - 14f, bw, 28f, 14f, BAR_BACK)
                if (pct > 0) c.scope.drawRoundRect(GOOD, Offset(bl, by + th / 2f - 14f), Size(max(28f, bw * pct / 100f), 28f), CornerRadius(14f, 14f))
            } }
            tile(c, x, y, w, th, t.label, t.value, t.unit, false, if (th > 190f) 92f else 78f, extra = extra)
        }
    }
}
