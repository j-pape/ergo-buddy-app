package nl.ergobuddy.ui.command

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import nl.ergobuddy.core.command.HeartMotion
import nl.ergobuddy.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Red = Color(0xFFE8472B)
private val Shine = Color(0xCCFFFFFF)
private val Gone = Color(0xFFE9E6F0)
private val Piece = Color(0xFFFF9A4A)

/**
 * The lives: a full heart is red with a shine, a lost one is grey with a crack right through it, so it is clear without colour too. The heart that is lost
 * jumps, wiggles and throws off a few little pieces. Keeps when each was lost; nothing is made while drawing.
 */
internal class CommandHearts {
    // 34 wide, its middle at (0, 0)
    private val heart = Path().apply {
        moveTo(0f, 15f)
        cubicTo(-12f, 7f, -17f, 0f, -17f, -6f)
        cubicTo(-17f, -17f, -4f, -18f, 0f, -8f)
        cubicTo(4f, -18f, 17f, -17f, 17f, -6f)
        cubicTo(17f, 0f, 12f, 7f, 0f, 15f)
        close()
    }
    private val crack = Path().apply { moveTo(1f, -9f); lineTo(-4f, -3f); lineTo(3f, 2f); lineTo(-3f, 8f); lineTo(0f, 15f) }
    private val edge = Stroke(3f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    private var shown = -1
    private var lostAt = 0L

    /** [x] and [y] are the middle of the first heart, the others follow [step] apart; [lives] of [total] are left. */
    fun draw(scope: DrawScope, x: Float, y: Float, step: Float, lives: Int, total: Int, nowMs: Long, still: Boolean) = with(scope) {
        val left = lives.coerceIn(0, total)
        if (shown >= 0 && left < shown) lostAt = nowMs
        else if (shown < 0) lostAt = nowMs - HeartMotion.LOSS_MS
        shown = left
        val since = if (still) HeartMotion.LOSS_MS else nowMs - lostAt
        for (i in 0 until total) {
            val full = i < left
            val falling = i == left
            translate(x + i * step, y) {
                val grow = if (falling) HeartMotion.scale(since) else 1f
                rotate(if (falling) HeartMotion.tilt(since) else 0f, Offset.Zero) {
                    scale(grow, grow, Offset.Zero) {
                        drawPath(heart, if (full) Red else Gone)
                        drawPath(heart, Palette.ink, style = edge)
                        if (full) drawCircle(Shine, 3.2f, Offset(-8f, -7f)) else drawPath(crack, Palette.ink, style = edge)
                    }
                }
                val flown = if (falling) HeartMotion.pieces(since) else null
                if (flown != null) for (j in 0 until 6) {
                    val angle = (j * 60f + 30f) * PI.toFloat() / 180f
                    val far = 14f + 20f * flown
                    drawCircle(Piece.copy(alpha = 1f - flown), 3f, Offset(cos(angle) * far, sin(angle) * far))
                }
            }
        }
    }
}
