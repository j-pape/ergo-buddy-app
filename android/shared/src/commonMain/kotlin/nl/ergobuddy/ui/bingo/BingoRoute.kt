package nl.ergobuddy.ui.bingo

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
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel

/** What a group adds: the standing in the rest, leaving the group on stop, and its own result. */
class GroupBingoView(
    val standing: GroupStanding,
    val onStop: () -> Unit,
    val result: @Composable (BingoResultUi, () -> Unit, () -> Unit) -> Unit,
)

/** A game of Bingo from the countdown to the result: landscape and awake while it is on, as for the other games. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BingoRoute(vm: BingoViewModel, host: AppHost, onExit: () -> Unit, group: GroupBingoView? = null) {
    val ui by vm.ui.collectAsState()
    val discarded by vm.discarded.collectAsState()
    LaunchedEffect(discarded) { if (discarded) onExit() }
    val result = ui.result
    val playing = result == null
    LaunchedEffect(ui.ergLabel) { host.onWorkoutDeviceUse(ui.ergLabel != ErgLabel.DEMO) }
    DisposableEffect(vm) {
        host.watchForeground(vm::setInForeground)
        onDispose { host.watchForeground(null) }
    }
    LaunchedEffect(playing) {
        host.onWorkoutActive(playing)
        if (playing) host.lockLandscape(true) else host.releaseLandscapeWhenUpright()
    }
    DisposableEffect(Unit) { onDispose { host.onWorkoutActive(false); host.lockLandscape(false) } }
    BackHandler(enabled = ui.phase == BingoUiPhase.WAITING || ui.phase == BingoUiPhase.COUNTDOWN) { vm.discard() }
    BackHandler(enabled = result != null) { if (result?.attempt?.complete == true) vm.save(); onExit() }
    if (result != null) {
        Box(Modifier.fillMaxSize().background(Palette.bg).padding(appInsets().safeDrawing.asPaddingValues())) {
            if (group == null) BingoResultScreen(result, onSave = { vm.save(); onExit() }, onDiscard = vm::discard)
            else group.result(result, { vm.save(); onExit() }, vm::discard)
        }
    } else {
        Box(Modifier.fillMaxSize().background(BingoPaper).padding(appInsets().safeDrawing.asPaddingValues())) {
            BingoScreen(
                ui, now = vm::sourceNow, onStop = { vm.stop(); group?.onStop?.invoke() }, onToggleVoice = vm::toggleVoice, onUseDemo = vm::useDemo, onRetry = vm::retrySearch,
                standing = group?.standing,
            )
        }
    }
}
