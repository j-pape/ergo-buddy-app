package nl.ergobuddy.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** Title block of a main screen; on portrait it has a "‹ Instellingen"-style link above it, and an optional action button on the right. */
@Composable
fun PageHeader(
    title: String,
    subtitle: String?,
    landscape: Boolean,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        if (!landscape && onBack != null && backLabel != null) {
            Row(Modifier.clip(CircleShape).noIndicationClick(onBack).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.CHEVRON_LEFT, 13.dp, Palette.mute)
                Muted(backLabel, Modifier.padding(start = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title(title, size = if (landscape) 28 else 26)
                if (subtitle != null) Muted(subtitle, size = 13)
            }
            action?.invoke()
        }
    }
}

/** Scrollable page body. */
@Composable
fun PageBody(modifier: Modifier = Modifier, bottom: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    if (bottom == null) {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
    } else {
        // the main button(s) stay in view at the bottom, the page scrolls above them
        Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { bottom() }
        }
    }
}

/** Two cards next to each other in landscape, stacked in portrait. */
@Composable
fun TwoPane(landscape: Boolean, leftWeight: Float = 1f, rightWeight: Float = 1f, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    if (landscape) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(leftWeight)) { left() }
            Box(Modifier.weight(rightWeight)) { right() }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { left(); right() }
    }
}

/** A modal card in the middle of the screen: at most [maxWidth] (380 dp) wide, never wider than the screen, above the keyboard and clear of the system bars. */
@Composable
fun ModalCard(onDismiss: () -> Unit, maxWidth: androidx.compose.ui.unit.Dp = 380.dp, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = maxWidth).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(androidx.compose.ui.graphics.Color.White).heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(22.dp)) { content() }
        }
    }
}

/**
 * A one-field edit dialog. [validate] returns an error text (or null when the text is acceptable); Save is only enabled when it returns null.
 */
@Composable
fun EditValueDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    unit: String? = null,
    numeric: Boolean = true,
    hint: String? = null,
    validate: @Composable (String) -> String? = { null },
    /** An empty field can be saved: it clears an optional value. */
    allowBlank: Boolean = false,
    /** The text is selected when the field gets focus, so that typing replaces it (a number always does). */
    selectAll: Boolean = numeric,
) {
    var text by remember { mutableStateOf(initial) }
    val error = validate(text)
    ModalCard(onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(title, 18, weight = FontWeight.Bold)
            Field("", text, { text = it }, unit = unit, numeric = numeric, highlighted = true, error = error != null && text.isNotBlank(), selectAllOnFocus = selectAll)
            if (hint != null) Muted(hint)
            if (error != null && text.isNotBlank()) Txt(error, 12, color = Palette.high)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), onDismiss, style = ButtonStyle.OUTLINE, height = 40.dp)
                PillButton(stringResource(Res.string.save), { onSave(text) }, enabled = error == null && (allowBlank || text.isNotBlank()), height = 40.dp)
            }
        }
    }
}

/** Pill with a value and a pencil, the design's way to say "tap to edit". */
@Composable
fun EditPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(Palette.field).noIndicationClick(onClick).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Txt(text, 14, weight = FontWeight.Bold, maxLines = 1)
        GlyphIcon(Glyph.PENCIL, 12.dp, Palette.mute)
    }
}

internal fun settingsSubtitle(page: SettingsPage): org.jetbrains.compose.resources.StringResource = when (page) {
    SettingsPage.PROFILE -> Res.string.set_profile_sub
    SettingsPage.ZONES -> Res.string.set_zones_sub
    SettingsPage.POWER -> Res.string.set_power_sub
    SettingsPage.LANGUAGE -> Res.string.set_language_sub
    SettingsPage.DEVICES -> Res.string.set_devices_sub
    SettingsPage.ACCOUNT -> Res.string.set_account_sub
    SettingsPage.PRIVACY -> Res.string.set_privacy_sub
    SettingsPage.SHARE -> Res.string.set_share_sub
    SettingsPage.ABOUT -> Res.string.set_about_sub
}
