package nl.ergobuddy.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.app.glyph
import nl.ergobuddy.ui.app.label
import nl.ergobuddy.ui.app.settingsPages
import nl.ergobuddy.ui.components.GlyphIcon
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The settings pages as chips at the top of the settings content (landscape, where the rail has no room for them). The row scrolls sideways, so every
 * page can always be reached, also on a narrow landscape screen or with a large font.
 */
@Composable
fun SettingsChips(page: SettingsPage, onPage: (SettingsPage) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (p in settingsPages(LocalAccountAvailable.current, nl.ergobuddy.ui.components.LocalLanguageControl.current.available)) {
            val on = p == page
            Row(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) Palette.dark else Color.White).clickable { onPage(p) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlyphIcon(p.glyph(), 18.dp, if (on) Color.White else Palette.ink)
                Txt(stringResource(p.label()), 14, weight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color.White else Palette.ink, maxLines = 1)
            }
        }
    }
}
