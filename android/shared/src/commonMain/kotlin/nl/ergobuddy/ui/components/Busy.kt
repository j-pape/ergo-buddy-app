package nl.ergobuddy.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.ui.theme.Palette

/** A small rotating arc: "busy". */
@Composable
fun BusySpinner(size: Dp = 16.dp, color: Color = Palette.low, modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "spinner").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    Canvas(modifier.size(size)) {
        val w = this.size.minDimension * 0.16f
        drawArc(color.copy(alpha = 0.2f), 0f, 360f, false, Offset(w / 2, w / 2), Size(this.size.minDimension - w, this.size.minDimension - w), style = Stroke(w))
        drawArc(color, turn, 100f, false, Offset(w / 2, w / 2), Size(this.size.minDimension - w, this.size.minDimension - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** Expanding rings around a Bluetooth symbol: "searching for devices". Static (one ring set) when [active] is false. */
@Composable
fun SearchPulse(active: Boolean, size: Dp = 52.dp, color: Color = Palette.low, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "t")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val max = this.size.minDimension / 2
            if (active) {
                for (i in 0..2) {
                    val p = (t + i / 3f) % 1f
                    drawCircle(color.copy(alpha = (1f - p) * 0.35f), radius = max * (0.45f + 0.55f * p), center = c, style = Stroke(max * 0.07f))
                }
            }
            drawCircle(color.copy(alpha = if (active) 0.16f else 0.10f), radius = max * 0.5f, center = c)
        }
        GlyphIcon(Glyph.BLUETOOTH, size * 0.4f, color)
    }
}
