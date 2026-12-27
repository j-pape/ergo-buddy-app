package nl.ergobuddy.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.explore.DeviceExplorer
import nl.ergobuddy.explore.ExploreStage
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import org.jetbrains.compose.resources.stringResource

/** Debug builds only: the page part for exploring a device the app does not know (the host only gives an explorer in a debug build). */
@Composable
fun ExploreCard(explorer: DeviceExplorer, onShareLogs: (() -> Unit)?) {
    val ui by explorer.ui.collectAsState()
    Card(radius = 22.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(stringResource(Res.string.explore_title), 16, weight = FontWeight.Bold)
            when (ui.stage) {
                ExploreStage.IDLE -> {
                    Muted(stringResource(Res.string.explore_sub), size = 12)
                    PillButton(stringResource(Res.string.explore_scan), explorer::scan, style = ButtonStyle.OUTLINE, height = 40.dp)
                }
                ExploreStage.SCANNING -> Muted(stringResource(Res.string.explore_scanning), size = 13)
                ExploreStage.LIST -> {
                    Muted(stringResource(if (ui.devices.isEmpty()) Res.string.explore_none else Res.string.explore_list), size = 13)
                    for (d in ui.devices) Row(
                        Modifier.fillMaxWidth().clickable { explorer.explore(d.id) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Txt(d.name ?: stringResource(Res.string.explore_no_name), 15, weight = FontWeight.Medium)
                        Muted("${d.rssi} dBm", size = 12)
                    }
                    PillButton(stringResource(Res.string.explore_again), explorer::scan, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
                ExploreStage.CONNECTING -> {
                    Muted(stringResource(Res.string.explore_connecting), size = 13)
                    PillButton(stringResource(Res.string.explore_stop), explorer::cancel, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
                ExploreStage.LISTENING -> {
                    Txt(stringResource(Res.string.explore_listening, ui.secondsLeft.toString()), 15, weight = FontWeight.Bold)
                    PillButton(stringResource(Res.string.explore_stop), explorer::cancel, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
                ExploreStage.DONE -> {
                    Txt(stringResource(Res.string.explore_done), 15, weight = FontWeight.Bold)
                    if (onShareLogs != null) PillButton(stringResource(Res.string.dev_share_logs), onShareLogs, height = 44.dp)
                    PillButton(stringResource(Res.string.explore_again), explorer::reset, style = ButtonStyle.OUTLINE, height = 36.dp)
                }
                ExploreStage.FAILED -> {
                    Txt(stringResource(Res.string.explore_failed), 15, weight = FontWeight.Bold)
                    if (onShareLogs != null) PillButton(stringResource(Res.string.dev_share_logs), onShareLogs, style = ButtonStyle.OUTLINE, height = 36.dp)
                    PillButton(stringResource(Res.string.explore_again), explorer::reset, height = 40.dp)
                }
            }
        }
    }
}
