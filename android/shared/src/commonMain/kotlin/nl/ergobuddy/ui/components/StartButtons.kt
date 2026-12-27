package nl.ergobuddy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * How far the page around the start bar is padded (including the safe area of the device): the bar reaches over that padding to the edges of the
 * screen, as drawn, and keeps its buttons inside the padding. Zero where the page has no padding.
 */
data class BarBleed(val start: Dp = 0.dp, val end: Dp = 0.dp, val bottom: Dp = 0.dp)

val LocalBarBleed = compositionLocalOf { BarBleed() }

/**
 * The two buttons at the bottom of a workout page and of the start page of a game: "Start solo" and "Start groep". No [onGroup] = no group button (groups
 * are not built in). Without a linked account ([groupLinked] false) "Start groep" stays tappable, with a lock instead of the people icon and one line with
 * the reason. "Start solo" is never disabled by this bar ([soloEnabled] is for a page that is not ready yet, such as a target time that is not filled in).
 * From a text size of about 150 % the buttons stand under each other in portrait; in [landscape] they stay side by side and the reason sits next to them.
 */
@Composable
fun StartButtons(onSolo: () -> Unit, onGroup: (() -> Unit)?, soloEnabled: Boolean = true, groupLinked: Boolean = true, landscape: Boolean = false) {
    val stacked = LocalDensity.current.fontScale >= 1.5f && !landscape
    val bleed = LocalBarBleed.current
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val side = if (bleed.start > 0.dp || bleed.end > 0.dp) null else 14.dp
    Column(
        Modifier.fillMaxWidth().extendBy(bleed).clip(shape).background(Palette.card)
            .padding(start = side ?: bleed.start, end = side ?: bleed.end, top = 10.dp, bottom = if (bleed.bottom > 0.dp) (bleed.bottom - 4.dp).coerceAtLeast(10.dp) else 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // in landscape at large text the reason leaves the bar (it would take more than half of the height): the page shows it, see [GroupLockHint]
        val reason = onGroup != null && !groupLinked && !hintOnPage(landscape)
        val hint: @Composable (Modifier) -> Unit = { m ->
            Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlyphIcon(Glyph.LOCK, 14.dp, Palette.mute)
                Muted(stringResource(Res.string.start_group_needs_account), size = 12)
            }
        }
        val solo: @Composable (Modifier) -> Unit = { m ->
            PillButton(stringResource(Res.string.start_solo), onSolo, m, ButtonStyle.PRIMARY, icon = Glyph.PLAY, enabled = soloEnabled, height = 56.dp)
        }
        val group: @Composable (Modifier) -> Unit = { m ->
            onGroup?.let { PillButton(stringResource(Res.string.start_group), it, m, ButtonStyle.OUTLINE, icon = if (groupLinked) Glyph.PEOPLE else Glyph.LOCK, height = 56.dp) }
        }
        if (stacked) {
            if (reason) hint(Modifier)
            solo(Modifier.fillMaxWidth())
            group(Modifier.fillMaxWidth())
        } else if (landscape) {
            // one row: the reason (if any) takes what the buttons leave
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (reason) hint(Modifier.weight(1f))
                solo(Modifier.weight(if (reason) 0.8f else 1.2f))
                if (onGroup != null) group(Modifier.weight(if (reason) 0.7f else 1f))
            }
        } else {
            if (reason) hint(Modifier)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                solo(Modifier.weight(1.2f))
                if (onGroup != null) group(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun hintOnPage(landscape: Boolean): Boolean = landscape && LocalDensity.current.fontScale >= 1.5f

/** The reason for the lock on "Start groep" that the bar leaves to the page in landscape at large text: put it at the end of the page content. */
@Composable
fun GroupLockHint(onGroup: (() -> Unit)?, groupLinked: Boolean, landscape: Boolean) {
    if (onGroup == null || groupLinked || !hintOnPage(landscape)) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlyphIcon(Glyph.LOCK, 14.dp, Palette.mute)
        Muted(stringResource(Res.string.start_group_needs_account), size = 12)
    }
}

/** Reaches over the padding of the page: wider by [BarBleed.start] and [BarBleed.end], and down over [BarBleed.bottom], without taking more room in the layout. */
private fun Modifier.extendBy(bleed: BarBleed): Modifier = if (bleed == BarBleed()) this else this.layout { measurable, constraints ->
    val s = bleed.start.roundToPx(); val e = bleed.end.roundToPx(); val b = bleed.bottom.roundToPx()
    val width = constraints.maxWidth + s + e
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, (placeable.height - b).coerceAtLeast(0)) { placeable.place(-s, 0) }
}

/** The page around a start page of a game: padded inside the safe area, with the start bar reaching to the edges of the screen. */
@Composable
fun BarPage(content: @Composable () -> Unit) {
    val ins = appInsets().safeDrawing.asPaddingValues()
    val dir = androidx.compose.ui.unit.LayoutDirection.Ltr
    val bleed = BarBleed(16.dp + ins.calculateLeftPadding(dir), 16.dp + ins.calculateRightPadding(dir), 14.dp + ins.calculateBottomPadding())
    CompositionLocalProvider(LocalBarBleed provides bleed) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().padding(ins).padding(horizontal = 16.dp, vertical = 14.dp),
        ) { content() }
    }
}

