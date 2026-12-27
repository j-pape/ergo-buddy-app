package nl.ergobuddy.ui.game.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.frame_time_left
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** The accent of the last minute: a deep amber that reads on sky, water and cave alike. */
internal val TimeAccent = Color(0xFFC25E00)

/**
 * The time left, the same in every game of the frame: top right in the scene, with "NOG" above it, as large as the biggest figure of a game (the height of Bergop).
 * In the last minute it takes the accent colour, in the last ten seconds it grows. On a light panel so that it reads on every background.
 */
@Composable
fun FrameTimeLeft(leftMs: Long, s: Float, modifier: Modifier = Modifier) {
    val sec = ((leftMs + 999) / 1000).toInt().coerceAtLeast(0)
    val colour = if (sec <= 60) TimeAccent else Palette.ink
    val size = if (sec <= 10) 64f else 52f
    Column(
        modifier.clip(RoundedCornerShape((14 * s).dp)).background(Color(0xD9FFFFFF)).padding(horizontal = (12 * s).dp, vertical = (2 * s).dp),
        horizontalAlignment = Alignment.End,
    ) {
        GameText(stringResource(Res.string.frame_time_left), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
        GameText("${sec / 60}:${(sec % 60).toString().padStart(2, '0')}", size, s, weight = FontWeight.Bold, color = colour)
    }
}
