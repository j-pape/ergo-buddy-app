package nl.ergobuddy.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import nl.ergobuddy.ui.components.appInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.AdaptiveBox
import nl.ergobuddy.ui.components.AppMark
import nl.ergobuddy.ui.components.Badge
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.GlyphIcon
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private fun NavItem.glyph() = when (this) {
    NavItem.DASHBOARD -> Glyph.HOME
    NavItem.WORKOUTS -> Glyph.LIST
    NavItem.SCHEMA -> Glyph.CALENDAR
    NavItem.HISTORY -> Glyph.CHART
    NavItem.SETTINGS -> Glyph.SLIDERS
}

private fun NavItem.label(): StringResource = when (this) {
    NavItem.DASHBOARD -> Res.string.nav_dashboard
    NavItem.WORKOUTS -> Res.string.nav_workouts
    NavItem.SCHEMA -> Res.string.nav_schema
    NavItem.HISTORY -> Res.string.nav_history
    NavItem.SETTINGS -> Res.string.nav_settings
}

/** Whether this build has the optional account; without it there is no Account page. */
val LocalAccountAvailable = staticCompositionLocalOf { false }

/** The platform the app runs on: a few texts are only true on one of them (see the `_ios` strings). */
enum class AppPlatform { ANDROID, IOS }

val LocalAppPlatform = staticCompositionLocalOf { AppPlatform.ANDROID }

/** An account is linked: what the screens say about where the data is follows. */
val LocalAccountLinked = staticCompositionLocalOf { false }

/** Schedules of the account are switched on in this build: the texts about where data goes then say that schedules may go to the account. */
val LocalSchedulesEnabled = staticCompositionLocalOf { false }

/** Schedules of the planner are, or may still be, at the account: consent is on, or consent is off but they were kept or are being deleted. */
val LocalSchedulesOnSite = staticCompositionLocalOf { false }

/** The settings pages of this build. */
fun settingsPages(accountAvailable: Boolean, languageAvailable: Boolean = true): List<SettingsPage> =
    SettingsPage.entries.filter { (accountAvailable || it != SettingsPage.ACCOUNT) && (languageAvailable || it != SettingsPage.LANGUAGE) }

fun SettingsPage.glyph() = when (this) {
    SettingsPage.PROFILE -> Glyph.USER
    SettingsPage.ZONES -> Glyph.CHART
    SettingsPage.POWER -> Glyph.BOLT
    SettingsPage.LANGUAGE -> Glyph.GLOBE
    SettingsPage.DEVICES -> Glyph.BLUETOOTH
    SettingsPage.ACCOUNT -> Glyph.REFRESH
    SettingsPage.PRIVACY -> Glyph.SHIELD
    SettingsPage.SHARE -> Glyph.EXTERNAL
    SettingsPage.ABOUT -> Glyph.INFO
}

fun SettingsPage.label(): StringResource = when (this) {
    SettingsPage.PROFILE -> Res.string.set_profile
    SettingsPage.ZONES -> Res.string.set_zones
    SettingsPage.POWER -> Res.string.set_power
    SettingsPage.LANGUAGE -> Res.string.set_language
    SettingsPage.DEVICES -> Res.string.set_devices
    SettingsPage.ACCOUNT -> Res.string.set_account
    SettingsPage.PRIVACY -> Res.string.set_privacy
    SettingsPage.SHARE -> Res.string.set_share
    SettingsPage.ABOUT -> Res.string.set_about
}

/** Size of the menu items (screen 01 of the schema designs): tap area 74 x 64 dp (at least 48), icon 28 dp, text 11.5 sp. */
object MenuSizes {
    val tapHeight = 64.dp
    val icon = 28.dp
    const val TEXT_SP = 12f
}

/**
 * The frame around the main screens: a left rail in landscape, a bottom bar in portrait, both with the same five items (Games is a filter under
 * Workouts, no menu item). The settings pages are not in the rail: in landscape they are chips at the top of the settings page, in portrait a list.
 */
