package nl.ergobuddy.ui.settings

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.ui.components.PowerDisplayPicker
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.present.ShownTarget
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.ui.app.LocalAccountLinked
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.ProfileInput
import nl.ergobuddy.core.profile.ProfileLimits
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.ageInYears
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.profile.effectiveMaxHr
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.onboarding.formatOneDecimal
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

private enum class Edit { NAME, BIRTH_YEAR, SEX, WEIGHT, HEIGHT, MAX_HR, REST_HR, FTP }

/** Profile screen (14/14b): physical data with edit dialogs, the FTP card with the FTP-test button, and heart rate values. */
@Composable
fun ProfilePage(
    profile: UserProfile,
    currentYear: Int,
    landscape: Boolean,
    onSave: ((UserProfile) -> UserProfile) -> Unit,
    onFtpTest: () -> Unit,
    onBack: () -> Unit,
    utcOffsetMinutes: (Long) -> Int = { 0 },
) {
    var editing by remember { mutableStateOf<Edit?>(null) }
    PageBody {
        PageHeader(stringResource(Res.string.set_profile), stringResource(if (LocalAccountLinked.current) Res.string.set_profile_sub_linked else Res.string.set_profile_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        TwoPane(landscape, 1.15f, 1f, left = {
            Card(radius = 22.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) { if (profile.name.isBlank()) GlyphIcon(Glyph.USER, 24.dp, androidx.compose.ui.graphics.Color.White) else Txt(profile.name.trim().take(1).uppercase(), 20, weight = FontWeight.Bold) }
                    Column(Modifier.weight(1f)) {
                        Txt(profile.name.ifBlank { stringResource(Res.string.set_profile) }, 20, Modifier, FontWeight.Bold, maxLines = 2)
                        Muted(stringResource(if (LocalAccountLinked.current) Res.string.prof_local_linked else Res.string.prof_local), size = 12)
                    }
                }
                // the button sits under the name: next to it a long name or a larger font would squeeze it to a few characters
                PillButton(stringResource(Res.string.prof_edit), { editing = Edit.NAME }, Modifier.padding(top = 10.dp), style = ButtonStyle.OUTLINE, height = 36.dp)
                Muted(stringResource(Res.string.prof_physical), Modifier.padding(top = 14.dp, bottom = 2.dp), size = 11)
                Row2(stringResource(Res.string.ob_birth_year_short), "${profile.birthYear}", stringResource(Res.string.ob_years, ageInYears(profile.birthYear, currentYear))) { editing = Edit.BIRTH_YEAR }
                Row2(stringResource(Res.string.ob_sex_short), profile.sex.label()) { editing = Edit.SEX }
                Row2(stringResource(Res.string.ob_weight_short), "${formatWeight(profile.weightKg, LocalLanguage.current)} kg") { editing = Edit.WEIGHT }
                Row2(stringResource(Res.string.ob_height_short), profile.heightCm?.let { "$it cm" } ?: stringResource(Res.string.ob_not_set)) { editing = Edit.HEIGHT }
            }
        }, right = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FtpCard(profile, landscape, onFtpTest, onEdit = { editing = Edit.FTP }, utcOffsetMinutes = utcOffsetMinutes)
                Card(radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) { PowerDisplayPicker() }
                Card(radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    val max = profile.effectiveMaxHr(currentYear)
                    Row2(stringResource(Res.string.ob_max_hr_short), "${max.value} bpm", if (max.estimated) stringResource(Res.string.estimated) else null) { editing = Edit.MAX_HR }
                    Row2(stringResource(Res.string.ob_rest_hr_short), profile.restHr?.let { "$it bpm" } ?: stringResource(Res.string.ob_not_set)) { editing = Edit.REST_HR }
                }
            }
        })
    }
    when (editing) {
        null -> Unit
        Edit.NAME -> EditValueDialog(stringResource(Res.string.ob_name), profile.name, { editing = null }, { v -> onSave { it.copy(name = v.trim()) }; editing = null }, numeric = false, validate = { null })
        Edit.BIRTH_YEAR -> {
            val years = ProfileLimits.birthYears(currentYear)
            EditValueDialog(stringResource(Res.string.ob_birth_year), "${profile.birthYear}", { editing = null }, { v -> ProfileInput.birthYear(v, currentYear)?.let { y -> onSave { it.copy(birthYear = y) } }; editing = null },
                validate = { v -> if (ProfileInput.birthYear(v, currentYear) != null) null else stringResource(Res.string.err_range, years.first, years.last) })
        }
        Edit.SEX -> ModalCard({ editing = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(stringResource(Res.string.ob_sex), 18, weight = FontWeight.Bold)
                val opts = listOf(Sex.VROUW to Res.string.sex_f, Sex.MAN to Res.string.sex_m, Sex.ONBEKEND to Res.string.sex_x)
                SegmentedControl(opts.map { stringResource(it.second) }, opts.indexOfFirst { it.first == profile.sex }, { i -> onSave { it.copy(sex = opts[i].first) }; editing = null })
            }
        }
        Edit.WEIGHT -> EditValueDialog(stringResource(Res.string.ob_weight), formatWeight(profile.weightKg, LocalLanguage.current), { editing = null }, { v -> ProfileInput.weightKg(v)?.let { w -> onSave { it.copy(weightKg = w) } }; editing = null }, unit = "kg",
            validate = { v -> if (ProfileInput.weightKg(v) != null) null else stringResource(Res.string.err_range, ProfileLimits.WEIGHT_KG.start.toInt(), ProfileLimits.WEIGHT_KG.endInclusive.toInt()) })
        Edit.HEIGHT -> EditValueDialog(stringResource(Res.string.ob_height), profile.heightCm?.toString() ?: "", { editing = null }, { v -> onSave { it.copy(heightCm = ProfileInput.heightCm(v)) }; editing = null }, unit = "cm",
            allowBlank = true, hint = stringResource(Res.string.prof_height_hint),
            validate = { v -> if (v.isBlank() || ProfileInput.heightCm(v) != null) null else stringResource(Res.string.err_range, ProfileLimits.HEIGHT_CM.first, ProfileLimits.HEIGHT_CM.last) })
        Edit.MAX_HR -> EditValueDialog(stringResource(Res.string.ob_max_hr), "${profile.effectiveMaxHr(currentYear).value}", { editing = null }, { v -> ProfileInput.maxHr(v)?.let { m -> onSave { it.copy(maxHr = m) } }; editing = null }, unit = "bpm",
            validate = { v -> if (ProfileInput.maxHr(v) != null) null else stringResource(Res.string.err_range, ProfileLimits.MAX_HR.first, ProfileLimits.MAX_HR.last) })
        Edit.REST_HR -> EditValueDialog(stringResource(Res.string.ob_rest_hr), profile.restHr?.toString() ?: "", { editing = null }, { v -> ProfileInput.restHr(v, profile.effectiveMaxHr(currentYear).value)?.let { r -> onSave { it.copy(restHr = r) } }; editing = null }, unit = "bpm",
            validate = { v -> if (ProfileInput.restHr(v, profile.effectiveMaxHr(currentYear).value) != null) null else stringResource(Res.string.err_range, ProfileLimits.REST_HR.first, ProfileLimits.REST_HR.last) })
        Edit.FTP -> {
            val display = LocalPowerDisplay.current.display
            if (display == PowerDisplay.WATT) {
                EditValueDialog(stringResource(Res.string.ob_my_ftp), profile.ftpW?.toString() ?: "", { editing = null }, { v -> ProfileInput.ftpW(v)?.let { w -> onSave { it.copy(ftpW = w, ftpTestedAt = null) } }; editing = null }, unit = "W",
                    validate = { v -> if (ProfileInput.ftpW(v) != null) null else stringResource(Res.string.err_range, ProfileLimits.FTP_W.first, ProfileLimits.FTP_W.last) })
            } else {
                // typed as a split, kept in watts. Saving without a change of the text leaves the stored watts exactly as they are: the split on show is rounded
                val initial = profile.ftpW?.let { Pace.splitSec(it.toDouble()) }?.let(::formatClock) ?: ""
                val fastest = formatClock(Pace.splitSec(ProfileLimits.FTP_W.last.toDouble())!!)
                val slowest = formatClock(Pace.splitSec(ProfileLimits.FTP_W.first.toDouble())!!)
                EditValueDialog(stringResource(Res.string.ob_my_ftp), initial, { editing = null },
                    { v -> if (v.trim() != initial) ProfileInput.ftpFromSplit(v)?.let { w -> onSave { it.copy(ftpW = w, ftpTestedAt = null) } }; editing = null },
                    unit = stringResource(Res.string.wk_unit_s_per_500), numeric = false, selectAll = true, hint = stringResource(Res.string.prof_ftp_split_hint),
                    validate = { v -> if (v.trim() == initial || ProfileInput.ftpFromSplit(v) != null) null else stringResource(Res.string.err_ftp_split, fastest, slowest) })
            }
        }
    }
}

