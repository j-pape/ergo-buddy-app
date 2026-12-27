package nl.ergobuddy.ui.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import nl.ergobuddy.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.sin

/**
 * The water of those who are out, the same in every game: the bathing duck, and water with bubbles over whatever sinks. Keep one instance; drawing with it
 * makes nothing new.
 */
class WaterSprites {
    private val beak = Path().apply { moveTo(21f, 8f); lineTo(25f, 9f); lineTo(21f, 11f); close() }
    private val bubble = Stroke(1.6f)

    /** The duck with its middle at ([x], [y]), [width] wide, bobbing on the water with [timeMs]; [timeMs] 0 lies still. */
    fun duck(scope: DrawScope, x: Float, y: Float, width: Float, timeMs: Long) = with(scope) {
        val wave = sin((timeMs % 1600L) / 1600f * 2f * PI.toFloat())
        val k = width / 24f
        translate(x, y + wave * k * 1.2f) {
            scale(k, k, Offset.Zero) {
                translate(-13f, -11f) {
                    drawOval(DuckYellow, Offset(2f, 8f), Size(18f, 12f))
                    drawCircle(DuckYellow, 5f, Offset(17f, 8f + wave * 0.4f))
                    drawPath(beak, DuckBeak)
                    drawCircle(Palette.ink, 1.1f, Offset(18f, 7f + wave * 0.4f))
                }
            }
        }
    }

    /**
     * Water from ([left], [top]) over [width] by [height], drawn over something that sinks into it, with three bubbles rising above it. [rise] from 0 to 1
     * lets it come up from the bottom.
     */
    fun water(scope: DrawScope, left: Float, top: Float, width: Float, height: Float, timeMs: Long, rise: Float = 1f, bubbles: Boolean = true) = with(scope) {
        val h = height * rise.coerceIn(0f, 1f)
        if (h <= 0f) return@with
        val y = top + height - h
        val corner = minOf(h, height) / 2f
        drawRoundRect(Water, Offset(left, y), Size(width, h), CornerRadius(corner, corner))
        if (!bubbles) return@with
        for (i in 0 until 3) {
            val p = ((timeMs + i * 430L) % 1300L) / 1300f
            drawCircle(Color.White.copy(alpha = 1f - p), 3.6f - i * 0.7f, Offset(left + width * (0.2f + 0.14f * i), y - p * height), style = bubble)
        }
    }

    private companion object {
        val DuckYellow = Color(0xFFFFD24D)
        val DuckBeak = Color(0xFFFF9A4A)
        val Water = Color(0xD978AAE6)
    }
}
