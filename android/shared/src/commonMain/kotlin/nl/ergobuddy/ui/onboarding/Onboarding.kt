package nl.ergobuddy.ui.onboarding

import androidx.compose.foundation.layout.widthIn
import nl.ergobuddy.core.language.decimalText
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.ui.components.PowerDisplayPicker
import nl.ergobuddy.core.present.ftpLabel
import nl.ergobuddy.core.present.powerLabel
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.PowerDisplay
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import nl.ergobuddy.ui.app.LocalAccountAvailable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.PowerZones
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.ageInYears
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.OnboardingState
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.onboarding.ProfileDraft.DraftField
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** The devices that are connected at the end of the introduction, by name; null = none of that kind. */
data class ConnectedDevices(val rower: String? = null, val strap: String? = null)

/** What the onboarding screens can do; the view model implements these. */
class OnboardingActions(
    val onDraft: ((ProfileDraft) -> ProfileDraft) -> Unit = {},
    val onBack: () -> Unit = {},
    val onNext: () -> Unit = {},
    /** Finishes the onboarding (saves the profile); the argument tells where to go next. */
    val onFinish: (OnboardingExit) -> Unit = {},
    /** "Ik heb een export": to the import, instead of the introduction. */
    val onImport: () -> Unit = {},
    /** The answer to the question about counting (the page [OnboardingStep.COUNTING]); going on to the last page. */
    val onUsage: (nl.ergobuddy.usage.UsageConsent) -> Unit = {},
)

enum class OnboardingExit { DASHBOARD, FIRST_WORKOUT, FTP_TEST }

@Composable
fun OnboardingScreen(
    state: OnboardingState, currentYear: Int, actions: OnboardingActions, devicesContent: @Composable () -> Unit = {}, connected: ConnectedDevices = ConnectedDevices(),
) {
    AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
        val step = state.step
        // a phone on its side with the keyboard open has room for one field and the buttons, no more: the header goes and the spacing tightens
        val tight = landscape && appInsets().ime.getBottom(LocalDensity.current) > 0
        val edge = if (tight) 6.dp else if (landscape) 24.dp else 20.dp
        Column(Modifier.fillMaxSize().windowInsetsPadding(appInsets().safeDrawing).padding(horizontal = if (landscape) 36.dp else 20.dp, vertical = edge), verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 14.dp)) {
            // the question needs the height for its text and the two answers: no header there
            if (step != OnboardingStep.WELCOME && !tight && step != OnboardingStep.COUNTING) Header(step)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (step) {
                    OnboardingStep.WELCOME -> Welcome(landscape, actions)
                    OnboardingStep.ABOUT -> AboutYou(state, currentYear, landscape, actions)
                    OnboardingStep.HEART -> Heart(state, currentYear, landscape, actions)
                    OnboardingStep.POWER -> Power(state, currentYear, landscape, actions)
                    OnboardingStep.DEVICES -> Devices(landscape, devicesContent)
                    OnboardingStep.COUNTING -> Counting(state, landscape, actions)
                    OnboardingStep.DONE -> Done(state, currentYear, landscape, actions, connected)
                }
            }
            // tight: between the buttons, where it costs no height
            if (!tight) Problems(state, currentYear)
            Footer(state, actions, landscape, if (tight) ({ m -> Problems(state, currentYear, m) }) else null)
        }
    }
}

/** What keeps the step from going on, named, right above the buttons: there it is seen also with the keyboard open. */
@Composable
private fun Problems(state: OnboardingState, currentYear: Int, modifier: Modifier = Modifier.fillMaxWidth()) {
    if (!state.showErrors) return
    val d = state.draft
    val errors = when (state.step) {
        OnboardingStep.ABOUT -> d.aboutErrors(currentYear)
        OnboardingStep.HEART -> d.heartErrors()
        OnboardingStep.POWER -> d.powerErrors()
        else -> emptySet()
    }
    if (errors.isEmpty()) return
    val (missing, wrong) = DraftField.entries.filter { it in errors }.partition { d.typed(it).isEmpty() }
    val sentences = listOf(Res.string.ob_fill_in to missing, Res.string.ob_check to wrong)
        .filter { it.second.isNotEmpty() }
        .map { (sentence, fields) -> stringResource(sentence, named(fields)) }
    Txt(sentences.joinToString(" "), 13, modifier, FontWeight.Bold, Palette.high)
}

