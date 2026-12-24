package nl.ergobuddy.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.importing.ImportKind
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.importing.SkipReason
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The actions of the import page. */
data class ImportActions(val onChoose: () -> Unit, val onReplaceProfile: (Boolean) -> Unit, val onConfirm: () -> Unit, val onReset: () -> Unit)

/** Settings > Privacy & data > Gegevens importeren. */
@Composable
fun ImportPage(state: ImportUiState, actions: ImportActions, landscape: Boolean, onBack: () -> Unit, backLabel: StringResource = Res.string.set_privacy) {
    PageBody {
        PageHeader(stringResource(Res.string.imp_title), stringResource(Res.string.imp_sub), landscape, stringResource(backLabel), onBack)
        if (landscape) BackLink(stringResource(backLabel), onBack)
        Card(radius = 22.dp) {
            when (state) {
                ImportUiState.Start -> {
                    Muted(stringResource(Res.string.imp_intro), Modifier.padding(bottom = 12.dp), size = 13)
                    PillButton(stringResource(Res.string.imp_choose), actions.onChoose, Modifier.fillMaxWidth(), ButtonStyle.DARK)
                }
                ImportUiState.Busy -> PillButton(stringResource(Res.string.imp_busy), {}, Modifier.fillMaxWidth(), enabled = false, busy = true)
                is ImportUiState.Preview -> {
                    Txt(stringResource(Res.string.imp_preview_title), 16, weight = FontWeight.Bold)
                    Muted(state.fileName.ifBlank { stringResource(Res.string.imp_chosen_file) }, Modifier.padding(bottom = 8.dp), size = 11)
                    Report(state.report)
                    if (state.profileDiffers) Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).noIndicationClick { actions.onReplaceProfile(!state.replaceProfile) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (state.replaceProfile) Palette.dark else Color.White)
                                .border(2.dp, Palette.dark, RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center,
                        ) { if (state.replaceProfile) GlyphIcon(Glyph.CHECK, 14.dp, Color.White) }
                        Txt(stringResource(Res.string.imp_replace_profile), 13, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                        PillButton(stringResource(Res.string.cancel), actions.onReset, style = ButtonStyle.OUTLINE, height = 40.dp)
                        PillButton(
                            stringResource(Res.string.imp_confirm), actions.onConfirm, style = ButtonStyle.PRIMARY, height = 40.dp,
                            enabled = state.report.added.isNotEmpty() || state.report.replaced.isNotEmpty(),
                        )
                    }
                }
                is ImportUiState.Done -> {
                    Txt(stringResource(Res.string.imp_done_title), 16, Modifier.padding(bottom = 8.dp), FontWeight.Bold)
                    Report(state.report)
                    PillButton(stringResource(Res.string.imp_done), { actions.onReset(); onBack() }, Modifier.fillMaxWidth().padding(top = 14.dp))
                }
                is ImportUiState.Failed -> {
                    Txt(
                        stringResource(
                            when (state.error) {
                                ImportError.UNREADABLE -> Res.string.imp_err_read
                                ImportError.INVALID -> Res.string.imp_err_invalid
                                ImportError.NOT_STORED -> Res.string.imp_err_store
                            },
                        ),
                        14, color = Palette.high,
                    )
                    state.detail?.let { Muted(stringResource(Res.string.imp_err_detail, it), Modifier.padding(top = 6.dp), size = 11) }
                    PillButton(stringResource(Res.string.imp_other), actions.onChoose, Modifier.fillMaxWidth().padding(top = 14.dp))
                }
            }
        }
    }
}

/** Per kind what is new, replaced, already there or kept. */
@Composable
private fun Report(report: ImportReport.Imported) {
    if (report.added.isEmpty() && report.replaced.isEmpty()) Muted(stringResource(Res.string.imp_nothing), Modifier.padding(bottom = 6.dp), size = 13)
    val sections = listOf(
        Res.string.imp_new to report.added,
        Res.string.imp_replaced to report.replaced,
        Res.string.imp_present to report.skipped.filter { it.reason == SkipReason.ALREADY_PRESENT }.groupingBy { it.kind }.eachCount(),
        Res.string.imp_kept to report.skipped.filter { it.reason == SkipReason.LOCAL_KEPT }.groupingBy { it.kind }.eachCount(),
    )
    for ((title, counts) in sections) {
        if (counts.isEmpty()) continue
        Muted(stringResource(title), Modifier.padding(top = 6.dp), size = 11)
        for (kind in ImportKind.entries) {
            val count = counts[kind] ?: continue
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Txt(stringResource(kind.label()), 13, Modifier.weight(1f))
                Txt("$count", 13, weight = FontWeight.Bold)
            }
        }
    }
    if (report.skipped.any { it.reason == SkipReason.ACTIVE_PLAN_EXISTS }) Muted(stringResource(Res.string.imp_plan_active), Modifier.padding(top = 6.dp), size = 12)
}

private fun ImportKind.label() = when (this) {
    ImportKind.PROFILE -> Res.string.imp_kind_profile
    ImportKind.DEVICE -> Res.string.imp_kind_device
    ImportKind.SESSION -> Res.string.imp_kind_session
    ImportKind.FAVORITE -> Res.string.imp_kind_favorite
    ImportKind.WORKOUT -> Res.string.imp_kind_workout
    ImportKind.MEASUREMENT -> Res.string.imp_kind_measurement
    ImportKind.PLAN -> Res.string.imp_kind_plan
    ImportKind.TEST_ADVICE -> Res.string.imp_kind_test_advice
}
