package nl.ergobuddy.ui.race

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.race.RaceStatus
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.AdaptiveBox
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.compose.resources.stringResource

/** How long the finish stays on the race screen before the result comes. */
private const val FINISH_SHOWN_MS = 3_000L

/** The race from the countdown to the result: landscape and awake while it is on, the same for every way of leaving it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun RaceRoute(vm: RaceViewModel, host: AppHost, utcOffsetMinutes: (Long) -> Int, onExit: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val discarded by vm.discarded.collectAsState()
    LaunchedEffect(discarded) { if (discarded) onExit() }
    val result = ui.result
    // a completed race shows its finish for a moment; a stopped one goes straight to what was rowed
    var showResult by remember { mutableStateOf(false) }
    LaunchedEffect(result != null) {
        if (result != null) {
            if (result.game.complete) delay(FINISH_SHOWN_MS)
            showResult = true
        }
    }
    val racing = !showResult
    LaunchedEffect(ui.ergLabel) { host.onWorkoutDeviceUse(ui.ergLabel != ErgLabel.DEMO) }
    DisposableEffect(vm) {
        host.watchForeground(vm::setInForeground)
        onDispose { host.watchForeground(null) }
    }
    LaunchedEffect(racing) {
        host.onWorkoutActive(racing)
        if (racing) host.lockLandscape(true) else host.releaseLandscapeWhenUpright()
    }
    DisposableEffect(Unit) { onDispose { host.onWorkoutActive(false); host.lockLandscape(false) } }
    // back: before the go it leaves, during the race only the held Stop button stops, on the result it keeps a completed race and leaves
    BackHandler(enabled = ui.phase == RacePhase.WAITING || ui.phase == RacePhase.COUNTDOWN) { vm.discard() }
    BackHandler(enabled = showResult) { if (result?.game?.complete == true) vm.save(); onExit() }

    if (showResult && result != null) {
        AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
            Box(Modifier.fillMaxSize().padding(appInsets().safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                RaceResultScreen(
                    vm.course, result, landscape, utcOffsetMinutes(result.startedAtMs),
                    onSave = { vm.save(); onExit() }, onDiscard = vm::discard,
                )
            }
        }
    } else {
        Box(Modifier.fillMaxSize().padding(appInsets().safeDrawing.asPaddingValues())) {
            RaceScreen(ui, soloLanes(ui), onToggleVoice = vm::toggleVoice, onStop = vm::stop, onUseDemo = vm::useDemo, onRetry = vm::retrySearch)
        }
    }
}

/** The own boat and, with a ghost, the ghost. */
@Composable
internal fun soloLanes(ui: RaceUiState): List<RaceLane> = buildList {
    add(RaceLane("you", stringResource(Res.string.race_you), ui.race.courseMetres, you = true))
    ui.race.ghostCourseMetres?.let { add(RaceLane("ghost", stringResource(Res.string.race_ghost), it, ghost = true)) }
}