/** "je naam, je gewicht en je lengte". */
@Composable
private fun named(fields: List<DraftField>): String {
    val names = fields.map { stringResource(it.label()) }
    return if (names.size < 2) names.joinToString() else stringResource(Res.string.ob_and, names.dropLast(1).joinToString(", "), names.last())
}

private fun DraftField.label() = when (this) {
    DraftField.NAME -> Res.string.ob_field_name
    DraftField.BIRTH_YEAR -> Res.string.ob_field_birth_year
    DraftField.WEIGHT -> Res.string.ob_field_weight
    DraftField.MAX_HR -> Res.string.ob_field_max_hr
    DraftField.REST_HR -> Res.string.ob_field_rest_hr
    DraftField.FTP -> Res.string.ob_field_ftp
}

@Composable
private fun Header(step: OnboardingStep) {
    // on a narrow phone the steps do not fit next to the name: they move to a line of their own
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppMark(34.dp)
            Txt(stringResource(Res.string.app_name), 17, Modifier.padding(start = 10.dp), FontWeight.Bold)
        }
        val n = when (step) { OnboardingStep.ABOUT -> 1; OnboardingStep.HEART -> 2; OnboardingStep.POWER -> 3; else -> 0 }
        if (n > 0) {
            val label = stringResource(when (step) { OnboardingStep.ABOUT -> Res.string.ob_step_about; OnboardingStep.HEART -> Res.string.ob_step_heart; else -> Res.string.ob_step_power })
            StepIndicator(label, n, 3, Modifier.align(Alignment.CenterVertically))
        }
    }
}

@Composable
private fun Footer(state: OnboardingState, a: OnboardingActions, landscape: Boolean, between: (@Composable (Modifier) -> Unit)?) {
    val step = state.step
    if (step == OnboardingStep.WELCOME) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BackLink(stringResource(Res.string.back), a.onBack)
        // the box keeps the room also when there is nothing to say, so the buttons stay where they are
        if (between != null && state.showErrors) Box(Modifier.weight(1f)) { between(Modifier.fillMaxWidth()) }
        else if (step != OnboardingStep.DEVICES) Spacer1()
        when (step) {
            OnboardingStep.POWER -> {
                PillButton(stringResource(Res.string.ob_done), a.onNext, trailingIcon = Glyph.CHEVRON_RIGHT)
            }
            OnboardingStep.DEVICES -> {
                // takes the room that is left (and wraps) so the button next to it keeps its full width
                Txt(stringResource(Res.string.ob_later), 13, Modifier.weight(1f).clickableText(a.onNext), FontWeight.Medium, Palette.subtle, align = androidx.compose.ui.text.style.TextAlign.End)
                PillButton(stringResource(Res.string.next), a.onNext, trailingIcon = Glyph.CHEVRON_RIGHT)
            }
            // the two answers are the buttons of the page: no next button, and nothing is preselected
            OnboardingStep.COUNTING -> {}
            OnboardingStep.DONE -> Txt(stringResource(Res.string.ob_to_main), 13, Modifier.clickableText { a.onFinish(OnboardingExit.DASHBOARD) }, FontWeight.Medium, Palette.subtle)
            else -> PillButton(stringResource(Res.string.next), a.onNext, trailingIcon = Glyph.CHEVRON_RIGHT)
        }
    }
}

private fun Modifier.clickableText(onClick: () -> Unit): Modifier = this.clip(RoundedCornerShape(8.dp)).noIndicationClick(onClick).padding(8.dp)

/** Two panes next to each other (landscape) or stacked and scrollable (portrait). */
@Composable
private fun Panes(landscape: Boolean, leftWeight: Float = 1f, rightWeight: Float = 1f, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    if (landscape) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // each pane scrolls when its content is taller than a phone on its side; when it is not, it fills the height as before
            Box(Modifier.weight(leftWeight).fillMaxHeight().verticalScroll(rememberScrollState()), propagateMinConstraints = true) { left() }
            Box(Modifier.weight(rightWeight).fillMaxHeight().verticalScroll(rememberScrollState()), propagateMinConstraints = true) { right() }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { left(); right() }
    }
}

