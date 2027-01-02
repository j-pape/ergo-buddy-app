package nl.ergobuddy.ui.settings

import nl.ergobuddy.core.present.PowerDisplay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.core.language.LanguageChoice
import nl.ergobuddy.core.voice.VoicePack
import org.jetbrains.compose.resources.StringResource
import nl.ergobuddy.ui.devices.DemoDeviceRow
import nl.ergobuddy.ui.devices.DeviceActions
import nl.ergobuddy.ui.devices.DeviceRows
import nl.ergobuddy.ui.devices.DevicesUiState
import nl.ergobuddy.ui.devices.DevicesList
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.LocalAccountLinked
import nl.ergobuddy.ui.app.LocalSchedulesEnabled
import nl.ergobuddy.ui.app.LocalSchedulesOnSite
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.app.settingsPages
import nl.ergobuddy.ui.app.glyph
import nl.ergobuddy.ui.app.label
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** Portrait only (14a): the list of settings pages. */
@Composable
fun SettingsList(profileName: String?, onOpen: (SettingsPage) -> Unit) {
    PageBody {
        Title(stringResource(Res.string.nav_settings))
        Card(radius = 20.dp, onClick = { onOpen(SettingsPage.PROFILE) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) { if (profileName.isNullOrBlank()) GlyphIcon(Glyph.USER, 22.dp, androidx.compose.ui.graphics.Color.White) else Txt(profileName.trim().take(1).uppercase(), 18, weight = FontWeight.Bold) }
                Column(Modifier.weight(1f)) {
                    Txt(profileName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.set_profile), 17, weight = FontWeight.Bold)
                    Muted(stringResource(if (LocalAccountLinked.current) Res.string.prof_local_linked else Res.string.prof_local))
                }
                GlyphIcon(Glyph.CHEVRON_RIGHT, 16.dp, Palette.mute)
            }
        }
        Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 16.dp)) {
            for (p in settingsPages(LocalAccountAvailable.current, nl.ergobuddy.ui.components.LocalLanguageControl.current.available)) {
                Row(Modifier.fillMaxWidth().height(54.dp).noIndicationClick { onOpen(p) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    GlyphIcon(p.glyph(), 20.dp)
                    Txt(stringResource(p.label()), 16, Modifier.weight(1f), FontWeight.Medium)
                    // the one setting that is a choice: its value is on the row
                    if (p == SettingsPage.POWER) Muted(stringResource(if (LocalPowerDisplay.current.display == PowerDisplay.SPLIT) Res.string.wk_tile_split else Res.string.wk_tile_power), size = 14)
                    if (p == SettingsPage.LANGUAGE) LocalLanguageControl.current.choice?.let { Muted(stringResource(it.shortName()), size = 14) }
                    GlyphIcon(Glyph.CHEVRON_RIGHT, 16.dp, Palette.mute)
                }
            }
        }
    }
}

private fun LanguageChoice.shortName(): StringResource = when (this) {
    LanguageChoice.PHONE -> Res.string.lang_value_phone
    LanguageChoice.DUTCH -> Res.string.lang_dutch
    LanguageChoice.ENGLISH -> Res.string.lang_english
}

