package nl.ergobuddy.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.shared.resources.*
import org.jetbrains.compose.resources.stringResource

/** "Vermogen tonen als: Watt | Split": the one device setting that the gauge, the profile and the settings all change. */
@Composable
fun PowerDisplayPicker(modifier: Modifier = Modifier) {
    val control = LocalPowerDisplay.current
    Column(modifier) {
        Txt(stringResource(Res.string.unit_pick_title), 14, weight = androidx.compose.ui.text.font.FontWeight.Bold)
        Muted(stringResource(Res.string.unit_pick_text), Modifier.padding(top = 2.dp, bottom = 8.dp), size = 12)
        SegmentedControl(
            listOf(stringResource(Res.string.wk_tile_power), stringResource(Res.string.wk_tile_split)), control.display.ordinal,
            { control.set(PowerDisplay.entries[it]) },
        )
    }
}