@Composable
private fun HaveExport(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Txt(stringResource(Res.string.ob_have_export), 14, modifier.clickableText(onClick), FontWeight.Bold, Palette.low)
}

// ---- 01 welkom
@Composable
private fun Welcome(landscape: Boolean, a: OnboardingActions) {
    val text: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            if (landscape) Row(verticalAlignment = Alignment.CenterVertically) { AppMark(38.dp); Txt(stringResource(Res.string.app_name), 18, Modifier.padding(start = 10.dp), FontWeight.Bold) }
            Txt(stringResource(Res.string.ob_welcome_title), if (landscape) 26 else 28, weight = FontWeight.Bold, lineHeight = 1.15f)
            Muted(stringResource(Res.string.ob_welcome_text), size = if (landscape) 13 else 15)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(Res.string.ob_start), { a.onNext() }, Modifier.weight(1f, fill = false).fillMaxWidth(), ButtonStyle.PRIMARY, trailingIcon = Glyph.CHEVRON_RIGHT, height = 44.dp)
                HaveExport(a.onImport)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlyphIcon(Glyph.LOCK, 13.dp, Palette.good)
                Txt(stringResource(if (LocalAccountAvailable.current) Res.string.ob_no_account_optional else Res.string.ob_no_account), 12, Modifier.weight(1f, fill = false), color = Palette.mute)
            }
        }
    }
    val art: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Palette.dark), contentAlignment = Alignment.Center) { WelcomeArt() }
    }
    if (landscape) Panes(true, 1f, 1f, text, art)
    else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { AppMark(34.dp); Txt(stringResource(Res.string.app_name), 17, Modifier.padding(start = 10.dp), FontWeight.Bold) }
        Box(Modifier.fillMaxWidth().height(300.dp)) { art() }
        Txt(stringResource(Res.string.ob_welcome_title), 28, Modifier.padding(top = 8.dp), FontWeight.Bold, lineHeight = 1.15f)
        Muted(stringResource(Res.string.ob_welcome_text), size = 15)
        Spacer1()
        PillButton(stringResource(Res.string.ob_start), { a.onNext() }, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, trailingIcon = Glyph.CHEVRON_RIGHT, height = 52.dp)
        Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlyphIcon(Glyph.LOCK, 13.dp, Palette.good)
            Txt(stringResource(if (LocalAccountAvailable.current) Res.string.ob_no_account_optional else Res.string.ob_no_account), 12, Modifier.weight(1f, fill = false), color = Palette.mute)
        }
        HaveExport(a.onImport, Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun WelcomeArt() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Txt(stringResource(Res.string.ob_art_workout), 12, color = Palette.darkMute)
        Box(Modifier.width(200.dp).height(110.dp), contentAlignment = Alignment.BottomCenter) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val st = androidx.compose.ui.graphics.drawscope.Stroke(size.height * 0.2f, cap = androidx.compose.ui.graphics.StrokeCap.Butt)
                val d = size.width
                drawArc(Palette.tlDone.copy(alpha = 0.35f), 180f, 180f, false, androidx.compose.ui.geometry.Offset(d * 0.06f, d * 0.06f), androidx.compose.ui.geometry.Size(d * 0.88f, d * 0.88f), style = st)
                drawArc(Palette.good, 180f, 120f, false, androidx.compose.ui.geometry.Offset(d * 0.06f, d * 0.06f), androidx.compose.ui.geometry.Size(d * 0.88f, d * 0.88f), style = st)
            }
        }
        Txt(stringResource(Res.string.ob_art_good), 24, weight = FontWeight.Bold, color = Palette.good)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt("218", 40, weight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
            Txt("W", 14, Modifier.padding(bottom = 8.dp), color = Palette.darkMute)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val sample = listOf(
                stringResource(Res.string.wk_tile_split) to "1:52", stringResource(Res.string.wk_tile_spm) to "25", stringResource(Res.string.wk_hr_label) to "164",
            )
            for ((l, v) in sample) {
                Column(Modifier.widthIn(min = 62.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.1f)).padding(8.dp)) {
                    Txt(l, 9, color = Palette.darkMute)
                    Txt(v, 16, weight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
    }
}

// ---- 02 over jou
@Composable
private fun AboutYou(state: OnboardingState, year: Int, landscape: Boolean, a: OnboardingActions) {
    val d = state.draft
    val err = if (state.showErrors) d.aboutErrors(year) else emptySet()
    Panes(landscape, 2f, 1f, left = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            Title(stringResource(Res.string.ob_about_title))
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val nameField: @Composable (Modifier) -> Unit = { m -> Field(stringResource(Res.string.ob_name), d.name, { v -> a.onDraft { it.copy(name = v) } }, m, highlighted = true, error = DraftField.NAME in err, leading = Glyph.USER) }
                val yearField: @Composable (Modifier) -> Unit = { m ->
                    Column(m) {
                        Field(stringResource(Res.string.ob_birth_year), d.birthYear, { v -> a.onDraft { it.copy(birthYear = v.filter(Char::isDigit).take(4)) } }, unit = d.birthYearValue()?.takeIf { d.birthYear.length == 4 }?.let { stringResource(Res.string.ob_years, ageInYears(it, year)) }, numeric = true, error = DraftField.BIRTH_YEAR in err)
                    }
                }
                if (landscape) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { nameField(Modifier.weight(1f)); yearField(Modifier.weight(1f)) } else { nameField(Modifier); yearField(Modifier) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Muted(stringResource(Res.string.ob_sex))
                    val opts = listOf(Sex.VROUW to Res.string.sex_f, Sex.MAN to Res.string.sex_m, Sex.ONBEKEND to Res.string.sex_x)
                    SegmentedControl(opts.map { stringResource(it.second) }, opts.indexOfFirst { it.first == d.sex }, { i -> a.onDraft { it.copy(sex = opts[i].first) } })
                }
                Field(stringResource(Res.string.ob_weight), d.weightKg, { v -> a.onDraft { it.copy(weightKg = v) } }, Modifier.fillMaxWidth(), unit = "kg", numeric = true, error = DraftField.WEIGHT in err)
            }
        }
    }, right = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp) {
            Txt(stringResource(Res.string.ob_why_title), 16, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.ob_why_text), Modifier.padding(top = 8.dp), size = 12)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlyphIcon(Glyph.LOCK, 13.dp, Palette.good)
                Txt(stringResource(if (LocalAccountAvailable.current) Res.string.ob_stays_local_optional else Res.string.ob_stays_local), 12, weight = FontWeight.Medium, color = Palette.good)
            }
        }
    })
}