/** "Taal": the language of the app, of the phone or chosen. A change shows at once. */
@Composable
fun LanguagePage(landscape: Boolean, onBack: () -> Unit) {
    val control = LocalLanguageControl.current
    PageBody {
        PageHeader(stringResource(Res.string.set_language), stringResource(Res.string.set_language_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        Card(radius = 22.dp) {
            for (choice in LanguageChoice.entries) {
                PillButton(
                    stringResource(if (choice == LanguageChoice.PHONE) Res.string.lang_phone else choice.shortName()),
                    { control.set(choice) }, Modifier.fillMaxWidth().padding(bottom = 8.dp), if (choice == control.choice) ButtonStyle.DARK else ButtonStyle.OUTLINE,
                )
            }
            Muted(stringResource(Res.string.lang_phone_note), Modifier.padding(top = 4.dp), size = 13)
            if (!VoicePack.isSpoken(LocalLanguage.current)) Muted(stringResource(Res.string.lang_coach_silent), Modifier.padding(top = 8.dp), size = 13)
        }
    }
}

/** "Watt of split": how power targets and the FTP are read on this device; the same setting as on the gauge and under the FTP. */
@Composable
fun PowerDisplayPage(landscape: Boolean, onBack: () -> Unit) {
    PageBody {
        PageHeader(stringResource(Res.string.set_power), stringResource(Res.string.set_power_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        Card(radius = 22.dp) { PowerDisplayPicker() }
    }
}

/** Devices (16): connected and remembered devices and a scan for new ones (Bluetooth); the demo ergometer stays available as the fallback. */
@Composable
fun DevicesPage(state: DevicesUiState, actions: DeviceActions, landscape: Boolean, onBack: () -> Unit, onShareLogs: (() -> Unit)? = null, explorer: nl.ergobuddy.explore.DeviceExplorer? = null) {
    PageBody {
        PageHeader(stringResource(Res.string.set_devices), stringResource(Res.string.set_devices_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        DevicesList(state, actions, forget = true)
        // only in a test build: an unknown device explored, and the raw logs to send to the maker
        if (explorer != null) nl.ergobuddy.ui.settings.ExploreCard(explorer, onShareLogs)
        if (onShareLogs != null) Card(radius = 22.dp) {
            Muted(stringResource(Res.string.dev_share_logs_sub), size = 12)
            nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.dev_share_logs), onShareLogs, style = nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 40.dp)
        }
    }
}

/** Privacy and data (17): what is stored where, export, and the wipe with its confirmation (17b). */
@Composable
fun PrivacyPage(
    landscape: Boolean,
    showWipeDialog: Boolean,
    exportFirst: Boolean,
    onExportFirst: (Boolean) -> Unit,
    onExport: () -> Unit,
    onAskWipe: () -> Unit,
    onCancelWipe: () -> Unit,
    onWipe: () -> Unit,
    onBack: () -> Unit,
    onImport: () -> Unit = {},
    /** Opens the website's privacy statement; false when there is no browser. */
    onStatement: () -> Boolean = { false },
    /** The switch for the anonymous usage counts: null where the build cannot send them (then there is none). */
    counting: Boolean? = null,
    onCounting: (Boolean) -> Unit = {},
) {
    val linked = LocalAccountLinked.current
    // a tracker (the counts) or an account means that the app uses the internet
    val internet = LocalAccountAvailable.current || counting != null
    PageBody {
        PageHeader(stringResource(Res.string.set_privacy), stringResource(Res.string.set_privacy_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        TwoPane(landscape, 1.4f, 1f, left = {
            Card(radius = 22.dp) {
                Muted(stringResource(Res.string.priv_where), size = 11)
                // what is there, in a word, and whether it is also on the site
                val schedules = LocalSchedulesEnabled.current
                val rows = if (linked) {
                    listOf(
                        Triple(Res.string.priv_profile, Res.string.priv_profile_sub_linked, true),
                        Triple(Res.string.priv_person, Res.string.priv_person_sub, false),
                        Triple(Res.string.priv_workouts_linked, Res.string.priv_workouts_sub_linked, true),
                    ) + (
                        if (schedules) {
                            // schedules are also on the site only when the owner said Ja (or what was sent is still there); the rest of the row never is
                            listOf(
                                Triple(Res.string.priv_schedules, Res.string.priv_schedules_sub, LocalSchedulesOnSite.current),
                                Triple(Res.string.priv_fitness, Res.string.priv_fitness_sub, false),
                            )
                        } else {
                            listOf(Triple(Res.string.priv_plans, Res.string.priv_plans_sub, false))
                        }
                        ) + listOf(Triple(Res.string.priv_devices, Res.string.priv_devices_sub, false))
                } else {
                    listOf(
                        Triple(Res.string.priv_profile, Res.string.priv_profile_sub, false),
                        Triple(Res.string.priv_workouts, Res.string.priv_workouts_sub, false),
                        Triple(Res.string.priv_devices, Res.string.priv_devices_sub, false),
                    )
                }
                for ((title, sub, onSite) in rows) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlyphIcon(Glyph.USER, 18.dp, Palette.mute)
                        val where = stringResource(if (onSite) Res.string.priv_on_site else Res.string.priv_on_device)
                        Column(Modifier.weight(1f)) {
                            Txt(stringResource(title), 14, weight = FontWeight.Bold)
                            Muted(stringResource(sub), size = 11)
                            // linked, the badge says more and goes under the text: beside it, it would squeeze the title
                            if (linked) Badge(where, Modifier.padding(top = 4.dp), bg = Palette.softIn, fg = Palette.good)
                        }
                        if (!linked) Badge(where, bg = Palette.softIn, fg = Palette.good)
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlyphIcon(Glyph.SHIELD, 16.dp, Palette.good)
                    Muted(
                        stringResource(
                            when {
                                linked && LocalSchedulesEnabled.current -> Res.string.priv_footer_linked_schedules
                                linked -> Res.string.priv_footer_linked
                                internet && LocalSchedulesEnabled.current -> Res.string.priv_footer_account_schedules
                                internet -> Res.string.priv_footer_account
                                // only a build without internet: "geen analytics" and "verlaten je toestel niet" are not true where something can be counted and sent
                                else -> Res.string.priv_footer
                            },
                        ),
                        size = 12,
                    )
                }
                if (LocalAccountAvailable.current) PrivacyStatementLink(onStatement, Modifier.padding(top = 8.dp))
            }
        }, right = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (counting != null) Card(radius = 22.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(stringResource(Res.string.usage_switch_title), 16, weight = FontWeight.Bold)
                            Muted(stringResource(Res.string.usage_switch_text), Modifier.padding(top = 2.dp), size = 12)
                        }
                        nl.ergobuddy.ui.components.Toggle(counting, onCounting)
                    }
                }
                Card(radius = 22.dp) {
                    Txt(stringResource(Res.string.priv_your_data), 16, weight = FontWeight.Bold)
                    Muted(stringResource(if (linked) Res.string.priv_your_data_text_linked else Res.string.priv_your_data_text), Modifier.padding(top = 2.dp, bottom = 12.dp), size = 12)
                    PillButton(stringResource(Res.string.priv_export), onExport, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, icon = Glyph.DOWNLOAD)
                    PillButton(stringResource(Res.string.priv_import), onImport, Modifier.fillMaxWidth().padding(top = 8.dp), ButtonStyle.GHOST)
                }
                Card(radius = 22.dp) {
                    Txt(stringResource(Res.string.priv_danger), 16, weight = FontWeight.Bold, color = Palette.high)
                    Muted(stringResource(if (linked) Res.string.priv_danger_text_linked else Res.string.priv_danger_text), Modifier.padding(top = 2.dp, bottom = 12.dp), size = 12)
                    PillButton(stringResource(Res.string.priv_wipe), onAskWipe, Modifier.fillMaxWidth(), ButtonStyle.DANGER_OUTLINE, icon = Glyph.TRASH)
                }
            }
        })
    }
    if (showWipeDialog) ModalCard(onCancelWipe) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Palette.softHigh), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.TRASH, 17.dp, Palette.high) }
                Txt(stringResource(Res.string.wipe_title), 19, weight = FontWeight.Bold)
            }
            // schedules are named only while they may be at the account
            val wipeLinked = if (LocalSchedulesEnabled.current && LocalSchedulesOnSite.current) Res.string.wipe_text_linked_schedules else Res.string.wipe_text_linked
            Muted(stringResource(if (linked) wipeLinked else Res.string.wipe_text), size = 13)
            Row(Modifier.noIndicationClick { onExportFirst(!exportFirst) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (exportFirst) Palette.dark else Color.White).border(2.dp, Palette.dark, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                    if (exportFirst) GlyphIcon(Glyph.CHECK, 14.dp, Color.White)
                }
                Txt(stringResource(Res.string.wipe_export_first), 13)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), onCancelWipe, style = ButtonStyle.OUTLINE, height = 40.dp)
                PillButton(stringResource(Res.string.wipe_confirm), onWipe, style = ButtonStyle.DANGER, height = 40.dp)
            }
        }
    }
}

