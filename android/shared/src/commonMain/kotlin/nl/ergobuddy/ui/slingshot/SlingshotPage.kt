package nl.ergobuddy.ui.slingshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import org.jetbrains.compose.resources.stringResource

/** The start page of Slingshot (solo): what the game is, the own best, and the button that starts it. */
@Composable
fun SlingshotPage(best: SlingshotAttempt?, landscape: Boolean, onStart: () -> Unit, onBack: () -> Unit, onGroup: (() -> Unit)? = null, groupLinked: Boolean = true) {
    PageBody(bottom = { nl.ergobuddy.ui.components.StartButtons(onStart, onGroup, groupLinked = groupLinked, landscape = landscape) }) {
        PageHeader(stringResource(Res.string.slingshot_title), stringResource(Res.string.slingshot_sub), landscape, stringResource(Res.string.slingshot_back), onBack)
        TwoPane(landscape, 1.2f, 1f, left = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(stringResource(Res.string.slingshot_rules), 15)
                    Txt(stringResource(Res.string.slingshot_surprise), 15, weight = FontWeight.Bold)
                    Muted(stringResource(Res.string.slingshot_ghost_note), size = 13)
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted(
                        if (best != null) stringResource(Res.string.slingshot_best_line, metresText(best.metres)) else stringResource(Res.string.slingshot_best_none), size = 14,
                    )
                }
            }
        })
        nl.ergobuddy.ui.components.GroupLockHint(onGroup, groupLinked, landscape)
    }
}