@Composable
private fun Sex?.label(): String = when (this) {
    Sex.VROUW -> stringResource(Res.string.sex_f)
    Sex.MAN -> stringResource(Res.string.sex_m)
    Sex.ONBEKEND -> stringResource(Res.string.sex_x)
    null -> stringResource(Res.string.ob_not_set)
}

internal fun formatWeight(kg: Double, language: Language): String =
    if (kg == roundHalfUpInt(kg).toDouble()) "${roundHalfUpInt(kg)}" else formatOneDecimal(kg, language)

@Composable
private fun Row2(label: String, value: String, extra: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp).noIndicationClick(onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Muted(label, Modifier.weight(1f), size = 13)
        // the value and its remark stay together on the right; the remark goes under the value, so neither is cut off
        Column(horizontalAlignment = Alignment.End) {
            Txt(value, 15, weight = FontWeight.Bold)
            if (extra != null) Muted(extra, size = 12)
        }
        GlyphIcon(Glyph.PENCIL, 13.dp, Palette.tlDone)
    }
}

/** The dark FTP card: "Nog niet bepaald" with the FTP-test button, or the value with W/kg and the date of the last test. */
@Composable
fun FtpCard(profile: UserProfile, landscape: Boolean, onFtpTest: () -> Unit, onEdit: () -> Unit, utcOffsetMinutes: (Long) -> Int) {
    Card(color = Palette.dark, radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
        Txt("FTP", 11, color = Palette.darkMute)
        val ftp = profile.ftpW
        if (ftp == null) {
            Txt(stringResource(Res.string.prof_ftp_none), 24, Modifier.padding(top = 2.dp), FontWeight.Bold, Color.White)
            Txt(stringResource(Res.string.prof_ftp_none_text), 12, Modifier.padding(top = 6.dp, bottom = 14.dp), color = Palette.darkMute)
        } else {
            val display = LocalPowerDisplay.current.display
            Row(Modifier.padding(top = 2.dp).noIndicationClick(onEdit), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt(ShownTarget.powerText(ftp.toDouble(), display) ?: "–", 44, weight = FontWeight.Bold, color = Color.White)
                Txt(if (display == PowerDisplay.SPLIT) stringResource(Res.string.wk_unit_s_per_500) else "W", 16, Modifier.padding(bottom = 8.dp), color = Palette.darkMute)
            }
            // the FTP is kept in watts: beside the split the watts stay in view
            if (display == PowerDisplay.SPLIT) Txt("$ftp W", 14, weight = FontWeight.Bold, color = Palette.darkMute)
            Txt(stringResource(Res.string.prof_wkg, formatOneDecimal(ftp / profile.weightKg, LocalLanguage.current)), 12, color = Palette.darkMute)
            profile.ftpTestedAt?.let { at ->
                val d = civilDateOf(at, utcOffsetMinutes(at))
                Txt(stringResource(Res.string.prof_last_test, "${d.day} ${monthName(d.month)} ${d.year}"), 12, Modifier.padding(top = 2.dp), color = Palette.darkMute)
            }
            Box(Modifier.height(14.dp))
        }
        PillButton(stringResource(Res.string.prof_ftp_test), onFtpTest, Modifier.fillMaxWidth(), ButtonStyle.ACCENT, icon = Glyph.BOLT, height = 44.dp)
        if (ftp == null) Txt(stringResource(Res.string.prof_ftp_type), 12, Modifier.padding(top = 10.dp).noIndicationClick(onEdit), FontWeight.Medium, Palette.darkMute)
    }
}

@Composable
fun monthName(month: Int): String = stringResource(
    listOf(Res.string.month_1, Res.string.month_2, Res.string.month_3, Res.string.month_4, Res.string.month_5, Res.string.month_6, Res.string.month_7, Res.string.month_8, Res.string.month_9, Res.string.month_10, Res.string.month_11, Res.string.month_12)[month - 1],
)
