package nl.ergobuddy.ui.game.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import nl.ergobuddy.AppHost
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.game.GameOrientation
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel

/** What makes a screen of the frame one of a group. */
class GroupGameView(
    /** Drawn over the scene (the other rowers, the standing). */
    val overlay: @Composable () -> Unit,
    /** The own rower stops before the end. */
    val onStop: () -> Unit,
    /** The result of the group: gets the own result, "save" and "discard". */
    val result: @Composable (FrameResult, () -> Unit, () -> Unit) -> Unit,
)

/**
 * A game of the frame from the countdown to the result: landscape and awake while it is on, the same for every way of leaving it. [onAgain] makes "Nog een keer!"
 * appear on a complete solo game; it gets what saves the game and waits until it is stored.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SoloGameRoute(
    vm: SoloGameViewModel,
    build: GameBuild,
    host: AppHost,
    onExit: () -> Unit,
    onAgain: ((suspend () -> Long?) -> Unit)? = null,
    group: GroupGameView? = null,
) {
    val ui by vm.ui.collectAsState()
    val discarded by vm.discarded.collectAsState()
    LaunchedEffect(discarded) { if (discarded) onExit() }
    val result = ui.result
    LaunchedEffect(ui.ergLabel) { host.onWorkoutDeviceUse(ui.ergLabel != ErgLabel.DEMO) }
    DisposableEffect(vm) {
        host.watchForeground(vm::setInForeground)
        onDispose { host.watchForeground(null) }
    }
    GameOrientation(host, playing = result == null)
    // back: before the start it leaves, during the game only the held Stop button stops, on the result it keeps a complete game and leaves
    BackHandler(enabled = ui.phase == FramePhase.WAITING || ui.phase == FramePhase.COUNTDOWN) { group?.onStop?.invoke(); vm.discard() }
    BackHandler(enabled = result != null) { if (result?.outcome?.complete == true) vm.save(); onExit() }

    if (result != null) {
        Box(Modifier.fillMaxSize().background(Palette.bg).padding(appInsets().safeDrawing.asPaddingValues())) {
            val save = { vm.save(); onExit() }
            if (group != null) group.result(result, save, vm::discard)
            else SoloGameResultScreen(
                vm.def, result, build, onSave = save, onDiscard = vm::discard,
                onAgain = if (onAgain != null && result.outcome.complete) ({ onAgain { vm.saveNow() } }) else null,
            )
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            GameFrameScreen(
                ui, vm.run, build.scene, now = vm::sourceNow, startMs = vm::startMs, effort = vm::effortNow,
                onStop = { vm.stop(); group?.onStop?.invoke() }, onUseDemo = vm::useDemo, onRetry = vm::retrySearch, onToggleVoice = vm::toggleVoice,
                insets = appInsets().safeDrawing.asPaddingValues(), tile = build.tile,
            )
            Box(Modifier.fillMaxSize().padding(appInsets().safeDrawing.asPaddingValues())) { group?.overlay?.invoke() }
        }
    }
}
