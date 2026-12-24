package nl.ergobuddy.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette

/** The colours of the members: all light, so that the letters in ink stay readable on every one. */
internal val memberColours = listOf(
    Color(0xFF8FCBFF), Color(0xFFFFD24D), Color(0xFF5FD6A6), Color(0xFFF5A3C0), Color(0xFFC9A7F0), Color(0xFFFF9A4A),
    Color(0xFFA9DCC0), Color(0xFFFFC2A8), Color(0xFF9FD3FF), Color(0xFFE8D37A), Color(0xFFB8E0A0),
)

/** Somebody whose letters have not arrived: no letters and no colour, never a guess. */
internal val noColour = Color(0xFFE3D6BD)

internal fun Modifier.backgroundWhite(): Modifier = background(Color.White)

/** The two letters of a member in their colour; a plain dot while the letters are not known. */
@Composable
internal fun MemberDot(letters: String?, colour: Int?, size: Dp = 36.dp, textSize: Int = 14) {
    val background = if (letters != null && colour != null) memberColours[colour % memberColours.size] else noColour
    Box(Modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        if (letters != null) Txt(letters, textSize, weight = FontWeight.Bold, maxLines = 1)
        else Box(Modifier.size(size / 5).clip(CircleShape).background(Palette.ink))
    }
}
