package nl.ergobuddy.ui.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser

/**
 * The coloured icons of the four games of 0.7.0, drawn as shapes on the 64 x 64 grid of the approved drawings (designs `iconen/`): the numbers are those of the
 * svg files. Nothing here is a text character, so no phone turns a sign into an emoji.
 */
internal object GameIcons {
    private val ink = Color(0xFF1F1B3A)
    private val white = Color.White
    private val yellow = Color(0xFFFFC84A)
    private val blue = Color(0xFF2B6EF2)

    private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

    private fun DrawScope.shape(p: Path, fill: Color?, stroke: Color?, w: Float, cap: StrokeCap = StrokeCap.Butt, join: StrokeJoin = StrokeJoin.Miter, dash: FloatArray? = null) {
        if (fill != null) drawPath(p, fill)
        if (stroke != null) drawPath(p, stroke, style = Stroke(w, cap = cap, join = join, pathEffect = dash?.let { PathEffect.dashPathEffect(it) }))
    }

    private fun DrawScope.circle(cx: Float, cy: Float, r: Float, fill: Color?, stroke: Color? = null, w: Float = 0f) {
        if (fill != null) drawCircle(fill, r, Offset(cx, cy))
        if (stroke != null) drawCircle(stroke, r, Offset(cx, cy), style = Stroke(w))
    }

    private fun DrawScope.rect(x: Float, y: Float, wd: Float, h: Float, rx: Float, fill: Color?, stroke: Color?, w: Float) {
        if (fill != null) drawRoundRect(fill, Offset(x, y), Size(wd, h), CornerRadius(rx))
        if (stroke != null) drawRoundRect(stroke, Offset(x, y), Size(wd, h), CornerRadius(rx), style = Stroke(w))
    }

    private val clip = Path().apply { addRoundRect(RoundRect(3.5f, 3.5f, 60.5f, 60.5f, CornerRadius(16.5f))) }

    private fun DrawScope.frame(bg: Color) = rect(2f, 2f, 60f, 60f, 18f, bg, ink, 3f)
    private fun DrawScope.edge() = rect(2f, 2f, 60f, 60f, 18f, null, ink, 3f)

    private val bergopHill = path("M2 52L26 38L62 20V62H2z")
    private val bergopMouth = path("M27 35q4 -3 8 0")
    private val bergopPole = path("M48 22V10")
    private val bergopFlag = path("M49 10h9l-3 4 3 4h-9z")

    fun DrawScope.climb() = scale(size.minDimension / 64f, Offset.Zero) {
        frame(Color(0xFFB9D99A))
        clipPath(clip) {
            shape(bergopHill, Color(0xFF8FB06A), ink, 3f, join = StrokeJoin.Round)
            circle(31f, 30f, 11f, Color(0xFF8B8AA3), ink, 3f)
            circle(27f, 29f, 1.8f, ink); circle(35f, 29f, 1.8f, ink)
            shape(bergopMouth, null, ink, 2.5f, cap = StrokeCap.Round)
            shape(bergopPole, null, ink, 3f, cap = StrokeCap.Round)
            shape(bergopFlag, yellow, ink, 2.5f, join = StrokeJoin.Round)
        }
        edge()
    }

    private val diveSand = path("M2 50L62 50V62H2z")
    private val diveLine = path("M26 14h-8v-5h-5")
    private val diveTail = path("M12 30l-7-6v12z")

    fun DrawScope.dive() = scale(size.minDimension / 64f, Offset.Zero) {
        frame(Color(0xFF6FB4EE))
        clipPath(clip) {
            shape(diveSand, Color(0xFFF2D9A8), ink, 3f)
            shape(diveLine, null, ink, 3f, cap = StrokeCap.Round)
            shape(diveTail, ink, null, 0f)
            drawOval(yellow, Offset(10f, 18f), Size(48f, 24f)); drawOval(ink, Offset(10f, 18f), Size(48f, 24f), style = Stroke(3f))
            val glass = Color(0xFFD9F0FF)
            circle(42f, 28f, 5.5f, glass, ink, 2.5f)
            circle(27f, 29f, 3.5f, glass, ink, 2.2f)
            rect(40f, 44f, 16f, 9f, 2f, Color(0xFFA8672A), ink, 2.5f)
            circle(14f, 14f, 2.5f, null, white, 2f)
            circle(8f, 20f, 1.8f, null, white, 2f)
        }
        edge()
    }

    private val tugRope = path("M6 36Q32 44 58 34")
    private val tugPole = path("M32 40V22")
    private val tugFlag = path("M33 22h14l-4 6 4 6H33z")
    private val tugCross = path("M13 22l-6 6M13 22l-6-6")

    fun DrawScope.tug() = scale(size.minDimension / 64f, Offset.Zero) {
        rect(2f, 2f, 60f, 60f, 18f, Color(0xFF8FCBFF), ink, 3f)
        clipPath(clip) { drawRect(Color(0xFFFFB27A), Offset(32f, 0f), Size(32f, 64f)) }
        shape(tugRope, null, ink, 9f, cap = StrokeCap.Round)
        shape(tugRope, null, Color(0xFFB9803F), 5f, cap = StrokeCap.Round, dash = floatArrayOf(5f, 3f))
        shape(tugPole, null, ink, 3.5f, cap = StrokeCap.Round)
        shape(tugFlag, yellow, ink, 3f, join = StrokeJoin.Round)
        shape(tugCross, null, blue, 3.5f, cap = StrokeCap.Round)
    }

    private val cmdFlag = path("M14 26L34 18V46L14 38z")
    private val cmdCone = path("M34 18Q44 32 34 46")
    private val cmdWaves = path("M44 22Q52 32 44 42M50 16Q62 32 50 48")
    private val cmdLegs = path("M20 38l2 12h6l-1-10")

    fun DrawScope.command() = scale(size.minDimension / 64f, Offset.Zero) {
        frame(Color(0xFFFF9A4A))
        clipPath(clip) {
            shape(cmdFlag, yellow, ink, 3f, join = StrokeJoin.Round)
            rect(8f, 26f, 9f, 12f, 3f, white, ink, 3f)
            shape(cmdCone, white, ink, 3f)
            shape(cmdWaves, null, white, 3.5f, cap = StrokeCap.Round)
            shape(cmdLegs, blue, ink, 3f, join = StrokeJoin.Round)
        }
        edge()
    }
}
