package nl.ergobuddy.ui.workout

import nl.ergobuddy.ui.components.contentNames
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.ui.celebration.CelebrationOverlay
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.present.formatRemaining
import nl.ergobuddy.core.sim.EffortPreset
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.stringResource

/** The workout screen with its overlays (debug panel, stop confirmation) and the platform hooks; shows the summary when the workout ends. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WorkoutRoute(
    vm: WorkoutViewModel, host: AppHost, onExit: () -> Unit, onSaveFtp: (Int) -> Unit = {}, knownFtpW: Int? = null,
    /** For a group workout; see [WorkoutScreen]. */
    band: (@Composable () -> Unit)? = null,
    card: (@Composable () -> Unit)? = null,
    /** For a group workout: what comes at the end instead of the own summary, which [WorkoutScreen]'s caller gets to show as part of it. */
    end: (@Composable (WorkoutSummary, own: @Composable (onBack: () -> Unit) -> Unit) -> Unit)? = null,
    note: String? = null,
    summaryExtra: @Composable () -> Unit = {},
) {
    val ui by vm.ui.collectAsState()
    val debug by vm.debug.collectAsState()
    val confirm by vm.confirmStop.collectAsState()
    val summary by vm.summary.collectAsState()
    val discarded by vm.discarded.collectAsState()
    LaunchedEffect(discarded) { if (discarded) onExit() }

    val notFound by vm.notFound.collectAsState()
    val saveFailed by vm.saveFailed.collectAsState()
    // the Android back button: during the workout it asks for the stop confirmation, on the summary it leaves
    BackHandler(enabled = summary == null) { if (confirm) vm.cancelStop() else vm.requestStop() }
    BackHandler(enabled = summary != null) { onExit() }

    LaunchedEffect(ui.ergLabel) { host.onWorkoutDeviceUse(ui.ergLabel != ErgLabel.DEMO) }
    // a demo workout waits while the app is out of sight
    DisposableEffect(vm) {
        host.watchForeground(vm::setInForeground)
        onDispose { host.watchForeground(null) }
    }
    // screen on, immersive and foreground service only while the workout screen is visible
    LaunchedEffect(summary == null) { host.onWorkoutActive(summary == null) }
    // whatever way the screen is left (discard, back, exit after the summary, an exception), the service, the wake lock and the hidden bars end with it
    DisposableEffect(Unit) { onDispose { host.onWorkoutActive(false) } }

    // landscape is forced during the workout; what comes after stays that way until the phone is picked up, so that nothing jumps
    LaunchedEffect(summary == null) { if (summary == null) host.lockLandscape(true) else host.releaseLandscapeWhenUpright() }
    DisposableEffect(Unit) { onDispose { host.lockLandscape(false) } }

    val celebration by vm.celebration.collectAsState()
    CompositionLocalProvider(LocalAnimationsEnabled provides host.animationsEnabled) {
        Box(Modifier.fillMaxSize().skipOnTap(celebration != null, vm::endCelebration)) {
            WorkoutBody(vm, host, onExit, onSaveFtp, knownFtpW, band, card, end, note, summaryExtra)
            // drawn over everything, takes no touches: the summary stays usable while it plays (a tap anywhere also skips it)
            celebration?.let { CelebrationOverlay(it, onFinished = vm::endCelebration) }
        }
    }
}

/** Notices every press (without consuming it, so buttons still work) and calls [onTap] while [enabled]. */
private fun Modifier.skipOnTap(enabled: Boolean, onTap: () -> Unit): Modifier = if (!enabled) this else pointerInput(onTap) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.any { it.pressed && !it.previousPressed }) onTap()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WorkoutBody(
    vm: WorkoutViewModel, host: AppHost, onExit: () -> Unit, onSaveFtp: (Int) -> Unit, knownFtpW: Int?, band: (@Composable () -> Unit)?,
    card: (@Composable () -> Unit)?, end: (@Composable (WorkoutSummary, own: @Composable (onBack: () -> Unit) -> Unit) -> Unit)?,
    note: String?, summaryExtra: @Composable () -> Unit,
) {
    val ui by vm.ui.collectAsState()
    val debug by vm.debug.collectAsState()
    val confirm by vm.confirmStop.collectAsState()
    val summary by vm.summary.collectAsState()
    val notFound by vm.notFound.collectAsState()
    val saveFailed by vm.saveFailed.collectAsState()
    val energy by vm.energy.collectAsState()
    val s = summary
    if (s != null) {
        val own: @Composable (() -> Unit) -> Unit = { back ->
            SummaryScreen(s, back, onSaveFtp, saveFailed, knownFtpW, host.imageSharing, host.utcOffsetMinutes(s.record?.startedAtMs ?: host.nowMs()), summaryExtra, energy, vm::anotherEnergy)
        }
        if (end != null) end(s, own) else own(onExit)
        return
    }

    val names = contentNames()
    val title = stringResource(Res.string.notif_title, names.workoutName(ui.workoutId, ui.workout.name), names.blockName(ui.workoutId, ui.engine.block.name))
    val text = if (ui.engine.status == RunStatus.PAUSED || ui.engine.status == RunStatus.WAITING) stringResource(Res.string.notif_paused)
    else stringResource(Res.string.notif_text, ui.engine.blockRemainingM?.let { nl.ergobuddy.core.present.formatMeters(it) } ?: formatRemaining(ui.engine.blockRemainingMs))
    LaunchedEffect(title, text) { host.onWorkoutBrief(title, text) }

    // immersive: the system bars are hidden, so only the camera cutout is kept clear (it does not change when the bars show for a moment)
    Box(Modifier.fillMaxSize().windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().cutout)) {
        WorkoutScreen(
            ui, onToggleVoice = vm::toggleVoice, onTitleLongPress = if (host.debugTools) vm::toggleDebug else ({}), onStop = vm::requestStop,
            onEndRamp = vm::endRamp, onEndCooldown = vm::endCooldown, band = band, card = card, note = note,
        )
        if (notFound) Box(Modifier.align(Alignment.TopCenter).padding(top = 52.dp)) { NotFoundBanner(ui.ergLabel, vm::retrySearch, vm::useDemo) }
        if (debug.visible) {
            Box(Modifier.align(Alignment.CenterEnd)) { DebugPanel(debug, vm) }
        }
    }
    if (confirm) StopDialog(
        inRamp = ui.ramp?.phase == nl.ergobuddy.core.ramp.RampPhase.RAMP,
        onContinue = vm::cancelStop, onEndRamp = { vm.cancelStop(); vm.endRamp() }, onKeep = vm::confirmStop, onDiscard = vm::stopAndDiscard,
    )
}