// ---- 03 hartslag
@Composable
private fun Heart(state: OnboardingState, year: Int, landscape: Boolean, a: OnboardingActions) {
    val d = state.draft
    val err = if (state.showErrors) d.heartErrors() else emptySet()
    val zones = d.hrZones(year)
    val estimate = d.birthYearValue()?.let { nl.ergobuddy.core.profile.estimatedMaxHr(it, year) }
    Panes(landscape, 1f, 1.5f, left = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            Title(stringResource(Res.string.ob_heart_title))
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(Res.string.ob_max_hr), d.maxHr, { v -> a.onDraft { it.copy(maxHr = v.filter(Char::isDigit).take(3)) } }, unit = "bpm", numeric = true, highlighted = true, error = DraftField.MAX_HR in err)
                if (estimate != null) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.softLow).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(stringResource(Res.string.ob_dont_know), 14, weight = FontWeight.Bold)
                        Txt(stringResource(Res.string.ob_estimate, 220, ageInYears(d.birthYearValue()!!, year), estimate), 11, color = Palette.subtle)
                    }
                    PillButton(stringResource(Res.string.ob_use_estimate, estimate), { a.onDraft { it.copy(maxHr = estimate.toString()) } }, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
                Field(stringResource(Res.string.ob_rest_hr), d.restHr, { v -> a.onDraft { it.copy(restHr = v.filter(Char::isDigit).take(3)) } }, unit = "bpm", numeric = true, error = DraftField.REST_HR in err)
            }
        }
    }, right = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(Res.string.ob_your_zones), 18, Modifier.weight(1f).padding(end = 8.dp), FontWeight.Bold)
                                Badge(stringResource(Res.string.ob_pct_of_max))
            }
            if (zones == null) Muted(stringResource(Res.string.ob_zones_need_max), Modifier.padding(top = 12.dp), size = 13)
            else Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ZoneThermometer(zones, segmentHeight = if (landscape) 52.dp else 44.dp)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val narrow = maxWidth < 300.dp
                    Column {
                        for (z in 5 downTo 1) {
                            Row(Modifier.fillMaxWidth().heightIn(min = if (landscape) 52.dp else 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ZoneChip("Z$z", Palette.zones[z - 1])
                                if (narrow) {
                                    Column {
                                        Txt(zoneName(hrZoneNames, z), 15, weight = FontWeight.Bold, maxLines = 1)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Txt(hrRangeText(zones, z), 13, maxLines = 1)
                                            Txt(hrPctText(z), 11, color = Palette.mute, maxLines = 1)
                                        }
                                    }
                                } else {
                                    Txt(zoneName(hrZoneNames, z), 15, Modifier.width(78.dp), FontWeight.Bold, maxLines = 1)
                                    Txt(hrRangeText(zones, z), 14, maxLines = 1)
                                    Txt(hrPctText(z), 11, color = Palette.mute, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    })
}

private fun hrPctText(zone: Int): String = when (zone) { 1 -> "< 60%"; 2 -> "60–70%"; 3 -> "70–80%"; 4 -> "80–90%"; else -> "> 90%" }

// ---- 04 vermogen
@Composable
private fun Power(state: OnboardingState, year: Int, landscape: Boolean, a: OnboardingActions) {
    val d = state.draft
    val err = if (state.showErrors) d.powerErrors() else emptySet()
    val ftp = d.ftp.trim().toIntOrNull()?.takeIf { d.ftpKnown && it in 40..800 }
    Panes(landscape, 1f, 1.5f, left = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            Title(stringResource(Res.string.ob_power_title))
            Muted(stringResource(Res.string.ob_power_hint), Modifier.padding(top = 4.dp, bottom = 10.dp), size = 12)
            SegmentedControl(listOf(stringResource(Res.string.ob_ftp_known), stringResource(Res.string.ob_ftp_unknown)), if (d.ftpKnown) 0 else 1, { i -> a.onDraft { it.copy(ftpKnown = i == 0) } })
            PowerDisplayPicker(Modifier.padding(top = 12.dp))
            if (d.ftpKnown) {
                Field(stringResource(Res.string.ob_my_ftp), d.ftp, { v -> a.onDraft { it.copy(ftp = v.filter(Char::isDigit).take(3)) } }, Modifier.padding(top = 12.dp), unit = "W", numeric = true, highlighted = true, error = DraftField.FTP in err)
                val kg = d.weightValue()
                // typed in watts here; as a split the same FTP is shown beside it
                if (ftp != null && LocalPowerDisplay.current.display == PowerDisplay.SPLIT) Muted("= " + powerLabel(ftp, PowerDisplay.SPLIT), Modifier.padding(top = 4.dp))
                if (ftp != null && kg != null) Muted(stringResource(Res.string.ob_wkg, formatOneDecimal(ftp / kg, LocalLanguage.current), roundHalfUpInt(kg)), Modifier.padding(top = 4.dp))
            } else {
                Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.warn).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlyphIcon(Glyph.BOLT, 18.dp, Palette.ink)
                    Txt(stringResource(Res.string.ob_ftp_later), 12, color = Palette.ink)
                }
            }
        }
    }, right = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            if (ftp == null) {
                Txt(stringResource(Res.string.ob_without_ftp), 17, weight = FontWeight.Bold)
                Txt(stringResource(Res.string.ob_without_ftp_text), 13, Modifier.padding(top = 8.dp), color = Palette.subtle)
                Muted(stringResource(Res.string.ob_without_ftp_text2), Modifier.padding(top = 10.dp), size = 13)
            } else {
                val zones = PowerZones(ftp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Txt(stringResource(Res.string.ob_pw_zones), 17, Modifier.weight(1f).padding(end = 8.dp), FontWeight.Bold)
                                        Badge(stringResource(Res.string.ob_pct_of_ftp))
                }
                PowerZoneTable(zones, Modifier.padding(top = 8.dp))
            }
        }
    })
}

