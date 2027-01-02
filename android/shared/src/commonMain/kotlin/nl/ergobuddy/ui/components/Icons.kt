package nl.ergobuddy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.ui.theme.Palette

/** The few line icons of the app, drawn with a canvas (no icon font or image files). */
enum class Glyph {
    HOME, LIST, CALENDAR, CHART, GAMEPAD, SLIDERS, USER, HEART, BOLT, BLUETOOTH, SHIELD, INFO, CHECK, CHEVRON_RIGHT, CHEVRON_LEFT, PENCIL, TRASH, DOWNLOAD, PLAY, PLUS,
    SCALE, ROWER, CLOSE, LOCK, TIMER, FLAG, LEAF, REFRESH, EXTERNAL, STAR, STAR_FILLED, PEOPLE, GLOBE,
}

@Composable
fun GlyphIcon(glyph: Glyph, size: Dp = 20.dp, color: Color = Palette.ink, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { draw(glyph, color) }
}

private fun DrawScope.draw(g: Glyph, c: Color) {
    val s = size.minDimension
    val w = s * 0.09f
    val st = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, p(x1, y1), p(x2, y2), w, StrokeCap.Round)
    fun rrect(x: Float, y: Float, wd: Float, h: Float, r: Float) = drawRoundRect(c, p(x, y), Size(wd * s, h * s), CornerRadius(r * s), style = st)
    fun path(vararg pts: Pair<Float, Float>, close: Boolean = false) {
        val path = Path().apply {
            moveTo(pts[0].first * s, pts[0].second * s)
            for (i in 1 until pts.size) lineTo(pts[i].first * s, pts[i].second * s)
            if (close) close()
        }
        drawPath(path, c, style = st)
    }
    when (g) {
        Glyph.HOME -> path(0.12f to 0.48f, 0.5f to 0.14f, 0.88f to 0.48f).also { path(0.22f to 0.42f, 0.22f to 0.86f, 0.78f to 0.86f, 0.78f to 0.42f) }
        Glyph.LIST -> { line(0.1f, 0.25f, 0.9f, 0.25f); line(0.1f, 0.5f, 0.9f, 0.5f); line(0.1f, 0.75f, 0.9f, 0.75f) }
        Glyph.CALENDAR -> { rrect(0.14f, 0.2f, 0.72f, 0.66f, 0.1f); line(0.14f, 0.42f, 0.86f, 0.42f); line(0.32f, 0.1f, 0.32f, 0.28f); line(0.68f, 0.1f, 0.68f, 0.28f) }
        Glyph.CHART -> { line(0.2f, 0.85f, 0.2f, 0.45f); line(0.5f, 0.85f, 0.5f, 0.2f); line(0.8f, 0.85f, 0.8f, 0.58f) }
        Glyph.GAMEPAD -> { rrect(0.06f, 0.3f, 0.88f, 0.42f, 0.2f); line(0.26f, 0.44f, 0.26f, 0.58f); line(0.19f, 0.51f, 0.33f, 0.51f); drawCircle(c, w * 0.8f, p(0.68f, 0.5f)) }
        Glyph.SLIDERS -> { line(0.1f, 0.3f, 0.9f, 0.3f); line(0.1f, 0.7f, 0.9f, 0.7f); drawCircle(c, s * 0.1f, p(0.35f, 0.3f), style = st); drawCircle(c, s * 0.1f, p(0.65f, 0.7f), style = st) }
        Glyph.USER -> { drawCircle(c, s * 0.18f, p(0.5f, 0.32f), style = st); path(0.18f to 0.88f, 0.22f to 0.66f, 0.78f to 0.66f, 0.82f to 0.88f) }
        Glyph.PEOPLE -> {
            // two people: the near one big, the other behind it to the right
            drawCircle(c, s * 0.15f, p(0.36f, 0.3f), style = st); path(0.08f to 0.86f, 0.12f to 0.64f, 0.6f to 0.64f, 0.64f to 0.86f)
            drawCircle(c, s * 0.12f, p(0.7f, 0.34f), style = st); path(0.66f to 0.6f, 0.86f to 0.6f, 0.92f to 0.8f)
        }
        Glyph.HEART -> path(0.5f to 0.85f, 0.14f to 0.48f, 0.2f to 0.22f, 0.4f to 0.2f, 0.5f to 0.34f, 0.6f to 0.2f, 0.8f to 0.22f, 0.86f to 0.48f, close = true)
        Glyph.BOLT -> path(0.58f to 0.08f, 0.22f to 0.55f, 0.48f to 0.55f, 0.4f to 0.92f, 0.78f to 0.42f, 0.52f to 0.42f, close = true)
        Glyph.BLUETOOTH -> path(0.28f to 0.3f, 0.72f to 0.7f, 0.5f to 0.9f, 0.5f to 0.1f, 0.72f to 0.3f, 0.28f to 0.7f)
        Glyph.SHIELD -> path(0.5f to 0.08f, 0.84f to 0.2f, 0.82f to 0.55f, 0.5f to 0.92f, 0.18f to 0.55f, 0.16f to 0.2f, close = true)
        Glyph.GLOBE -> { drawCircle(c, s * 0.4f, p(0.5f, 0.5f), style = st); line(0.1f, 0.5f, 0.9f, 0.5f); drawOval(c, p(0.32f, 0.1f), Size(0.36f * s, 0.8f * s), style = st) }
        Glyph.INFO -> { drawCircle(c, s * 0.4f, p(0.5f, 0.5f), style = st); line(0.5f, 0.45f, 0.5f, 0.72f); drawCircle(c, w * 0.7f, p(0.5f, 0.3f)) }
        Glyph.CHECK -> path(0.2f to 0.52f, 0.43f to 0.74f, 0.82f to 0.28f)
        Glyph.CHEVRON_RIGHT -> path(0.36f to 0.18f, 0.7f to 0.5f, 0.36f to 0.82f)
        Glyph.CHEVRON_LEFT -> path(0.64f to 0.18f, 0.3f to 0.5f, 0.64f to 0.82f)
        Glyph.PENCIL -> { path(0.2f to 0.8f, 0.24f to 0.6f, 0.68f to 0.16f, 0.84f to 0.32f, 0.4f to 0.76f, close = true) }
        Glyph.TRASH -> { line(0.15f, 0.25f, 0.85f, 0.25f); path(0.25f to 0.25f, 0.3f to 0.88f, 0.7f to 0.88f, 0.75f to 0.25f); path(0.4f to 0.25f, 0.4f to 0.12f, 0.6f to 0.12f, 0.6f to 0.25f) }
        Glyph.DOWNLOAD -> { line(0.5f, 0.12f, 0.5f, 0.66f); path(0.28f to 0.46f, 0.5f to 0.68f, 0.72f to 0.46f); line(0.16f, 0.86f, 0.84f, 0.86f) }
        Glyph.PLAY -> path(0.3f to 0.15f, 0.82f to 0.5f, 0.3f to 0.85f, close = true)
        Glyph.PLUS -> { line(0.5f, 0.15f, 0.5f, 0.85f); line(0.15f, 0.5f, 0.85f, 0.5f) }
        Glyph.SCALE -> { rrect(0.12f, 0.12f, 0.76f, 0.76f, 0.12f); path(0.3f to 0.4f, 0.5f to 0.55f, 0.7f to 0.4f) }
        Glyph.ROWER -> { line(0.1f, 0.8f, 0.9f, 0.8f); path(0.2f to 0.8f, 0.4f to 0.55f, 0.7f to 0.55f); drawCircle(c, s * 0.08f, p(0.4f, 0.32f), style = st); line(0.4f, 0.4f, 0.55f, 0.55f) }
        Glyph.CLOSE -> { line(0.2f, 0.2f, 0.8f, 0.8f); line(0.8f, 0.2f, 0.2f, 0.8f) }
        Glyph.LOCK -> { rrect(0.2f, 0.45f, 0.6f, 0.42f, 0.08f); path(0.32f to 0.45f, 0.32f to 0.3f, 0.5f to 0.14f, 0.68f to 0.3f, 0.68f to 0.45f) }
        Glyph.TIMER -> { drawCircle(c, s * 0.34f, p(0.5f, 0.56f), style = st); line(0.5f, 0.56f, 0.5f, 0.36f); line(0.4f, 0.1f, 0.6f, 0.1f) }
        Glyph.FLAG -> { line(0.25f, 0.1f, 0.25f, 0.9f); path(0.25f to 0.15f, 0.8f to 0.15f, 0.65f to 0.38f, 0.8f to 0.6f, 0.25f to 0.6f) }
        Glyph.LEAF -> path(0.2f to 0.8f, 0.2f to 0.3f, 0.7f to 0.15f, 0.82f to 0.6f, 0.4f to 0.85f, close = true)
        Glyph.EXTERNAL -> { path(0.45f to 0.2f, 0.2f to 0.2f, 0.2f to 0.8f, 0.8f to 0.8f, 0.8f to 0.55f); line(0.5f, 0.5f, 0.85f, 0.15f); path(0.58f to 0.15f, 0.85f to 0.15f, 0.85f to 0.42f) }
        Glyph.STAR, Glyph.STAR_FILLED -> {
            val points = listOf(
                0.5f to 0.08f, 0.62f to 0.37f, 0.94f to 0.39f, 0.69f to 0.60f, 0.77f to 0.91f, 0.5f to 0.74f, 0.23f to 0.91f, 0.31f to 0.60f, 0.06f to 0.39f, 0.38f to 0.37f,
            )
            val star = Path().apply {
                moveTo(points[0].first * s, points[0].second * s)
                points.drop(1).forEach { lineTo(it.first * s, it.second * s) }
                close()
            }
            if (g == Glyph.STAR_FILLED) drawPath(star, c)
            drawPath(star, c, style = st)
        }
        Glyph.REFRESH -> { drawArc(c, 40f, 280f, false, p(0.2f, 0.2f), Size(0.6f * s, 0.6f * s), style = st); path(0.72f to 0.12f, 0.75f to 0.32f, 0.55f to 0.3f) }
    }
}

