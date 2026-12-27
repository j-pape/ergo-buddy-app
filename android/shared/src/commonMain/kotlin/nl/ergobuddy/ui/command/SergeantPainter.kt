package nl.ergobuddy.ui.command

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import nl.ergobuddy.core.command.SergeantMotion
import nl.ergobuddy.ui.theme.Palette

private val Coat = Color(0xFF2B6EF2)
private val Gold = Color(0xFFFFC84A)
private val Skin = Color(0xFFFFD9B8)
private val Silver = Color(0xFFE8E1F4)
private val Hat = Color(0xFF8A6A3A)
private val HatBand = Color(0xFF6A4A22)
private val Moustache = Color(0xFF5A3410)
private val MouthDark = Color(0xFF7A1F1F)
private val Tear = Color(0xFF6FB4EE)

/**
 * Draws the drill sergeant in his own 150 x 160 space from a pose of [SergeantMotion]. Paths and strokes are made once.
 */
internal class SergeantPainter {
    private val path = Path()
    private val coat = Path().apply {
        moveTo(30f, 160f); lineTo(30f, 122f); quadraticTo(30f, 100f, 70f, 100f); quadraticTo(110f, 100f, 110f, 122f); lineTo(110f, 160f); close()
    }
    private val crown = Path().apply { moveTo(30f, 30f); lineTo(110f, 30f); lineTo(104f, 22f); quadraticTo(70f, 4f, 36f, 22f); close() }
    private val moustache = Path().apply {
        moveTo(46f, 64f); quadraticTo(70f, 58f, 94f, 64f); quadraticTo(86f, 72f, 70f, 68f); quadraticTo(54f, 72f, 46f, 64f); close()
    }
    private val collar = Path().apply { moveTo(56f, 96f); quadraticTo(70f, 112f, 84f, 96f) }
    private val horn = Path().apply { moveTo(-16f, -4f); lineTo(20f, -22f); lineTo(24f, 2f); lineTo(-12f, 14f); close() }
    private val grip = Path().apply { moveTo(-16f, -4f); lineTo(-24f, -4f); lineTo(-24f, 14f); lineTo(-12f, 14f) }
    private val line35 = Stroke(3.5f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    private val line3 = Stroke(3f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    private val line25 = Stroke(2.5f, join = StrokeJoin.Round, cap = StrokeCap.Round)

    fun draw(scope: DrawScope, p: FloatArray, clockMs: Long) = with(scope) {
        translate(0f, p[SergeantMotion.BODY_Y]) {
            drawPath(coat, Coat)
            drawPath(coat, Palette.ink, style = line35)
            drawLine(Palette.ink, Offset(70f, 100f), Offset(70f, 160f), 2.5f)
            drawCircle(Gold, 3f, Offset(58f, 124f))
            drawCircle(Gold, 3f, Offset(58f, 140f))
            drawPath(collar, Gold, style = line3)
            head(p, clockMs)
            whistle(p)
            arm(p)
            sound(p)
        }
    }

    private fun DrawScope.head(p: FloatArray, clockMs: Long) = translate(p[SergeantMotion.HEAD_X], p[SergeantMotion.HEAD_Y]) {
        drawCircle(Skin, 34f, Offset(70f, 58f))
        drawCircle(Palette.ink, 34f, Offset(70f, 58f), style = line35)
        drawPath(crown, Hat)
        drawPath(crown, Palette.ink, style = line3)
        drawRoundRect(HatBand, Offset(26f, 29f), Size(88f, 9f), CornerRadius(4f, 4f))
        drawRoundRect(Palette.ink, Offset(26f, 29f), Size(88f, 9f), CornerRadius(4f, 4f), style = line3)
        drawCircle(Gold, 4f, Offset(70f, 30f))
        eyes(p, clockMs)
        mouth(p)
        drawPath(moustache, Moustache)
        drawPath(moustache, Palette.ink, style = line25)
    }

    private fun DrawScope.eyes(p: FloatArray, clockMs: Long) {
        val laugh = p[SergeantMotion.LAUGH]
        if (laugh > 0.5f) {
            path.rewind()
            path.moveTo(50f, 53f); path.quadraticTo(56f, 45f, 62f, 53f)
            path.moveTo(78f, 53f); path.quadraticTo(84f, 45f, 90f, 53f)
            drawPath(path, Palette.ink, style = line35)
        } else {
            val open = (1f - maxOf(p[SergeantMotion.LIDS], laugh * 2f)).coerceIn(0f, 1f)
            val h = 1.6f + 6.4f * open
            drawOval(Palette.ink, Offset(52f, 53f - h / 2f), Size(8f, h))
            drawOval(Palette.ink, Offset(80f, 53f - h / 2f), Size(8f, h))
            val stern = p[SergeantMotion.BROW]
            val width = 2.5f + 1.5f * stern
            drawLine(Palette.ink, Offset(47f, 46f - 2f * stern), Offset(63f, 45f + 3f * stern), width, StrokeCap.Round)
            drawLine(Palette.ink, Offset(93f, 46f - 2f * stern), Offset(77f, 45f + 3f * stern), width, StrokeCap.Round)
        }
        val tears = p[SergeantMotion.TEARS]
        if (tears > 0f) {
            // drops roll from both eyes, one after the other
            for (i in 0 until 2) {
                val fall = ((clockMs + i * 350L) % 700L) / 700f
                val color = Tear.copy(alpha = (tears * (1f - fall * fall)).coerceIn(0f, 1f))
                drawOval(color, Offset(42f - fall * 9f, 56f + fall * 22f), Size(6f, 9f))
                drawOval(color, Offset(92f + fall * 9f, 56f + fall * 22f), Size(6f, 9f))
            }
        }
    }

    private fun DrawScope.mouth(p: FloatArray) {
        val open = p[SergeantMotion.MOUTH]
        val laugh = p[SergeantMotion.LAUGH]
        if (laugh > 0.15f) {
            scale(1f, laugh, Offset(70f, 70f)) {
                path.rewind()
                path.moveTo(54f, 70f); path.quadraticTo(70f, 98f, 86f, 70f); path.close()
                drawPath(path, MouthDark)
                drawPath(path, Palette.ink, style = line3)
                path.rewind()
                path.moveTo(60f, 80f); path.quadraticTo(70f, 92f, 80f, 80f); path.close()
                drawPath(path, Palette.high)
            }
        } else if (open > 0.15f) {
            drawOval(MouthDark, Offset(70f - 13f * open, 77f - 11f * open), Size(26f * open, 22f * open))
            drawOval(Palette.ink, Offset(70f - 13f * open, 77f - 11f * open), Size(26f * open, 22f * open), style = line3)
            drawOval(Palette.high, Offset(70f - 7f * open, 77f + 2f * open), Size(14f * open, 8f * open))
        } else {
            val smile = p[SergeantMotion.SMILE]
            path.rewind()
            path.moveTo(56f, 77f - 3f * smile); path.quadraticTo(70f, 77f + 9f * smile, 84f, 77f - 3f * smile)
            drawPath(path, Palette.ink, style = line35)
        }
    }

    private fun DrawScope.whistle(p: FloatArray) {
        val up = p[SergeantMotion.WHISTLE]
        val x = 70f + p[SergeantMotion.HEAD_X] * up
        val y = 128f + (80f + p[SergeantMotion.HEAD_Y] - 128f) * up
        path.rewind()
        path.moveTo(62f, 100f); path.quadraticTo(62f - 6f * up, y - 6f + 12f * up, x, y - 4f)
        drawPath(path, Palette.ink, style = line25)
        drawRoundRect(Silver, Offset(x - 5f, y - 5f), Size(10f, 11f), CornerRadius(3f, 3f))
        drawRoundRect(Palette.ink, Offset(x - 5f, y - 5f), Size(10f, 11f), CornerRadius(3f, 3f), style = line25)
    }

    private fun DrawScope.arm(p: FloatArray) {
        val x = p[SergeantMotion.HAND_X]
        val y = p[SergeantMotion.HAND_Y]
        val shoulder = Offset(104f, 112f)
        drawLine(Palette.ink, shoulder, Offset(x, y), 13f, StrokeCap.Round)
        drawLine(Coat, shoulder, Offset(x, y), 8.5f, StrokeCap.Round)
        val megaphone = p[SergeantMotion.MEGAPHONE]
        if (megaphone > 0.05f) translate(x, y) {
            scale(megaphone, megaphone, Offset.Zero) {
                // lowered, it points down
                rotate((y - 84f) * 1.6f, Offset.Zero) {
                    drawPath(horn, Gold)
                    drawPath(horn, Palette.ink, style = line3)
                    drawPath(grip, Silver)
                    drawPath(grip, Palette.ink, style = line3)
                }
            }
        }
        val thumb = p[SergeantMotion.THUMB]
        drawCircle(Skin, 7.5f, Offset(x, y))
        drawCircle(Palette.ink, 7.5f, Offset(x, y), style = line25)
        if (thumb > 0.05f) {
            drawRoundRect(Skin, Offset(x - 4f, y - 4f - 17f * thumb), Size(9f, 17f * thumb), CornerRadius(4.5f, 4.5f))
            drawRoundRect(Palette.ink, Offset(x - 4f, y - 4f - 17f * thumb), Size(9f, 17f * thumb), CornerRadius(4.5f, 4.5f), style = line25)
        }
    }

    private fun DrawScope.sound(p: FloatArray) {
        val a = p[SergeantMotion.SOUND].coerceIn(0f, 1f)
        if (a <= 0.05f) return
        val c = Palette.ink.copy(alpha = a)
        if (p[SergeantMotion.WHISTLE] > 0.5f) {
            drawLine(c, Offset(40f, 76f), Offset(26f, 72f), 3f, StrokeCap.Round)
            drawLine(c, Offset(40f, 84f), Offset(26f, 88f), 3f, StrokeCap.Round)
        } else {
            drawLine(c, Offset(128f, 46f), Offset(146f, 34f), 3f, StrokeCap.Round)
            drawLine(c, Offset(134f, 58f), Offset(150f, 56f), 3f, StrokeCap.Round)
        }
    }
}
