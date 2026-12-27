package nl.ergobuddy.ui.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette

/** Which game a picture tile shows. */
enum class GamePicture(val tint: Color) {
    RACE(Color(0xFFFFC84A)),
    SLINGSHOT(Color(0xFF8ECBFF)),
    BINGO(Color(0xFFFF9A4A)),
    CLIMB(Color(0xFFB9D99A)),
    DIVE(Color(0xFF6FB4EE)),
    TUG(Color(0xFF8FCBFF)),
    COMMAND(Color(0xFFFF9A4A)),
}

/** The picture tile of a game on its card: a rounded square in the colour of the game with an ink edge, and the picture drawn as shapes in it. */
@Composable
fun GameTile(picture: GamePicture, size: Dp = 64.dp, modifier: Modifier = Modifier) {
    // the icons of 0.7.0 are drawn with their own coloured frame
    val icon: (androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit)? = when (picture) {
        GamePicture.CLIMB -> { { with(GameIcons) { climb() } } }
        GamePicture.DIVE -> { { with(GameIcons) { dive() } } }
        GamePicture.TUG -> { { with(GameIcons) { tug() } } }
        GamePicture.COMMAND -> { { with(GameIcons) { command() } } }
        else -> null
    }
    if (icon != null) {
        Canvas(modifier.size(size).clearAndSetSemantics { }) { icon() }
        return
    }
    val shape = RoundedCornerShape(size * 0.25f)
    Box(modifier.size(size).clip(shape).background(picture.tint).border(size * 0.04f, Palette.ink, shape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        when (picture) {
            GamePicture.RACE -> Flag(size)
            GamePicture.SLINGSHOT -> Slingshot(size)
            GamePicture.BINGO -> Ball(size)
            else -> Unit
        }
    }
}

/** A chequered flag on a pole above a boat on blue water. */
@Composable
private fun Flag(size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val ink = Palette.ink
        val w = s * 0.05f
        // the water at the bottom, in two blues
        drawRect(Color(0xFF3F8CE0), Offset(0f, s * 0.74f), Size(s, s * 0.26f))
        drawRect(Color(0xFF6FB3F2), Offset(0f, s * 0.74f), Size(s, s * 0.06f))
        // the boat: a slim red hull with an orange oar
        val hull = Path().apply {
            moveTo(s * 0.14f, s * 0.72f); quadraticTo(s * 0.5f, s * 0.8f, s * 0.86f, s * 0.7f); quadraticTo(s * 0.5f, s * 0.76f, s * 0.14f, s * 0.72f); close()
        }
        drawPath(hull, Color(0xFFE2552B))
        drawPath(hull, ink, style = Stroke(w * 0.6f))
        drawLine(Color(0xFFFF9A4A), Offset(s * 0.4f, s * 0.64f), Offset(s * 0.3f, s * 0.82f), w * 0.8f, StrokeCap.Round)
        // the flag on its pole: 4 x 3 squares in an inked frame
        drawLine(ink, Offset(s * 0.3f, s * 0.1f), Offset(s * 0.3f, s * 0.68f), w, StrokeCap.Round)
        val left = s * 0.33f; val top = s * 0.12f; val cell = s * 0.11f
        drawRect(Color.White, Offset(left, top), Size(cell * 4, cell * 3))
        for (r in 0 until 3) for (c in 0 until 4) if ((r + c) % 2 == 0) drawRect(ink, Offset(left + c * cell, top + r * cell), Size(cell, cell))
        drawRect(ink, Offset(left, top), Size(cell * 4, cell * 3), style = Stroke(w * 0.7f))
    }
}

/** A catapult: grass, the wooden fork with red elastic, and the stone with a face between the bands. */
@Composable
private fun Slingshot(size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val ink = Palette.ink
        val wood = Color(0xFF9A5B2E)
        val band = Color(0xFFE2252B)
        drawRect(Color(0xFF58B85A), Offset(0f, s * 0.82f), Size(s, s * 0.18f))
        val stem = Path().apply { moveTo(s * 0.44f, s * 0.58f); lineTo(s * 0.56f, s * 0.58f); lineTo(s * 0.56f, s * 0.86f); lineTo(s * 0.44f, s * 0.86f); close() }
        drawPath(stem, wood)
        drawLine(wood, Offset(s * 0.5f, s * 0.6f), Offset(s * 0.24f, s * 0.18f), s * 0.11f, StrokeCap.Round)
        drawLine(wood, Offset(s * 0.5f, s * 0.6f), Offset(s * 0.76f, s * 0.18f), s * 0.11f, StrokeCap.Round)
        drawLine(band, Offset(s * 0.24f, s * 0.18f), Offset(s * 0.5f, s * 0.42f), s * 0.06f, StrokeCap.Round)
        drawLine(band, Offset(s * 0.76f, s * 0.18f), Offset(s * 0.5f, s * 0.42f), s * 0.06f, StrokeCap.Round)
        drawCircle(Color(0xFF8A8CA8), s * 0.17f, Offset(s * 0.5f, s * 0.42f))
        drawCircle(ink, s * 0.17f, Offset(s * 0.5f, s * 0.42f), style = Stroke(s * 0.035f))
        drawCircle(Color.White, s * 0.035f, Offset(s * 0.45f, s * 0.4f))
        drawCircle(Color.White, s * 0.035f, Offset(s * 0.55f, s * 0.4f))
        drawCircle(ink, s * 0.018f, Offset(s * 0.46f, s * 0.4f))
        drawCircle(ink, s * 0.018f, Offset(s * 0.56f, s * 0.4f))
    }
}

/** Three bingo balls in different colours with their numbers, overlapping. */
@Composable
private fun Ball(size: Dp) {
    val balls = listOf(
        Triple(Color(0xFFE2252B), "7", Offset(0.31f, 0.62f)),
        Triple(Color(0xFF2F78E8), "24", Offset(0.69f, 0.62f)),
        Triple(Color(0xFF2FA85A), "51", Offset(0.5f, 0.32f)),
    )
    Box(Modifier.size(size)) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            for ((color, _, at) in balls) {
                val c = Offset(s * at.x, s * at.y)
                drawCircle(Palette.ink, s * 0.24f, c)
                drawCircle(color, s * 0.2f, c)
                drawCircle(Color.White, s * 0.1f, c)
                drawCircle(Color.White.copy(alpha = 0.9f), s * 0.035f, Offset(c.x - s * 0.08f, c.y - s * 0.09f))
            }
        }
        for ((_, number, at) in balls) {
            Box(Modifier.size(size), contentAlignment = Alignment.TopStart) {
                Txt(
                    number, 0, Modifier.offset(size * at.x - size * 0.1f, size * at.y - size * 0.09f).size(size * 0.2f, size * 0.18f), FontWeight.Bold, Palette.ink,
                    androidx.compose.ui.text.style.TextAlign.Center, sizeSp = size.value * 0.13f,
                )
            }
        }
    }
}