/**
 * The app mark: the rower in the middle of the drive on its ergometer, facing left, on a cream tile with an orange accent. The shapes are those of
 * the master files (viewBox 108, scaled around the middle). The thin chain is only drawn from 40 dp: below that it would be half a dp wide.
 * A thin edge keeps the cream tile visible on the cream page and on white cards.
 */
@Composable
fun AppMark(size: Dp = 34.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.28f)
    val ink = Palette.ink
    val orange = Palette.zones[3]
    Canvas(modifier.size(size).clip(shape).background(Palette.bg, shape).border(1.dp, ink.copy(alpha = 0.18f), shape)) {
        val k = this.size.minDimension / 108f
        // the SVG's own transform: translate(54 54) scale(.9283) translate(-53.75 -54.35)
        fun pt(x: Float, y: Float) = Offset((54f + 0.9283f * (x - 53.75f)) * k, (54f + 0.9283f * (y - 54.35f)) * k)
        fun sw(w: Float) = w * 0.9283f * k
        fun poly(color: Color, width: Float, vararg p: Pair<Float, Float>) {
            val path = Path().apply { moveTo(pt(p[0].first, p[0].second).x, pt(p[0].first, p[0].second).y); for (i in 1 until p.size) lineTo(pt(p[i].first, p[i].second).x, pt(p[i].first, p[i].second).y) }
            drawPath(path, color, style = Stroke(sw(width), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        poly(ink, 5f, 24f to 79f, 86f to 79f)
        drawCircle(ink, sw(10f), pt(29f, 66f))
        drawRoundRect(ink, pt(58f, 71f), Size(sw(16f), sw(5f)), CornerRadius(sw(2.5f)))
        poly(ink, 6f, 66f to 69f, 50f to 61f, 39f to 69f)
        poly(ink, 7f, 66f to 69f, 70f to 47f)
        poly(ink, 5f, 69f to 49f, 49f to 53f)
        if (size >= 40.dp) poly(orange, 2.5f, 37f to 61f, 49f to 53f)
        poly(orange, 4.5f, 49f to 49f, 49f to 57f)
        drawCircle(orange, sw(7.8f), pt(72f, 35f))
    }
}
