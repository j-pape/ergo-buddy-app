package nl.ergobuddy.ui.slingshot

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

/** What makes a Slingshot screen one of a group. */
class GroupSlingshotView(
    /** Drawn over the scene. */
    val overlay: @Composable () -> Unit,
    /** The own rower stops before the end. */
    val onStop: () -> Unit,
    val result: @Composable (SlingshotResultUi, () -> Unit, () -> Unit) -> Unit,
    /** The place of the own shot in the round, once it is known. */
    val place: String? = null,
)

/** A game of Slingshot from the countdown to the result: landscape and awake while it is on, the same for every way of leaving it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SlingshotRoute(vm: SlingshotViewModel, host: AppHost, onExit: () -> Unit, group: GroupSlingshotView? = null) {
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
    // back: before the start it leaves, during the game only the held Stop button stops, on the result it keeps a complete game and leaves
    BackHandler(enabled = ui.phase == SlingshotUiPhase.WAITING || ui.phase == SlingshotUiPhase.COUNTDOWN) { group?.onStop?.invoke(); vm.discard() }
    BackHandler(enabled = result != null) { if (result?.attempt?.complete == true) vm.save(); onExit() }

    if (result != null) {
        Box(Modifier.fillMaxSize().background(Palette.bg).padding(appInsets().safeDrawing.asPaddingValues())) {
            val save = { vm.save(); onExit() }
            if (group != null) group.result(result, save, vm::discard)
            else SlingshotResultScreen(result, onSave = save, onDiscard = vm::discard)
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            SlingshotScreen(
                ui, vm.visual, now = vm::sourceNow, startMs = vm::startMs, onStop = { vm.stop(); group?.onStop?.invoke() }, onToggleVoice = vm::toggleVoice, onUseDemo = vm::useDemo,
                onRetry = vm::retrySearch, groupPlace = group?.place, insets = appInsets().safeDrawing.asPaddingValues(),
            )
            Box(Modifier.fillMaxSize().padding(appInsets().safeDrawing.asPaddingValues())) { group?.overlay?.invoke() }
        }
    }
}
