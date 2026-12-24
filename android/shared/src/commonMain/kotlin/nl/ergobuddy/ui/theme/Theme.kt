package nl.ergobuddy.ui.theme

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ubuntu_bold
import nl.ergobuddy.shared.resources.ubuntu_medium
import nl.ergobuddy.shared.resources.ubuntu_regular
import org.jetbrains.compose.resources.Font

/** Colours of the chosen design (ronde 4, "Totaalband"): warm cream background, white cards, dark navy ink. */
object Palette {
    val bg = Color(0xFFFFF1DE)
    val ink = Color(0xFF1F1B3A)
    val mute = Color(0xFF6F6A8C)
    val good = Color(0xFF11A05A)
    val low = Color(0xFF2B6EF2)
    val high = Color(0xFFE8472B)
    val softIn = Color(0xFFD6F3E3)
    val softLow = Color(0xFFD9E6FF)
    val softHigh = Color(0xFFFFDCD4)
    val accent = Color(0xFFFFC84A)
    val dark = Color(0xFF1F1B3A)
    val darkMute = Color(0xFFD9D3EE)
    val card = Color.White
    val subtle = Color(0xFF5B5675)
    val shadow = Color(0xFF5A3C14)
    val tlDone = Color(0xFFC9C2DD)
    val tlTodo = Color(0xFFE6DCC6)
    val tlCurBg = Color(0xFFBFE6CF)
    val neutralArc = Color(0xFFE9E4F5)
    /** The light target band of a rest on the gauge: calm blue, never green or red. */
    val calmBand = Color(0xFF8FB8E8)
    val field = Color(0xFFFBF6EC)
    val fieldBorder = Color(0xFFEBDFC6)
    val chip = Color(0xFFEDE5D3)
    val line = Color(0xFFF0E8D8)
    val warn = Color(0xFFFFF0C7)
    val zone6 = Color(0xFFA24BD6)
    val zones = listOf(Color(0xFF8FCBFF), Color(0xFF5FD6A6), Color(0xFFFFD24D), Color(0xFFFF9A4A), Color(0xFFEE4B4B))
    /** Zone colours Z1..Z6 (power uses all six, heart rate the first five). */
    val zones6 get() = zones + zone6
}

/** False when the system animations are switched off: celebrations and decorative motion then show a still picture. */
val LocalAnimationsEnabled = compositionLocalOf { true }

/** Scale from design pixels (the design is 1200x540) to dp. */
val LocalDesignScale = compositionLocalOf { 1f }

@Composable
fun du(x: Float): Dp = (x * LocalDesignScale.current).dp

@Composable
fun su(x: Float): TextUnit {
    val d = du(x)
    return with(LocalDensity.current) { d.toSp() }
}

/** Positions a child at design coordinates inside a Box, optionally with a fixed size. */
@Composable
fun Modifier.at(x: Float, y: Float, w: Float? = null, h: Float? = null): Modifier {
    var m = this.offset(du(x), du(y))
    if (w != null) m = m.width(du(w))
    if (h != null) m = m.height(du(h))
    return m
}

@Composable
fun ubuntu(): FontFamily = FontFamily(
    Font(Res.font.ubuntu_regular, FontWeight.Normal),
    Font(Res.font.ubuntu_medium, FontWeight.Medium),
    Font(Res.font.ubuntu_bold, FontWeight.Bold),
)

val LocalFont = compositionLocalOf<FontFamily> { FontFamily.Default }

/**
 * Text in design pixels. Digits are always tabular (`tnum`), so changing numbers do not jitter. The line box is exactly [size] * [lineHeight] with the
 * text centred in it, which is how the design (CSS) lays it out.
 */
@Composable
fun DText(
    text: String,
    size: Float,
    modifier: Modifier = Modifier,
    color: Color = Palette.ink,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
    lineHeight: Float = size * 1.15f,
    letterSpacing: Float = 0f,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        textAlign = align,
        style = TextStyle(
            fontFamily = LocalFont.current,
            fontWeight = weight,
            fontSize = su(size),
            lineHeight = su(lineHeight),
            letterSpacing = su(letterSpacing),
            fontFeatureSettings = "tnum",
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        ),
    )
}

/** Theme wrapper: provides the font and the design scale. */
@Composable
fun ErgoTheme(scale: Float, content: @Composable () -> Unit) {
    val font = ubuntu()
    CompositionLocalProvider(LocalFont provides font, LocalDesignScale provides scale) {
        MaterialTheme { content() }
    }
}

/** WCAG contrast ratio between two colours (1 to 21). */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** The text colour with the best contrast on [background]: the app's dark ink, black or white. */
fun onZoneColor(background: Color): Color = listOf(Palette.ink, Color.Black, Color.White).maxBy { contrastRatio(it, background) }
