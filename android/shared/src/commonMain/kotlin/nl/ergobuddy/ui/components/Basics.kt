package nl.ergobuddy.ui.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette

/** True when the screen is wider than tall: the shell uses a left rail and two panes, otherwise a bottom bar and one column. */
val LocalLandscape = compositionLocalOf { true }

/** Provides [LocalLandscape] from the available size. */
@Composable
fun AdaptiveBox(modifier: Modifier = Modifier, content: @Composable (landscape: Boolean) -> Unit) {
    BoxWithConstraints(modifier) {
        val landscape = maxWidth > maxHeight
        CompositionLocalProvider(LocalLandscape provides landscape) { content(landscape) }
    }
}

/**
 * Content that keeps its state when it moves to another place in the layout, which is what turning the phone does when portrait and landscape arrange the
 * same pieces differently (`if (landscape) Row { a(); b() } else Column { a(); b() }`): without this, everything typed in `a` or `b` is lost on the turn.
 * Call the returned function in each branch instead of the content itself.
 */
@Composable
fun rememberMovable(content: @Composable () -> Unit): @Composable () -> Unit {
    val latest = androidx.compose.runtime.rememberUpdatedState(content)
    return remember { androidx.compose.runtime.movableContentOf { latest.value() } }
}

/** Text in the app's font with tabular digits; [size] in sp. */
@Composable
fun Txt(
    text: String,
    size: Int = 14,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    color: Color = Palette.ink,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: Float = 1.25f,
    decoration: androidx.compose.ui.text.style.TextDecoration? = null,
    /** Exact size in sp when [size] (whole sp) is not fine enough. */
    sizeSp: Float? = null,
) {
    val fs = sizeSp ?: size.toFloat()
    Text(
        text = text, modifier = modifier, color = color, textAlign = align, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontFamily = LocalFont.current, fontWeight = weight, fontSize = fs.sp, lineHeight = (fs * lineHeight).sp, fontFeatureSettings = "tnum", textDecoration = decoration,
        ),
    )
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: Int = 26) = Txt(text, size, modifier, FontWeight.Bold)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 12, align: TextAlign = TextAlign.Start) = Txt(text, size, modifier, color = Palette.mute, align = align)

/** White rounded card. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    color: Color = Palette.card,
    radius: Dp = 20.dp,
    padding: PaddingValues = PaddingValues(18.dp),
    border: BorderStroke? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    var m = modifier.shadow(3.dp, shape, ambientColor = Palette.shadow.copy(alpha = 0.25f), spotColor = Palette.shadow.copy(alpha = 0.25f)).clip(shape).background(color)
    if (border != null) m = m.border(border, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(padding), content = content)
}

enum class ButtonStyle { PRIMARY, DARK, OUTLINE, DANGER, DANGER_OUTLINE, ACCENT, GHOST }

/** Pill-shaped button; [icon] is drawn before the text, [trailingIcon] after it. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.DARK,
    icon: Glyph? = null,
    trailingIcon: Glyph? = null,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    /** Shows a spinner instead of the icon (the action is in progress). */
    busy: Boolean = false,
) {
    val (styleBg, styleFg, styleBorder) = when (style) {
        ButtonStyle.PRIMARY -> Triple(Palette.good, Color.White, null)
        ButtonStyle.DARK -> Triple(Palette.dark, Color.White, null)
        ButtonStyle.OUTLINE -> Triple(Color.White, Palette.ink, Palette.ink)
        ButtonStyle.DANGER -> Triple(Palette.high, Color.White, null)
        ButtonStyle.DANGER_OUTLINE -> Triple(Color.White, Palette.high, Palette.high)
        ButtonStyle.ACCENT -> Triple(Palette.accent, Palette.ink, null)
        ButtonStyle.GHOST -> Triple(Color.Transparent, Palette.subtle, null)
    }
    // a disabled button is a flat beige pill with dark grey text (readable: about 5:1), not a faded copy of its colour
    val bg = if (enabled) styleBg else if (style == ButtonStyle.GHOST) Color.Transparent else Color(0xFFE6DEC9)
    val fg = if (enabled) styleFg else Palette.subtle
    val border = if (enabled) styleBorder else null
    val alpha = 1f
    var m = modifier.heightIn(min = height).clip(CircleShape).background(bg.copy(alpha = bg.alpha * alpha))
    if (border != null) m = m.border(BorderStroke(1.5.dp, border.copy(alpha = alpha)), CircleShape)
    Row(
        m.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) BusySpinner(16.dp, fg.copy(alpha = alpha)) else if (icon != null) GlyphIcon(icon, 16.dp, fg)
        // a long label takes a second line instead of being cut off
        Txt(text, 14, Modifier, FontWeight.Bold, fg.copy(alpha = alpha), TextAlign.Center, maxLines = 3)
        if (trailingIcon != null) GlyphIcon(trailingIcon, 16.dp, fg)
    }
}