fun formatOneDecimal(x: Double, language: Language): String = decimalText(roundHalfUpInt(x * 10).toLong(), language)

private fun pctText(zones: PowerZones, zone: Int): String {
    val p = zones.boundaryPercents
    return when (zone) { 1 -> "< ${p[0]}%"; 6 -> "> ${p[4]}%"; else -> "${p[zone - 2]}–${p[zone - 1]}%" }
}

/** Z6 down to Z1 with watt range, split range and percent of FTP (read-only), with a header row like the design. */
@Composable
fun PowerZoneTable(zones: PowerZones, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < 380.dp
        if (narrow && LocalDensity.current.fontScale > 1.2f) {
            PowerZoneList(zones)
            return@BoxWithConstraints
        }
        val bySplit = LocalPowerDisplay.current.display == PowerDisplay.SPLIT
        val zoneWidth = if (narrow) 112.dp else 116.dp
        val powerWidth = if (narrow) 84.dp else 92.dp
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted(stringResource(Res.string.ob_col_zone), Modifier.width(zoneWidth), size = 10)
                Muted(stringResource(if (bySplit) Res.string.ob_col_split else Res.string.ob_col_power), Modifier.width(powerWidth), size = 10)
                Muted(stringResource(if (bySplit) Res.string.ob_col_power else Res.string.ob_col_split), if (narrow) Modifier.weight(1f) else Modifier.width(112.dp), size = 10)
                if (!narrow) Muted(stringResource(Res.string.ob_pct_of_ftp), Modifier.weight(1f), size = 10)
            }
            for (z in 6 downTo 1) {
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.width(zoneWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ZoneChip("Z$z", Palette.zones6[z - 1])
                        Txt(zoneName(powerZoneNames, z), 14, weight = FontWeight.Bold, maxLines = 1)
                    }
                    val watts = powerRangeText(zones, z)
                    val split = splitRangeText(zones, z, { stringResource(Res.string.zone_and_slower, it) }, { stringResource(Res.string.zone_faster_than, it) })
                    Column(Modifier.width(powerWidth)) {
                        Txt(if (bySplit) split else watts, 13, maxLines = if (bySplit) 2 else 1)
                        if (narrow) Txt(pctText(zones, z), 11, color = Palette.mute, maxLines = 1)
                    }
                    Txt(
                        if (bySplit) watts else split, 12,
                        if (narrow) Modifier.weight(1f) else Modifier.width(112.dp), color = Palette.subtle, maxLines = if (narrow) 2 else 1,
                    )
                    if (!narrow) Txt(pctText(zones, z), 11, Modifier.weight(1f), color = Palette.mute, maxLines = 1)
                }
            }
        }
    }
}

