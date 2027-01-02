package nl.ergobuddy.ui.climb

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.climb.ClimbModel
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.core.climb.Pusher
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws the scene of Bergop from a [ClimbRun]: sky, far mountains, the Greek scenery, the slope with its flags, the rock with a face and the pusher of the
 * design (`duwer.js`, `teken.js`). Drawn in design units (the screens are 822 x 369); the paths are made once and reused, the texts are measured once, so a
 * frame allocates nothing. Main thread only.
 */
class ClimbPainter(private val measurer: TextMeasurer, private val font: FontFamily?, private val density: Float, youText: String) {
    private val ink = Color(0xFF1F1B3A)
    private val stone = Color(0xFFF4EFE6)
    private val edge = Color(0xFFCFC6B5)

    // measured so that one pixel of the text is one design unit once the canvas is scaled
    private fun style(units: Float, color: Color = ink) = TextStyle(fontSize = (units / density).sp, fontWeight = FontWeight.Bold, color = color, fontFamily = font)
    private val shown = ClimbModel.shownTops(AppLanguage.current)
    private val names: Array<TextLayoutResult> = Array(ClimbModel.TOPS.size) { measurer.measure(shown[it].name, style(12f)) }
    private val heights: Array<TextLayoutResult> = Array(ClimbModel.TOPS.size) { measurer.measure(thousandsM(shown[it].metres), style(10.5f, Color(0xFF5F5A7E))) }
    private val you: TextLayoutResult = measurer.measure(youText, style(11f, Color.White))

    private val p = Path()

    private fun DrawScope.line(x1: Double, y1: Double, x2: Double, y2: Double, w: Float, c: Color) =
        drawLine(c, Offset(x1.toFloat(), y1.toFloat()), Offset(x2.toFloat(), y2.toFloat()), w, StrokeCap.Round)

    private fun DrawScope.poly(a: DoubleArray, b: DoubleArray, c: DoubleArray, w: Float, col: Color) {
        line(a[0], a[1], b[0], b[1], w, col)
        line(b[0], b[1], c[0], c[1], w, col)
    }

