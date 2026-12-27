package nl.ergobuddy.ui.command

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.sin

private val Cloud = Color(0xCCFFFFFF)
private val FarTrees = Color(0xFFCBE3C4)
private val Wall = Color(0xFFF3D9C2)
private val Roof = Color(0xFFDDA08C)
private val Door = Color(0xFFC9B29C)
private val Wood = Color(0xFFCDB08C)
private val Fence = Color(0xFFE2CDA8)
private val HullRed = Color(0xFFEDA48F)
private val HullBlue = Color(0xFF9FC3E8)
private val HullGold = Color(0xFFF4D58A)
private val Grass = Color(0xFFB4DA98)
private val GrassDark = Color(0xFF8FC27A)
private val Gravel = Color(0xFFF0DDB8)
private val GravelLight = Color(0xFFF7E9CC)
private val Pebble = Color(0xFFDCC393)
private val Flag = Color(0xFFF08A5E)

/**
 * The yard of the boathouse behind the sergeant: clouds, trees far off, the boathouse with its racks of boats, a fence, a flagpole, grass and the gravel
 * of the parade ground. All of it pale and quiet, so the balloon stays what is looked at. Drawn in the design units of the scene; paths are made once.
 */
internal class CommandYard {
    private val roof = Path().apply { moveTo(-8f, 0f); lineTo(62f, -38f); lineTo(132f, 0f); close() }
    private val hull = Path().apply { moveTo(0f, 0f); quadraticTo(60f, 15f, 120f, 0f); quadraticTo(60f, 4f, 0f, 0f); close() }
    private val flag = Path()
    private var fade: Brush? = null
    private var fadeAt = -1f

    /**
     * @param horizon where the ground begins
     * @param left the left, [right] the right and [bottom] the lower edge of the canvas, in design units
     */
    fun draw(scope: DrawScope, horizon: Float, left: Float, right: Float, bottom: Float, timeMs: Long) = with(scope) {
        val drift = (timeMs % 90_000L) / 90_000f
        cloud(left + (right - left + 80f) * drift - 40f, 46f, 1f)
        cloud(left + (right - left + 80f) * ((drift + 0.55f) % 1f) - 40f, 74f, 0.7f)
        translate(0f, horizon) {
            var x = left + 10f
            var i = 0
            while (x < right + 30f) {
                drawCircle(FarTrees, 17f + (i * 7 % 13), Offset(x, -6f))
                x += 34f
                i++
            }
            boathouse()
            fence(left, right)
            racks()
            flagpole(timeMs)
        }
        drawRect(Gravel, Offset(left, horizon), Size(right - left, bottom - horizon))
        drawRect(Grass, Offset(left, horizon), Size(right - left, 14f))
        // the path of the parade ground, lighter towards the front
        drawOval(GravelLight, Offset(-40f, horizon + (bottom - horizon) * 0.45f), Size(420f, (bottom - horizon) * 0.7f))
        var x = left + 6f
        var i = 0
        while (x < right) {
            tuft(x, horizon + 13f + (i % 3) * 2f)
            drawCircle(Pebble, 2.2f, Offset(x + 17f, horizon + 34f + (i * 37 % 90)))
            x += 31f
            i++
        }
        // the right edge goes over into the colour beside the scene
        if (fadeAt != right) {
            fadeAt = right
            fade = Brush.horizontalGradient(listOf(Color(0x00FFF1DE), Color(0xFFFFF1DE)), startX = right - 34f, endX = right)
        }
        drawRect(fade!!, Offset(right - 34f, -60f), Size(34f, bottom + 60f))
    }

    private fun DrawScope.cloud(x: Float, y: Float, k: Float) {
        drawCircle(Cloud, 11f * k, Offset(x, y))
        drawCircle(Cloud, 16f * k, Offset(x + 16f * k, y - 5f * k))
        drawCircle(Cloud, 12f * k, Offset(x + 34f * k, y))
        drawRoundRect(Cloud, Offset(x - 8f * k, y), Size(52f * k, 11f * k), CornerRadius(6f * k, 6f * k))
    }

    private fun DrawScope.boathouse() = translate(236f, -46f) {
        drawRect(Wall, Offset(0f, 0f), Size(124f, 50f))
        drawPath(roof, Roof)
        drawRoundRect(Door, Offset(14f, 14f), Size(40f, 36f), CornerRadius(18f, 18f))
        drawRoundRect(Door, Offset(70f, 14f), Size(40f, 36f), CornerRadius(18f, 18f))
        drawCircle(Door, 7f, Offset(62f, -16f))
    }

    private fun DrawScope.fence(left: Float, right: Float) {
        drawRect(Fence, Offset(left, -10f), Size(right - left, 3f))
        var x = left + 4f
        while (x < right) {
            drawRoundRect(Fence, Offset(x, -18f), Size(5f, 20f), CornerRadius(2.5f, 2.5f))
            x += 24f
        }
    }

    private fun DrawScope.racks() = translate(402f, -40f) {
        drawRect(Wood, Offset(10f, -4f), Size(6f, 46f))
        drawRect(Wood, Offset(104f, -4f), Size(6f, 46f))
        translate(0f, 2f) { drawPath(hull, HullRed) }
        translate(0f, 17f) { drawPath(hull, HullBlue) }
        translate(0f, 32f) { drawPath(hull, HullGold) }
    }

    private fun DrawScope.flagpole(timeMs: Long) {
        drawLine(Wood, Offset(546f, 6f), Offset(546f, -92f), 4f, StrokeCap.Round)
        drawCircle(HullGold, 4f, Offset(546f, -94f))
        val w = sin((timeMs % 2400L) / 2400f * 2f * PI.toFloat()) * 4f
        flag.rewind()
        flag.moveTo(544f, -90f)
        flag.quadraticTo(530f, -90f + w, 512f, -86f - w)
        flag.lineTo(512f, -68f - w)
        flag.quadraticTo(530f, -72f + w, 544f, -70f)
        flag.close()
        drawPath(flag, Flag)
    }

    private fun DrawScope.tuft(x: Float, y: Float) {
        drawLine(GrassDark, Offset(x, y), Offset(x - 3f, y - 7f), 2f, StrokeCap.Round)
        drawLine(GrassDark, Offset(x, y), Offset(x + 1f, y - 9f), 2f, StrokeCap.Round)
        drawLine(GrassDark, Offset(x, y), Offset(x + 5f, y - 6f), 2f, StrokeCap.Round)
    }
}