/** The power zones for a narrow phone with large text: per zone its name, and beside it everything else under each other. */
@Composable
private fun PowerZoneList(zones: PowerZones) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (z in 6 downTo 1) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ZoneChip("Z$z", Palette.zones6[z - 1])
                Column(Modifier.weight(1f)) {
                    Txt(zoneName(powerZoneNames, z), 14, weight = FontWeight.Bold)
                    val watts = powerRangeText(zones, z)
                    val split = splitRangeText(zones, z, { stringResource(Res.string.zone_and_slower, it) }, { stringResource(Res.string.zone_faster_than, it) }) + " /500m"
                    val bySplit = LocalPowerDisplay.current.display == PowerDisplay.SPLIT
                    Txt((if (bySplit) split else watts) + " · " + pctText(zones, z), 13)
                    Txt(if (bySplit) watts else split, 12, color = Palette.subtle)
                }
            }
        }
    }
}

// ---- 05 apparaat koppelen
@Composable
private fun Devices(landscape: Boolean, content: @Composable () -> Unit) {
    Panes(landscape, 1f, 1.7f, left = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title(stringResource(Res.string.ob_devices_title), size = 26)
            Muted(stringResource(Res.string.ob_devices_text), size = 13)
        }
    }, right = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    })
}

// ---- 05b meetellen (only in a build that can send the counts)
@Composable
private fun Counting(state: OnboardingState, landscape: Boolean, a: OnboardingActions) {
    // the answers stay under the text in view whatever the font size; the text scrolls when it must. On its side they are next to each other.
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title(stringResource(Res.string.usage_title), size = if (landscape) 22 else 26)
            Muted(stringResource(Res.string.usage_text), size = if (landscape) 13 else 14)
            Muted(stringResource(Res.string.usage_later), size = 12)
        }
        // nothing is preselected; going back changes the answer that is kept in the state
        nl.ergobuddy.ui.usage.UsageAnswerButtons(a.onUsage, sideBySide = landscape, height = if (landscape) 46.dp else 52.dp)
    }
}