/** Text-only "Terug"-style button. */
@Composable
fun BackLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlyphIcon(Glyph.CHEVRON_LEFT, 16.dp, Palette.subtle)
        Txt(text, 14, weight = FontWeight.Medium, color = Palette.subtle)
    }
}

/** Two or more exclusive options in a pill-shaped track. */
@Composable
fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(Palette.field).border(1.5.dp, Palette.fieldBorder, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 34.dp).clip(CircleShape).background(if (on) Palette.dark else Color.Transparent)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { Txt(label, 13, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), if (on) FontWeight.Bold else FontWeight.Medium, if (on) Color.White else Palette.mute, TextAlign.Center, maxLines = 2) }
        }
    }
}

/** Small rounded label ("Later", "Op dit toestel"). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, bg: Color = Palette.chip, fg: Color = Palette.subtle) {
    Box(modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 3.dp)) { Txt(text, 11, weight = FontWeight.Medium, color = fg, maxLines = 2) }
}

/** The "Z3" chip of a zone. */
@Composable
fun ZoneChip(label: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.width(34.dp).height(26.dp).clip(RoundedCornerShape(8.dp)).background(color).border(2.dp, Palette.ink, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Txt(label, 12, weight = FontWeight.Bold)
    }
}

/** "Over jou  ▬ ▬ ▬  1/3": done steps green, current dark, rest grey. */
@Composable
fun StepIndicator(label: String, step: Int, total: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(label, 13, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 1..total) {
                val c = when { i < step -> Palette.good; i == step -> Palette.dark; else -> Palette.tlTodo }
                Box(Modifier.width(if (total > 3) 20.dp else 34.dp).height(6.dp).clip(CircleShape).background(c))
            }
        }
        Txt("$step/$total", 13, color = Palette.mute, maxLines = 1)
    }
}

/** A labelled numeric or text input in the design's field style; [unit] is shown on the right. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    unit: String? = null,
    numeric: Boolean = false,
    highlighted: Boolean = false,
    error: Boolean = false,
    leading: Glyph? = null,
    /** Selects the whole text when the field gets focus, so typing replaces the old value (number fields in the edit dialogs). */
    selectAllOnFocus: Boolean = false,
) {
    var tfv by remember { mutableStateOf(TextFieldValue(value)) }
    // the tap that gives the field focus also places the cursor (press and release): those first selection-only changes must not undo the select-all
    var keepSelection by remember { mutableStateOf(0) }
    if (tfv.text != value) tfv = TextFieldValue(value, TextRange(value.length))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Muted(label)
        val borderColor = when { error -> Palette.high; highlighted -> Palette.ink; else -> Palette.fieldBorder }
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).background(if (highlighted) Color.White else Palette.field)
                .border(if (highlighted || error) 2.dp else 1.5.dp, borderColor, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leading != null) GlyphIcon(leading, 16.dp, Palette.mute)
            BasicTextField(
                value = tfv,
                onValueChange = { nv ->
                    if (keepSelection > 0 && nv.text == tfv.text) { keepSelection--; tfv = tfv.copy(selection = TextRange(0, tfv.text.length)) }
                    else { keepSelection = 0; tfv = nv; if (nv.text != value) onChange(nv.text) }
                },
                singleLine = true,
                modifier = Modifier.weight(1f).onFocusChanged { if (selectAllOnFocus && it.isFocused) { keepSelection = 2; tfv = tfv.copy(selection = TextRange(0, tfv.text.length)) } },
                textStyle = TextStyle(fontFamily = LocalFont.current, fontSize = 17.sp, color = Palette.ink),
                cursorBrush = SolidColor(Palette.ink),
                keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            )
            if (unit != null) Txt(unit, 13, color = Palette.mute)
        }
    }
}

@Composable
fun RowScope.Spacer1() = Spacer(Modifier.weight(1f))

@Composable
fun ColumnScope.Spacer1() = Spacer(Modifier.weight(1f))

fun Modifier.noIndicationClick(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** An on/off switch: a 48 dp high touch target around a green track with a white knob. */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).checkable(checked, onChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(56.dp).height(32.dp).clip(CircleShape).background(if (checked) Palette.good else Palette.mute).padding(3.dp)) {
            Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).size(26.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun Modifier.checkable(checked: Boolean, onChange: (Boolean) -> Unit): Modifier =
    this.toggleable(
        value = checked, interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
        role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange,
    )
