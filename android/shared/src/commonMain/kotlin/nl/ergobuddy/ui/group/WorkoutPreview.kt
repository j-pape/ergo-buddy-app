package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.powerLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.group.GroupPreview
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.BlockTable
import org.jetbrains.compose.resources.stringResource

/**
 * The workout a group will row, also one this phone has never seen: the block chart, with what each block asks of this rower on a tap. Takes the
 * height it gets, up to [maxChart].
 */
/** The height of the chart of a workout of one block. */
private val ONE_BLOCK_CHART = 40.dp

@Composable
internal fun WorkoutPreview(preview: GroupPreview, modifier: Modifier = Modifier, maxChart: Dp = 120.dp) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.grp_show_blocks)
    val count = preview.blocks.size
    val note = (if (count == 1) stringResource(Res.string.own_one_block) else stringResource(Res.string.wk_blocks, count)) +
        if (preview.ftpEstimated) " · " + stringResource(Res.string.ftp_estimated_badge_w, powerLabel(preview.ftpW, LocalPowerDisplay.current.display)) else ""
    Column(modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }.semantics { contentDescription = label }, verticalArrangement = Arrangement.Bottom) {
        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            // one block is one green area: low, so that it does not take the screen
            BlockChart(blockBars(preview.blocks, preview.ftpW), height = minOf(maxHeight, maxChart, if (count == 1) ONE_BLOCK_CHART else maxChart))
        }
        Txt("$note · $label", 13, Modifier.padding(top = 4.dp), color = Palette.subtle, maxLines = 2)
    }
    if (open) ModalCard({ open = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(contentNames().workoutName(preview.libraryId, preview.name), 18, weight = FontWeight.Bold, maxLines = 3)
            if (preview.description.isNotBlank()) Muted(contentNames().description(preview.libraryId, preview.description), size = 13)
            BlockTable(preview.blocks, preview.libraryId)
            PillButton(stringResource(Res.string.grp_close_message), { open = false }, Modifier.fillMaxWidth(), ButtonStyle.DARK)
        }
    }
}