@Composable
fun NavShell(
    selected: NavItem,
    onSelect: (NavItem) -> Unit,
    /** Reports the bounds (in the window) of the row with the bar items; for tests. */
    onBarBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** False on a page with its own bar at the bottom (a workout page with its start buttons): the portrait menu bar makes room. */
    showBar: Boolean = true,
    content: @Composable (landscape: Boolean) -> Unit,
) {
    AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
        val ins = appInsets()
        val imeVisible = ins.ime.getBottom(LocalDensity.current) > 0
        if (landscape) {
            // the background of the box runs to the screen edge; the rail and the page stay inside the system bars, the camera cutout and the keyboard
            Row(Modifier.fillMaxSize().windowInsetsPadding(ins.safeDrawing).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Rail(selected, onSelect)
                Box(Modifier.weight(1f).fillMaxHeight()) { content(true) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                // the page clears the status bar and the cutout; with the keyboard open it moves up and the bar makes room
                Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(ins.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).windowInsetsPadding(ins.ime.only(WindowInsetsSides.Bottom)).then(if (showBar) Modifier else Modifier.windowInsetsPadding(ins.safeDrawing.only(WindowInsetsSides.Bottom)))) { content(false) }
                if (!imeVisible && showBar) BottomBar(selected, onSelect, ins.bottomBar, onBarBounds)
            }
        }
    }
}

@Composable
private fun Rail(selected: NavItem, onSelect: (NavItem) -> Unit) {
    Column(
        Modifier.width(190.dp).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(Color.White).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.padding(start = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppMark(26.dp)
            Txt(stringResource(Res.string.app_name), 13, weight = FontWeight.Bold)
        }
        for (item in NavItem.entries) {
            val on = item == selected
            Row(
                // the five items share the height of the rail, each at least 48 dp tall
                Modifier.fillMaxWidth().weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Palette.dark else Color.Transparent)
                    .clickable { onSelect(item) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlyphIcon(item.glyph(), 24.dp, if (on) Color.White else Palette.ink)
                Txt(stringResource(item.label()), 15, weight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color.White else Palette.ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BottomBar(selected: NavItem, onSelect: (NavItem) -> Unit, insets: androidx.compose.foundation.layout.WindowInsets, onBounds: (androidx.compose.ui.geometry.Rect) -> Unit) {
    // the white background is drawn first, so it runs behind the navigation buttons; the items sit inside the padding above them
    // the labels (12 sp) grow with the system font size up to 1.1 (at 1.15 the five labels no longer fit in 369 dp): five of them share 369 dp, so the pills are as wide as their label (longer word, wider pill) and a bigger size would not fit
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1.1f))) {
    Row(
        Modifier.fillMaxWidth().background(Color.White).windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 0.dp, vertical = 6.dp)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) },
    ) {
        for (item in NavItem.entries) {
            val on = item == selected
            val fg = if (on) Color.White else Palette.ink
            val label = stringResource(item.label())
            // five equal slots, so the icons are evenly spread; the dark pill of the selected item is as wide as its own label, and may be wider than the slot
            // (the first one sticks to the left edge, the last one to the right edge of the screen)
            Box(
                Modifier.weight(1f).height(MenuSizes.tapHeight).clickable { onSelect(item) },
                // the short English words ("Plan") need to be put in the middle of their slot; the Dutch bar stays as it was
                contentAlignment = when {
                    nl.ergobuddy.ui.components.LocalLanguage.current == nl.ergobuddy.core.language.Language.DUTCH || item == NavItem.entries.first() -> Alignment.TopStart
                    item == NavItem.entries.last() -> Alignment.TopEnd
                    else -> Alignment.TopCenter
                },
            ) {
                Column(
                    Modifier.wrapContentWidth(when (item) { NavItem.entries.first() -> Alignment.Start; NavItem.entries.last() -> Alignment.End; else -> Alignment.CenterHorizontally }, unbounded = true).fillMaxHeight().padding(horizontal = 1.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Palette.dark else Color.Transparent).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    GlyphIcon(item.glyph(), MenuSizes.icon, fg)
                    // the same weight selected or not, so the label does not change width when it is chosen
                    Txt(label, 11, weight = FontWeight.Medium, color = fg, align = TextAlign.Center, maxLines = 1, sizeSp = MenuSizes.TEXT_SP)
                }
            }
        }
    }
    }
}