// ---- 06 klaar
@Composable
private fun Done(state: OnboardingState, year: Int, landscape: Boolean, a: OnboardingActions, connected: ConnectedDevices) {
    val d = state.draft
    val unknown = stringResource(Res.string.ob_not_set)
    val typedFtp = d.ftp.trim().toIntOrNull()?.takeIf { d.ftpKnown }
    val ftpText = typedFtp?.let { ftpLabel(it, LocalPowerDisplay.current.display) } ?: if (d.ftpKnown && d.ftp.isNotBlank()) "${d.ftp} W" else null
    Panes(landscape, 1f, 1f, left = {
        Card(Modifier.fillMaxWidth().then(if (landscape) Modifier.fillMaxHeight() else Modifier), radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(34.dp).height(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Palette.good), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.CHECK, 18.dp, androidx.compose.ui.graphics.Color.White) }
                Title(if (d.name.isBlank()) stringResource(Res.string.ob_ready_title_plain) else stringResource(Res.string.ob_ready_title, d.name.trim()), size = 22)
            }
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val age = d.birthYearValue()?.let { ageInYears(it, year) }
                SummaryRow(Glyph.USER, stringResource(Res.string.ob_sum_about)) { Txt(stringResource(Res.string.ob_sum_age_weight, age?.toString() ?: "?", d.weightKg), 14, weight = FontWeight.Bold) }
                val max = d.effectiveMaxHr(year)
                SummaryRow(Glyph.HEART, stringResource(Res.string.ob_sum_heart)) {
                    val maxText = stringResource(Res.string.ob_sum_max_hr, max?.toString() ?: "?")
                    val restText = if (d.restHr.isNotBlank()) " · " + stringResource(Res.string.ob_sum_rest_hr, d.restHr) else ""
                    Txt(maxText + restText, 14, weight = FontWeight.Bold)
                }
                SummaryRow(Glyph.BOLT, stringResource(Res.string.ob_sum_ftp)) {
                    if (ftpText != null) Txt(ftpText, 14, weight = FontWeight.Bold)
                    else { Txt(stringResource(Res.string.ob_ftp_not_set), 14, weight = FontWeight.Bold); Badge(stringResource(Res.string.ob_later_badge), bg = Palette.warn, fg = Palette.ink) }
                }
                // what is really connected (the demo rower is only what the app falls back on when there is nothing)
                SummaryRow(Glyph.ROWER, stringResource(Res.string.ob_sum_device)) {
                    Txt(listOfNotNull(connected.rower, connected.strap).joinToString(" · ").ifEmpty { stringResource(Res.string.ob_device_none) }, 14, weight = FontWeight.Bold)
                }
            }
        }
    }, right = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(22.dp)) {
                Txt(stringResource(Res.string.ob_go_title), 17, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.ob_go_text), Modifier.padding(top = 4.dp, bottom = 12.dp), size = 12)
                PillButton(stringResource(Res.string.ob_first_workout), { a.onFinish(OnboardingExit.FIRST_WORKOUT) }, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, height = 48.dp)
            }
            Card(color = Palette.warn.copy(alpha = 0.5f), radius = 20.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Palette.accent)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlyphIcon(Glyph.BOLT, 22.dp)
                    Column(Modifier.weight(1f)) {
                        Txt(stringResource(Res.string.ob_ftp_test), 14, weight = FontWeight.Bold)
                        Muted(stringResource(Res.string.ob_ftp_test_text), size = 11)
                    }
                    PillButton(stringResource(Res.string.ob_to_test), { a.onFinish(OnboardingExit.FTP_TEST) }, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
            }
        }
    })
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SummaryRow(icon: Glyph, label: String, value: @Composable () -> Unit) {
    // grows with the font: a value that does not fit on one line takes a second one
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlyphIcon(icon, 16.dp, Palette.mute)
        Txt(label, 12, Modifier.width((72.dp * LocalDensity.current.fontScale).coerceIn(72.dp, 76.dp)), color = Palette.mute)
        // a value with a badge next to it ("nog niet bepaald" and "Later") moves the badge to the next line at large text, never breaking a word
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) { value() }
    }
}
