package nl.ergobuddy.ui.group

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.game_again
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.PillButton
import org.jetbrains.compose.resources.stringResource

/**
 * "Nog een keer!" for a game screen of a group: when the starter starts once more, [keep] stores what was just rowed and [reopen] opens a fresh
 * screen. [run] is the navigation run of the screen that is open.
 */
@Composable
internal fun OnceMore(controller: GroupController, run: Int, keep: () -> Unit, reopen: () -> Unit) {
    val play by controller.run.collectAsState()
    val first = remember(run) { controller.run.value }
    LaunchedEffect(play) {
        if (play != 0L && first != 0L && play != first) {
            keep()
            reopen()
        }
    }
}

/** A result of a group with the starter's "Nog een keer!" under it. */
@Composable
internal fun AgainFooter(controller: GroupController, keep: () -> Unit, content: @Composable () -> Unit) {
    val state by controller.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        if ((state.step as? GroupStep.InLobby)?.lobby?.starter == true) {
            PillButton(
                stringResource(Res.string.game_again),
                {
                    keep()
                    controller.again()
                },
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), ButtonStyle.PRIMARY, height = 40.dp,
            )
        }
    }
}
