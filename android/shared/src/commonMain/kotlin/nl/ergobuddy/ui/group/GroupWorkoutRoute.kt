package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.counted
import nl.ergobuddy.ui.components.contentNames
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.workout.RestTargets
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.WorkoutOffer
import nl.ergobuddy.group.KeptWorkouts
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupRunner
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.rowingStatus
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.WorkoutRoute
import nl.ergobuddy.ui.workout.WorkoutViewModel
import org.jetbrains.compose.resources.stringResource
import nl.ergobuddy.ui.workout.shortName
import nl.ergobuddy.shared.resources.*

/** The workout id stored for a group workout this app has no library workout for. */
private const val GROUP_WORKOUT_ID = "groep"

/** The solo workout screen on the group's clock, with the others in the top bar. */
@Composable
fun GroupWorkoutRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val preview = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview }
    if (preview == null) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    // the training in Historie points at the library workout, or at the workout as the group carried it
    val workoutId = preview.libraryId?.takeIf { WorkoutLibrary.byId(it) != null } ?: preview.document?.let(KeptWorkouts::key) ?: GROUP_WORKOUT_ID
    var later by rememberSaveable(run) { mutableStateOf(false) }
    val lobbyAtStart = remember(run) { (state.step as? GroupStep.InLobby)?.lobby }
    val wvm: WorkoutViewModel = viewModel(key = "group-workout-$run") {
        // the same light target on a rest as in the solo workout
        val workout = RestTargets.apply(Workout(preview.name, preview.blocks), preview.ftpW)
        val id = workoutId
        val ftp = EffectiveFtp(preview.ftpW, preview.ftpEstimated)
        val provider = WorkoutSourceProvider(host.devices)
        WorkoutViewModel(
            workout, host.speaker, sourcesProvider = { scope -> provider.create(scope, false) },
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
            sessionInfo = SessionInfo(id, ftp), zones = profile.heartRateZones(vm.currentYear),
            runner = GroupRunner(workout, id, ftp, controller::elapsedMs),
            powerDisplay = vm.powerDisplay, energyStore = host.data.sessions,
        ).also { model ->
            // somebody else's workout can be kept afterwards; remembered now, while the group still has it
            val document = preview.document
            val maker = lobbyAtStart?.takeIf { !it.starter }?.members?.firstOrNull { it.starter }?.name
            if (document != null && maker != null) {
                model.viewModelScope.launch { controller.kept?.remember(WorkoutOffer(id, preview.name, document, maker)) }
            }
            // in the view model's own scope, not in the composition: the others keep seeing this rower also while the app is not on screen
            model.viewModelScope.launch {
                model.ui.collect { controller.observe(rowingStatus(it.engine, it.ergDot == ConnectionDot.CONNECTED)) }
            }
            // stopped before the end: the others see this rower leave instead of standing still on their screens
            model.viewModelScope.launch { model.summary.collect { if (it != null && !it.completed) controller.leave() } }
        }
    }
    val ui by wvm.ui.collectAsState()
    val frame by controller.peloton.collectAsState()
    val leave = {
        controller.leave()
        vm.leaveWorkout()
    }
    // whose group and how many are still in it; gone when this phone lost the group
    val note = (state.step as? GroupStep.InLobby)?.lobby?.members?.takeIf { frame != null }?.let { members ->
        members.firstOrNull { it.starter }?.let { counted(frame?.rowers ?: 0, Res.string.grp_under_bar_one, Res.string.grp_under_bar, shortName(it.name, 12), frame?.rowers ?: 0) }
    }
    WorkoutRoute(
        wvm, host,
        onExit = leave,
        summaryExtra = { controller.kept?.let { if (!later) KeepWorkoutCard(it, workoutId) { later = true } } },
        note = note,
        onSaveFtp = vm::saveFtpFromTest, knownFtpW = profile.ftpW,
        band = { PelotonBand(frame, ui.workout, ui.engine.blockIndex, ui.engine.blockFraction) },
        card = frame?.takeIf { it.restRows.isNotEmpty() }?.let { rest ->
            { RestStanding(rest, ui.engine.live.powerW, ui.engine.block.target as? Target.Power) }
        },
        end = { summary, own ->
            // the result of the group; the own numbers (and what to do with them) one tap away
            var mine by rememberSaveable { mutableStateOf(false) }
            val result = frame?.result
            // stopped early, or the group was lost: there is no result to wait for
            val group = summary.completed && frame != null
            when {
                !group -> own(leave)
                mine -> own { mine = false }
                else -> GroupResultScreen(
                    result, contentNames().workoutName(preview.libraryId, preview.name), preview.blocks.sumOf { it.durationSec } * 1000L,
                    preview.blocks.map { contentNames().blockName(preview.libraryId, it.name) },
                    profile.name, onDone = leave, onOwnWorkout = { mine = true },
                    keep = { controller.kept?.let { if (!later) KeepWorkoutCard(it, workoutId) { later = true } } },
                )
            }
        },
    )
}