    /**
     * Paints the whole scene. [unit] pixels are one design unit and the stage starts at ([ox], [oy]); the sky and the ground run to the edges of the canvas.
     * [others] are the rocks of the others of a group, or null.
     */
    fun paint(scope: DrawScope, run: ClimbRun, unit: Float, ox: Float, oy: Float, others: OtherRocks? = null) = with(scope) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFBFE0FF), Color(0xFFEAF3FF), Color(0xFFFFF1DE)), 0f, size.height))
        val h = run.height
        val ang = run.slope * PI / 180
        val bx = 290.0
        val by = 268.0 - 64.0 * max(0.0, sin(ang) - .2)
        translate(ox, oy) { scale(unit, unit, Offset.Zero) {
            scenery(run, ang, bx, by)
            translate(bx.toFloat(), by.toFloat()) { rotate((-run.slope).toFloat(), Offset.Zero) {
                // the ground, to the edges of the screen
                drawRect(Color(0xFFB5D18F), Offset(-3000f, 0f), Size(6000f, 3000f))
                drawLine(Color(0xFF5A8A45), Offset(-3000f, 0f), Offset(3000f, 0f), 5f)
                var k = floor((run.dist - 520) / 46).toInt()
                while (k * 46 - run.dist < 700) {
                    val xx = (k * 46 - run.dist).toFloat()
                    drawLine(Color(0xFF6FA055), Offset(xx, 13f), Offset(xx + 4, 6f), 3f, StrokeCap.Round)
                    k++
                }
                flags(run, h, run.slope.toFloat(), labels = false)
                others?.let { drawOthers(it, run) }
                boulder(run)
                run.updatePose()
                pusher(run)
                badge(run)
                // the names of the tops are drawn last: no label disappears behind the rock or a figure
                flags(run, h, run.slope.toFloat(), labels = true)
            } }
            if (run.rollingBack) arrow()
        } }
    }

    private fun DrawScope.arrow() {
        val c = Color(0xFFE8472B)
        drawLine(c, Offset(420f, 150f), Offset(360f, 172f), 4f, StrokeCap.Round)
        drawLine(c, Offset(360f, 172f), Offset(374f, 158f), 4f, StrokeCap.Round)
        drawLine(c, Offset(360f, 172f), Offset(379f, 175f), 4f, StrokeCap.Round)
    }

    // ---- scenery

    private fun DrawScope.box(x: Float, y: Float, w: Float, hh: Float, r: Float, fill: Color) {
        drawRoundRect(fill, Offset(x, y), Size(w, hh), CornerRadius(r))
        drawRoundRect(edge, Offset(x, y), Size(w, hh), CornerRadius(r), style = Stroke(1.5f))
    }

    private fun DrawScope.column(hh: Float, s: Float) = scale(s, s, Offset.Zero) {
        box(-8f, -hh, 16f, 6f, 2f, stone); box(-6f, 6 - hh, 12f, hh - 10, 0f, stone)
        drawLine(Color(0xFFD9D0BF), Offset(-2f, 8 - hh), Offset(-2f, -6f), 1f); drawLine(Color(0xFFD9D0BF), Offset(2f, 8 - hh), Offset(2f, -6f), 1f)
        box(-9f, -4f, 18f, 4f, 1.5f, Color(0xFFE6DFD0))
    }

    private fun DrawScope.olive(s: Float) = scale(s, s, Offset.Zero) {
        drawLine(Color(0xFF8A6A4A), Offset(0f, 0f), Offset(0f, -26f), 5f, StrokeCap.Round)
        drawOval(Color(0xFF8FB98A).copy(alpha = .85f), Offset(-20f, -50f), Size(40f, 32f))
        drawOval(Color(0xFFA8C8A0).copy(alpha = .8f), Offset(-18f, -38f), Size(20f, 16f))
    }

    private fun DrawScope.temple() {
        box(-28f, -32f, 56f, 5f, 0f, stone)
        for (px in TEMPLE_X) box(px, -27f, 7f, 27f, 0f, stone)
        p.reset(); p.moveTo(-32f, -34f); p.lineTo(0f, -50f); p.lineTo(32f, -34f); p.close()
        drawPath(p, stone); drawPath(p, edge, style = Stroke(2f, join = StrokeJoin.Round))
    }

    private fun DrawScope.farMountain(c: Color, sink: Float, pts: FloatArray) {
        p.reset()
        var i = 0
        while (i < pts.size) { if (i == 0) p.moveTo(pts[i], pts[i + 1] + sink) else p.lineTo(pts[i], pts[i + 1] + sink); i += 2 }
        p.close(); drawPath(p, c.copy(alpha = .7f))
    }

    private fun DrawScope.scenery(run: ClimbRun, ang: Double, bx: Double, by: Double) {
        val h = run.height
        val sink = min(90.0, h * .012).toFloat()
        farMountain(Color(0xFFC7D9EE), sink, MOUNTAIN_A)
        farMountain(Color(0xFFD3E0F2), sink, MOUNTAIN_B)
        for (i in GREEK_U.indices) placed(GREEK_U[i] - h * PARALLAX, bx, by, ang) { if (GREEK_KIND[i] == 0) olive(GREEK_S[i]) else column(GREEK_H[i], GREEK_S[i]) }
        placed((OLYMPUS - h) * PARALLAX + 190, bx, by, ang) { temple() }
    }

    private inline fun DrawScope.placed(u: Double, bx: Double, by: Double, ang: Double, block: DrawScope.() -> Unit) {
        val px = (bx + u * cos(ang)).toFloat(); val py = (by - u * sin(ang) + 4).toFloat()
        if (px < -60 || px > 880) return
        translate(px, py) { block() }
    }

    // ---- flags, boulder, figure

    private fun DrawScope.flags(run: ClimbRun, h: Double, angDeg: Float, labels: Boolean) {
        val tops = ClimbModel.TOPS
        for (i in tops.indices) {
            val fx = ((tops[i].metres - h) * run.k + 44).toFloat()
            if (fx < -420 || fx > 600) continue
            val done = i < run.topsReached
            translate(fx, 0f) { rotate(angDeg, Offset.Zero) {
                if (!labels) {
                    drawRect(ink, Offset(-2f, -66f), Size(4f, 68f))
                    p.reset(); p.moveTo(2f, -66f); p.lineTo(26f, -66f); p.lineTo(20f, -54f); p.lineTo(26f, -42f); p.lineTo(2f, -42f); p.close()
                    drawPath(p, if (done) Color(0xFF11A05A) else Color(0xFFFFC84A)); drawPath(p, ink, style = Stroke(2.5f))
                } else {
                    val wd = max(names[i].size.width, heights[i].size.width) + 12f
                    drawRoundRect(Color.White, Offset(30f, -70f), Size(wd, 30f), CornerRadius(7f))
                    drawText(names[i], topLeft = Offset(35f, -69f))
                    drawText(heights[i], topLeft = Offset(35f, -55f))
                }
            } }
        }
    }

    private fun DrawScope.boulder(run: ClimbRun) {
        val r = 34f
        translate(0f, -r) {
            rotate((run.turn * 180 / PI).toFloat(), Offset.Zero) {
                drawCircle(Color(0xFF8B8AA3), r, Offset.Zero); drawCircle(ink, r, Offset.Zero, style = Stroke(3.5f))
                val c = Color(0xFF6A6985)
                drawLine(c, Offset(-r * .62f, -r * .45f), Offset(-r * .36f, -r * .3f), 3f, StrokeCap.Round)
                drawLine(c, Offset(r * .45f, r * .5f), Offset(r * .68f, r * .34f), 3f, StrokeCap.Round)
                drawLine(c, Offset(r * .2f, -r * .78f), Offset(r * .28f, -r * .55f), 3f, StrokeCap.Round)
                drawLine(c, Offset(-r * .5f, r * .6f), Offset(-r * .3f, r * .72f), 3f, StrokeCap.Round)
            }
            // the face stays upright on the slope
            rotate(run.slope.toFloat(), Offset.Zero) {
                drawCircle(ink, 3f, Offset(-6f, -3f)); drawCircle(ink, 3f, Offset(12f, -3f))
                val eff = run.brace < .5 && run.phase < Pusher.DRIVE
                val cy = if (eff) 20f else 12f
                val start = if (eff) 207f else 36f
                val sweep = if (eff) 126f else 108f
                drawArc(ink, start, sweep, false, Offset(3f - 9f, cy - 9f), Size(18f, 18f), style = Stroke(3f))
            }
        }
    }

    private fun DrawScope.leg(run: ClimbRun, i: Int, c: Color) {
        val pz = run.pose
        poly(pz.hip, pz.knee[i], pz.ankle[i], 8f, c)
        line(pz.ankle[i][0], pz.ankle[i][1], pz.toe[i][0], pz.toe[i][1], 6.5f, c)
        if (pz.digging[i]) {
            val brown = Color(0xFF8A6D3B); val ax = pz.ankle[i][0].toFloat()
            drawLine(brown, Offset(ax - 7, -2f), Offset(ax - 9.5f, -3.5f), 2f, StrokeCap.Round)
            drawLine(brown, Offset(ax - 11, -6f), Offset(ax - 13.5f, -7.5f), 2f, StrokeCap.Round)
            drawLine(brown, Offset(ax - 13, 0f), Offset(ax - 15.5f, -1.5f), 2f, StrokeCap.Round)
        }
    }

    private fun DrawScope.arm(run: ClimbRun, i: Int, outer: Color, inner: Color) {
        val pz = run.pose
        poly(pz.shoulder, pz.elbow[i], pz.hand[i], 9f, outer)
        poly(pz.shoulder, pz.elbow[i], pz.hand[i], 5f, inner)
        val c = Offset(pz.hand[i][0].toFloat(), pz.hand[i][1].toFloat())
        drawCircle(inner, 4.2f, c); drawCircle(outer, 4.2f, c, style = Stroke(2f))
    }

    private fun DrawScope.pusher(run: ClimbRun) {
        val pz = run.pose
        val far = Color(0xFF5F5A7E); val shirt = Color(0xFF11A05A); val skin = Color(0xFFFFD9B8)
        leg(run, 0, far); arm(run, 0, far, Color(0xFFE5B993))
        line(pz.hip[0], pz.hip[1], pz.shoulder[0], pz.shoulder[1], 18f, ink)
        line(pz.hip[0], pz.hip[1], pz.shoulder[0], pz.shoulder[1], 13f, shirt)
        leg(run, 1, ink)
        val hx = pz.head[0].toFloat(); val hy = pz.head[1].toFloat()
        drawCircle(skin, 11f, Offset(hx, hy)); drawCircle(ink, 11f, Offset(hx, hy), style = Stroke(3f))
        drawCircle(ink, 1.6f, Offset(hx + 5, hy - 2))
        // a brown cap of hair over the top of the head
        p.reset(); p.moveTo(hx - 10, hy - 4); p.quadraticTo(hx, hy - 16, hx + 10, hy - 4); p.close()
        drawPath(p, Color(0xFF4A2A0C)); drawPath(p, ink, style = Stroke(2f, join = StrokeJoin.Round))
        arm(run, 1, ink, skin)
        val c = run.cheerNow().toFloat()
        if (c > 0) {
            val x = pz.hand[1][0].toFloat(); val y = pz.hand[1][1].toFloat()
            drawLine(ink.copy(alpha = c), Offset(x, y + 4), Offset(x, y - 26), 3f, StrokeCap.Round)
            p.reset(); p.moveTo(x, y - 26); p.lineTo(x - 20, y - 20); p.lineTo(x, y - 13); p.close()
            drawPath(p, Color(0xFFFFC84A).copy(alpha = c)); drawPath(p, ink.copy(alpha = c), style = Stroke(2f))
        }
    }

    /** The word for "you" at the rear foot, on the grass line: the pill with a ring of the colour of the own rower, so that it reads on the grass at any size. */
    private fun DrawScope.badge(run: ClimbRun) {
        val pz = run.pose
        val x = min(pz.ankle[0][0], pz.ankle[1][0]).toFloat()
        rotate(run.slope.toFloat(), Offset(x, 10f)) {
            drawRoundRect(Color(0xFFFFC84A), Offset(x - 20f, 1f), Size(40f, 19f), CornerRadius(9.5f))
            drawRoundRect(ink, Offset(x - 18f, 3f), Size(36f, 15f), CornerRadius(7.5f))
            drawText(you, topLeft = Offset(x - you.size.width / 2f, 10.5f - you.size.height / 2f))
        }
    }

    // ---- the others of a group

    /** The others of a group as rocks: [metres] their height, [color] their colour (ARGB), [letters] their initials. The scene fills it. */
    class OtherRocks(val count: Int) {
        val metres = DoubleArray(count)
        val color = IntArray(count)
        val letters = Array(count) { "" }
    }

    private val letterCache = HashMap<String, TextLayoutResult>()
    private fun lettersOf(text: String): TextLayoutResult = letterCache.getOrPut(text) { measurer.measure(text, style(8f)) }

    private fun DrawScope.drawOthers(o: OtherRocks, run: ClimbRun) {
        for (i in 0 until o.count) {
            val x = ((o.metres[i] - run.height) * run.k).toFloat()
            if (x < -200f || x > 700f) continue
            translate(x, 0f) {
                smallPusher(o.metres[i] * run.k, i, Color(o.color[i]))
                // the rock: the light one of the group, with the colour of the rower on its edge
                drawCircle(Color(0xFFA9A8BF), 15f, Offset(0f, -15f))
                drawCircle(ink, 15f, Offset(0f, -15f), style = Stroke(2.5f))
                val t = lettersOf(o.letters[i])
                val bx = -30f
                drawRoundRect(Color.White, Offset(bx - t.size.width / 2f - 5f, 7f), Size(t.size.width + 10f, 13f), CornerRadius(6.5f))
                drawRoundRect(ink, Offset(bx - t.size.width / 2f - 5f, 7f), Size(t.size.width + 10f, 13f), CornerRadius(6.5f), style = Stroke(1.5f))
                drawText(t, topLeft = Offset(bx - t.size.width / 2f, 8f))
            }
        }
    }

    /** The small figures of the group: two legs that walk with the distance, nothing else moves ([dist] the distance, [slot] sets them out of step). */
    private fun DrawScope.smallPusher(dist: Double, slot: Int, color: Color) = scale(.44f, .44f, Offset.Zero) {
        val ph = ((dist / 22 + slot * 0.37) % 2 + 2) % 2
        val k = if (ph < 1) ph else ph - 1
        val first = ph < 1
        val far = Color(0xFF5F5A7E); val skin = Color(0xFFFFD9B8)
        for (leg in 0..1) {
            val moving = if (leg == 0) first else !first
            val fx = if (moving) (-88 + 22 * k).toFloat() else (-66 - 22 * k).toFloat()
            val fy = if (moving) (-4 - 7 * sin(PI * k)).toFloat() else -4f
            val kx = (-72f + fx) / 2 + 8; val ky = (-37f + fy) / 2
            val c = if (leg == 1) ink else far
            drawLine(c, Offset(-72f, -37f), Offset(kx, ky), 8f, StrokeCap.Round)
            drawLine(c, Offset(kx, ky), Offset(fx, fy), 8f, StrokeCap.Round)
            drawLine(c, Offset(fx, fy), Offset(fx + 9, fy + 1), 8f, StrokeCap.Round)
        }
        drawLine(ink, Offset(-72f, -37f), Offset(-52f, -55f), 21f, StrokeCap.Round)
        drawLine(color, Offset(-72f, -37f), Offset(-52f, -55f), 15f, StrokeCap.Round)
        drawLine(ink, Offset(-52f, -55f), Offset(-42f, -46f), 9f, StrokeCap.Round); drawLine(ink, Offset(-42f, -46f), Offset(-32f, -45f), 9f, StrokeCap.Round)
        drawLine(skin, Offset(-52f, -55f), Offset(-42f, -46f), 4f, StrokeCap.Round); drawLine(skin, Offset(-42f, -46f), Offset(-32f, -45f), 4f, StrokeCap.Round)
        drawCircle(skin, 11f, Offset(-45f, -69f)); drawCircle(ink, 11f, Offset(-45f, -69f), style = Stroke(3f))
        p.reset(); p.moveTo(-55f, -73f); p.quadraticTo(-45f, -85f, -35f, -73f); p.close()
        drawPath(p, Color(0xFF4A2A0C)); drawPath(p, ink, style = Stroke(2f, join = StrokeJoin.Round))
    }

    private companion object {
        const val PARALLAX = .35
        const val OLYMPUS = 2918.0
        val TEMPLE_X = floatArrayOf(-25f, -10f, 3f, 18f)
        val MOUNTAIN_A = floatArrayOf(40f, 310f, 117f, 182f, 161f, 238f, 216f, 158f, 260f, 310f)
        val MOUNTAIN_B = floatArrayOf(300f, 320f, 384f, 180f, 440f, 240f, 510f, 120f, 580f, 320f)
        val GREEK_U = doubleArrayOf(-250.0, -180.0, 115.0, 165.0, 215.0, 242.0, 295.0, 330.0, 420.0)
        val GREEK_KIND = intArrayOf(0, 0, 0, 0, 1, 1, 0, 1, 0)
        val GREEK_S = floatArrayOf(.9f, .7f, .9f, .7f, 1f, .9f, 1f, .9f, .8f)
        val GREEK_H = floatArrayOf(0f, 0f, 0f, 0f, 50f, 46f, 0f, 36f, 0f)

        fun thousandsM(n: Int): String = nl.ergobuddy.ui.game.frame.thousands(n) + " m"
    }
}
