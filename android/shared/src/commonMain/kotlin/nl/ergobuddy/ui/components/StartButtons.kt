package nl.ergobuddy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The two buttons at the bottom of a workout page and of the start page of a game: "Start solo" and "Start groep". No [onGroup] = no group button (groups
 * are not built in). Without a linked account ([groupLinked] false) "Start groep" stays tappable, with a lock instead of the people icon and one line above
 * the buttons; the group page then explains how to link. "Start solo" is never disabled by this bar ([soloEnabled] is for a page that is not ready yet,
 * such as a target time that is not filled in). From a text size of about 150 % the buttons stand under each other, solo above group.
 */
@Composable
fun StartButtons(onSolo: () -> Unit, onGroup: (() -> Unit)?, soloEnabled: Boolean = true, groupLinked: Boolean = true) {
    val stacked = LocalDensity.current.fontScale >= 1.5f
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Palette.card).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onGroup != null && !groupLinked) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlyphIcon(Glyph.LOCK, 14.dp, Palette.mute)
                Muted(stringResource(Res.string.start_group_needs_account), size = 12)
            }
        }
        val solo: @Composable (Modifier) -> Unit = { m ->
            PillButton(stringResource(Res.string.start_solo), onSolo, m, ButtonStyle.PRIMARY, icon = Glyph.PLAY, enabled = soloEnabled, height = 56.dp)
        }
        val group: @Composable (Modifier) -> Unit = { m ->
            onGroup?.let { PillButton(stringResource(Res.string.start_group), it, m, ButtonStyle.OUTLINE, icon = if (groupLinked) Glyph.USER else Glyph.LOCK, height = 56.dp) }
        }
        if (stacked) {
            solo(Modifier.fillMaxWidth())
            group(Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                solo(Modifier.weight(1.4f))
                if (onGroup != null) group(Modifier.weight(1f))
            }
        }
    }
}