/** The website's privacy statement, in the external browser. */
@Composable
internal fun PrivacyStatementLink(onOpen: () -> Boolean, modifier: Modifier = Modifier) {
    var noBrowser by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(44.dp).noIndicationClick { noBrowser = !onOpen() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(stringResource(Res.string.priv_statement), 14, Modifier.weight(1f), FontWeight.Bold, Palette.low, maxLines = 2)
            GlyphIcon(Glyph.EXTERNAL, 16.dp, Palette.low)
        }
        Muted(stringResource(if (noBrowser) Res.string.about_site_no_browser else Res.string.about_site_note), size = 11)
    }
}

/** About (18): version, the demo workout entry and the disclaimer. */
@Composable
fun AboutPage(
    version: String,
    landscape: Boolean,
    onDemo: () -> Unit,
    onPrivacy: () -> Unit,
    onOpenSite: () -> Boolean,
    onBack: () -> Unit,
    onStatement: () -> Boolean = { false },
    onLicences: () -> Unit = {},
    onFeedback: () -> Boolean = { false },
) {
    var noBrowser by remember { mutableStateOf(false) }
    var noMail by remember { mutableStateOf(false) }
    PageBody {
        PageHeader(stringResource(Res.string.set_about), stringResource(Res.string.set_about_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        TwoPane(landscape, 1f, 1.4f, left = {
            // Compact in landscape (a small mark beside the name): on a phone the voice disclosure below it must be visible without scrolling.
            Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(if (landscape) 14.dp else 24.dp)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 8.dp)) {
                    if (landscape) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppMark(32.dp)
                            Txt(stringResource(Res.string.app_name), 20, weight = FontWeight.Bold)
                        }
                    } else {
                        AppMark(72.dp)
                        Txt(stringResource(Res.string.app_name), 20, weight = FontWeight.Bold)
                    }
                    Muted(stringResource(Res.string.about_tagline), size = 12, align = TextAlign.Center)
                    Muted(stringResource(Res.string.voice_ai_disclosure), size = 11, align = TextAlign.Center)
                }
            }
        }, right = {
            Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                AboutRow(stringResource(Res.string.about_version), version.ifBlank { "-" }, null)
                AboutRow(stringResource(Res.string.set_privacy), null, onPrivacy)
                PrivacyStatementLink(onStatement)
                AboutRow(stringResource(Res.string.about_licences), null, onLicences)
                AboutRow(stringResource(Res.string.about_demo), null, onDemo)
                AboutRow(stringResource(Res.string.about_made_by), stringResource(Res.string.about_author), null)
                Row(
                    Modifier.fillMaxWidth().height(48.dp).noIndicationClick { noBrowser = !onOpenSite() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Txt(stringResource(Res.string.about_site), 14, Modifier.weight(1f), FontWeight.Bold, Palette.low, maxLines = 1)
                    GlyphIcon(Glyph.EXTERNAL, 16.dp, Palette.low)
                }
                Muted(stringResource(if (noBrowser) Res.string.about_site_no_browser else Res.string.about_site_note), Modifier.padding(bottom = 4.dp), size = 11)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).noIndicationClick { noMail = !onFeedback() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Txt(stringResource(Res.string.about_feedback), 14, Modifier.weight(1f), FontWeight.Bold, Palette.low, maxLines = 2)
                    GlyphIcon(Glyph.EXTERNAL, 16.dp, Palette.low)
                }
                Muted(stringResource(if (noMail) Res.string.about_feedback_no_mail else Res.string.about_feedback_note), Modifier.padding(bottom = 4.dp), size = 11)
                Muted(stringResource(Res.string.about_disclaimer), Modifier.padding(vertical = 12.dp), size = 11)
            }
        })
    }
}

@Composable
private fun AboutRow(label: String, value: String?, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).let { if (onClick != null) it.noIndicationClick(onClick) else it },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(label, 14, Modifier.weight(1f), if (value != null) FontWeight.Medium else FontWeight.Normal, if (value != null) Palette.mute else Palette.ink)
        if (value != null) Txt(value, 14, weight = FontWeight.Bold)
        if (onClick != null) GlyphIcon(Glyph.CHEVRON_RIGHT, 15.dp, Palette.mute)
    }
}
