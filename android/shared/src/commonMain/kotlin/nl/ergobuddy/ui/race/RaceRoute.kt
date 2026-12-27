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
fun RaceRoute(
    vm: RaceViewModel,
    host: AppHost,
    utcOffsetMinutes: (Long) -> Int,
    onExit: () -> Unit,
    /** A group race: the other boats and the own place among them. */
    group: GroupRaceView? = null,
    /** "Nog een keer!" on the result of a complete race, alone: gets what stores the race; the next race starts when that is done. */
    onAgain: ((suspend () -> Boolean) -> Unit)? = null,
) {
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
    nl.ergobuddy.ui.game.GameOrientation(host, racing)
    // back: before the go it leaves, during the race only the held Stop button stops, on the result it keeps a completed race and leaves
    BackHandler(enabled = ui.phase == RacePhase.WAITING || ui.phase == RacePhase.COUNTDOWN) { group?.onStop?.invoke(); vm.discard() }
    BackHandler(enabled = showResult) { if (result?.game?.complete == true) vm.save(); onExit() }

    if (showResult && result != null) {
        AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
            Box(Modifier.fillMaxSize().padding(appInsets().safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                val save = { vm.save(); onExit() }
                if (group != null) group.result(result, landscape, save, vm::discard)
                else RaceResultScreen(
                    vm.course, result, landscape, utcOffsetMinutes(result.startedAtMs), onSave = save, onDiscard = vm::discard,
                    onAgain = if (onAgain != null) ({ onAgain { vm.saveNow() } }) else null,
                )
            }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            RaceScreen(
                ui, (group?.lanes?.invoke(ui) ?: soloLanes(ui)).map { if (it.you) it.copy(strokes = vm.strokeClock) else it }, onToggleVoice = vm::toggleVoice,
                onStop = { vm.stop(); group?.onStop?.invoke() }, onUseDemo = vm::useDemo, onRetry = vm::retrySearch, group = group?.line,
                insets = appInsets().safeDrawing.asPaddingValues(), now = vm::sourceNow,
            )
        }
    }
}

/** What makes a race screen one of a group. */
class GroupRaceView(
    val lanes: @Composable (RaceUiState) -> List<RaceLane>,
    val line: GroupRaceLine?,
    /** The own rower stops before the end. */
    val onStop: () -> Unit,
    val result: @Composable (RaceResultUi, Boolean, () -> Unit, () -> Unit) -> Unit,
)

/** The own place in a group race: [metres] ahead of [rival] (negative = behind), the rower next to this one in the standing. */
data class GroupRaceLine(
    val place: Int,
    val of: Int,
    val rival: String?,
    /** Metres ahead (negative = behind), or null when [seconds] says it. */
    val metres: Double?,
    /** Seconds ahead (negative = behind): at the finish and in a broken 2k. */
    val seconds: Double? = null,
    /** Metres gained per 10 s on the rival (negative = lost). */
    val trendMetresPer10s: Double? = null,
    /** A broken 2k: the standing is the time on the hard metres. */
    val hardOnly: Boolean = false,
)

/** The own boat and, with a ghost (or a target time), that one. A broken 2k after its first hard part shows the standing in seconds on the hard metres. */
@Composable
internal fun soloLanes(ui: RaceUiState): List<RaceLane> {
    val target = ui.opponent.kind == nl.ergobuddy.core.race.RaceOpponent.TARGET
    val ghostName = stringResource(if (target) Res.string.race_target_lane else Res.string.race_ghost)
    // before the go the ghost waits on the start line next to the own boat
    val ghostAt = if (!ui.ghostPresent) null else ui.race.ghostCourseMetres ?: 0.0
    val seconds = if (ui.course.isBroken && ui.race.leg >= 1) ui.race.ghostGap?.seconds else null
    return buildList {
        add(RaceLane("you", stringResource(Res.string.race_you), ui.race.courseMetres, you = true, behindS = seconds?.let { if (it < 0) -it else 0.0 }))
        ghostAt?.let { add(RaceLane("ghost", ghostName, it, ghost = true, behindS = seconds?.let { v -> if (v > 0) v else 0.0 })) }
    }
}