/**
 * "Stoppen?" Continue, keep what was rowed (Bewaren) or throw it away (Weggooien). During the ramp the normal stop throws the result away: the dialog says so and offers "Ik kan niet meer" as the way
 * to end the test and keep the result.
 */
@Composable
fun StopDialog(inRamp: Boolean, onContinue: () -> Unit, onEndRamp: () -> Unit, onKeep: () -> Unit, onDiscard: () -> Unit) {
    // the app's own modal card (Ubuntu font, app colours), not a Material AlertDialog; the card scrolls when a landscape phone is too low for it
    nl.ergobuddy.ui.settings.ModalCard(onContinue) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.stop_title), 22, weight = FontWeight.Bold)
            Txt(stringResource(if (inRamp) Res.string.stop_ramp_text else Res.string.stop_text), 15, color = Palette.subtle)
            val keep = stringResource(if (inRamp) Res.string.stop_ramp_keep else Res.string.stop_keep)
            val resume = stringResource(Res.string.stop_cancel)
            if (inRamp) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(Res.string.wk_ramp_cant), onEndRamp, Modifier.weight(1f), ButtonStyle.DARK, height = 52.dp)
                PillButton(resume, onContinue, Modifier.weight(1f), ButtonStyle.PRIMARY, height = 52.dp)
            } else PillButton(resume, onContinue, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, height = 52.dp)
            // the ramp test has a long label for keeping the result: the two buttons then sit under each other
            if (inRamp) {
                PillButton(keep, onKeep, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 52.dp)
                PillButton(stringResource(Res.string.stop_discard), onDiscard, Modifier.fillMaxWidth(), ButtonStyle.DANGER, height = 52.dp)
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(keep, onKeep, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 52.dp)
                PillButton(stringResource(Res.string.stop_discard), onDiscard, Modifier.weight(1f), ButtonStyle.DANGER, height = 52.dp)
            }
        }
    }
}

/** "<rower> niet gevonden" with the two ways out. */
@Composable
private fun NotFoundBanner(label: ErgLabel, onRetry: () -> Unit, onDemo: () -> Unit) {
    val device = stringResource(if (label == ErgLabel.PM5) Res.string.wk_device_pm5 else Res.string.wk_device_rower)
    nl.ergobuddy.ui.components.Card(color = Palette.dark, radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            nl.ergobuddy.ui.components.Txt(stringResource(Res.string.wk_not_found, device), 15, weight = androidx.compose.ui.text.font.FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
            nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_retry), onRetry, style = nl.ergobuddy.ui.components.ButtonStyle.ACCENT, height = 36.dp)
            nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_use_demo), onDemo, style = nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 36.dp)
        }
    }
}

/** Overlay with demo controls; hidden by default (tap the title line of the workout screen). Plain Material components in normal dp. */
@Composable
fun DebugPanel(debug: DebugUiState, vm: WorkoutViewModel) {
    Surface(
        modifier = Modifier.fillMaxHeight().width(320.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .96f),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.dbg_title), style = MaterialTheme.typography.titleMedium)
            if (debug.demoControls) {
            FilterChip(selected = debug.auto, onClick = vm::debugAuto, label = { Text(stringResource(Res.string.dbg_auto)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.debugPreset(EffortPreset.TOO_LOW) }) { Text(stringResource(Res.string.dbg_too_low)) }
                OutlinedButton(onClick = { vm.debugPreset(EffortPreset.IN_RANGE) }) { Text(stringResource(Res.string.dbg_in_zone)) }
                OutlinedButton(onClick = { vm.debugPreset(EffortPreset.TOO_HIGH) }) { Text(stringResource(Res.string.dbg_too_high)) }
            }
            Text(stringResource(Res.string.dbg_power, debug.powerW))
            Slider(value = debug.powerW.toFloat(), onValueChange = { vm.debugPower(it.toInt()) }, valueRange = 40f..400f)
            Text(stringResource(Res.string.dbg_spm, debug.spm))
            Slider(value = debug.spm.toFloat(), onValueChange = { vm.debugSpm(it.toInt()) }, valueRange = 14f..40f)
            Text(stringResource(Res.string.dbg_speed))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 5, 20).forEach { f ->
                    FilterChip(selected = debug.timeScale == f, onClick = { vm.debugTimeScale(f) }, label = { Text("${f}×") })
                }
            }
            }
            Text(stringResource(Res.string.dbg_celebrations))
            CelebrationKind.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k -> OutlinedButton(onClick = { vm.debugCelebrate(k) }) { Text(k.name.lowercase().replace('_', ' ')) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = vm::requestStop) { Text(stringResource(Res.string.dbg_stop)) }
                TextButton(onClick = vm::toggleDebug) { Text(stringResource(Res.string.dbg_close)) }
            }
        }
    }
}
