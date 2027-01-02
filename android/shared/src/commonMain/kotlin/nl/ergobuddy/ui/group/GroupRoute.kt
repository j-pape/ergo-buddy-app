package nl.ergobuddy.ui.group

import androidx.compose.runtime.Composable
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.GroupStep
import kotlinx.coroutines.delay
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.bingo.BingoNames
import nl.ergobuddy.core.game.SoloGameNames
import nl.ergobuddy.core.group.GroupLibrary
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.contentTexts
import nl.ergobuddy.core.race.RaceNames
import nl.ergobuddy.core.slingshot.SlingshotNames
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.library.resolveContext
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupWorkoutRef
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.SettingsPage

/** The group screens wired to the controller. */
@Composable
fun GroupRoute(
    vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, landscape: Boolean,
    entry: GroupEntry = GroupEntry.Join,
    /** Where Back goes: the page that "Start groep" was pressed on, or the Workouts tab. */
    back: nl.ergobuddy.ui.app.Screen = nl.ergobuddy.ui.app.Screen.Tab(NavItem.WORKOUTS),
) {
    val state by controller.state.collectAsState()
    val connections by host.devices.connections.collectAsState()
    val rower = connections.values.any { it.kind != BleDeviceKind.HEART_RATE && it.state is ErgConnState.Connected }
    LaunchedEffect(controller, rower) { controller.setRowerConnected(rower) }
    val account = host.account?.state?.collectAsState()
    LaunchedEffect(host.account) { host.account?.refresh() }
    val year = vm.currentYear
    val linked = account?.value?.status?.state == AccountStatus.State.LINKED
    // only a linked app can make a group, and it talks to the server already
    LaunchedEffect(controller, linked) { if (linked) controller.askGames() }
    val games by controller.games.collectAsState()
    // the name that goes with a game is the Dutch one (it is kept); the screens name a game by what it is (gameName)
    val dutch = contentTexts(Language.CANONICAL).workouts
    fun game(id: String, ref: GroupWorkoutRef.Game, canonical: String) = GroupChoice(id, dutch[canonical]?.name ?: canonical, 0, ref)
    val on = { type: String -> type in games && host.raceEnabled }
    val races = if (on("race")) nl.ergobuddy.core.race.RaceCourse.ALL.map { game("race-${it.id}", GroupWorkoutRef.Game("race", course = it.id), RaceNames.workoutId(it)) } else emptyList()
    val slingshot = if (on("slingshot")) listOf(game("slingshot", GroupWorkoutRef.Game("slingshot"), SlingshotNames.WORKOUT_ID)) else emptyList()
    val climb = if (on("climb")) listOf(game("climb", GroupWorkoutRef.Game("climb"), SoloGameNames.CLIMB_ID)) else emptyList()
    // the starter picks the level
    val bingo = if (on("bingo")) nl.ergobuddy.core.group.BingoLevel.entries.map { game("bingo-${it.id}", GroupWorkoutRef.Game("bingo", level = it.id), BingoNames.WORKOUT_ID) } else emptyList()
    val dive = if (on("dive")) nl.ergobuddy.core.group.DiveRoute.entries.map { game("dive-${it.id}", GroupWorkoutRef.Game("dive", route = it.id), SoloGameNames.DIVE_ID) } else emptyList()
    val command = if (on("command")) listOf(game("command", GroupWorkoutRef.Game("command"), SoloGameNames.COMMAND_ID)) else emptyList()
    val tug = if (on("tug")) listOf(game("tug", GroupWorkoutRef.Game("tug"), SoloGameNames.TUG_ID)) else emptyList()
    val knockout = if (on("knockout")) nl.ergobuddy.core.group.KnockoutMeasure.entries.map { game("knockout-${it.id}", GroupWorkoutRef.Game("knockout", measure = it.id), SoloGameNames.KNOCKOUT_ID) } else emptyList()
    val workouts = remember(profile, year) {
        GroupLibrary.offers(profile.resolveContext(year))
            .map { GroupChoice(it.template.id, it.template.name, (it.totalSec + 30) / 60, GroupWorkoutRef.Library(it.template.id)) }
    }
    val board by controller.board.collectAsState()
    val context = GroupContext(
        name = profile.name.trim().substringBefore(' ').take(20),
        linked = linked,
        choices = races + slingshot + climb + bingo + dive + tug + command + knockout + workouts,
        nowMs = vm.nowMs,
        utcOffsetMinutes = vm::utcOffsetMinutes,
        clock = { vm.nowMs },
        lobbyExtra = if (board?.game == nl.ergobuddy.core.group.Game.Tug) {
            { TugTeamsCard(board, controller::drawTeams, controller::assign) }
        } else null,
    )
    val actions = GroupActions(
        onLookup = controller::lookup,
        onJoin = controller::join,
        onCreate = { name, choice, plannedAt -> controller.create(name, choice.ref, choice.name, plannedAt) },
        onLeave = controller::leave,
        onRemove = controller::remove,
        onStart = controller::start,
        onCancelStart = controller::cancelStart,
        onDismiss = controller::dismiss,
        onShare = host::shareText,
        onAccount = { vm.openSettings(SettingsPage.ACCOUNT) },
        onEnterCode = vm::openGroup,
        onBack = { vm.navigateTo(back) },
        onResume = controller::resume,
        onForget = controller::forget,
    )
    val lobby = (state.step as? GroupStep.InLobby)?.lobby
    val display = nl.ergobuddy.ui.components.LocalPowerDisplay.current.display
    val firstLines = remember(lobby?.preview, display, host.speaker.language) {
        lobby?.preview?.let { VoiceTemplates.of(host.speaker.language).blockLines(it.blocks, 0, display, it.libraryId) }.orEmpty()
    }
    // a game's own screen counts down itself
    val game = lobby?.preview?.game
    CountdownVoice(lobby != null && game == null, controller.countdown, firstLines, lobby?.startsInSec) { host.speaker }
    // the workout is in landscape: the phone turns (at the latest) when the countdown begins, not after it
    val counting = lobby?.startsInSec != null
    DisposableEffect(counting) {
        if (counting) host.lockLandscape(true)
        onDispose { if (counting) host.lockLandscape(false) }
    }
    KeepScreenOn(host, lobby, vm.nowMs)
    val begun = lobby?.startsInSec == 0 && lobby.preview != null && game == null
    LaunchedEffect(begun) { if (begun) vm.openGroupWorkout() }
    // a race: to its screen as soon as the countdown begins, so that the rower is connected and counted down there
    val racing = game is nl.ergobuddy.core.group.Game.Race && lobby?.startsInSec != null
    LaunchedEffect(racing) { if (racing) vm.openGroupRace() }
    val slinging = game == nl.ergobuddy.core.group.Game.Slingshot && lobby?.startsInSec != null
    LaunchedEffect(slinging) { if (slinging) vm.openGroupSlingshot() }
    val climbing = game == nl.ergobuddy.core.group.Game.Climb && lobby?.startsInSec != null
    LaunchedEffect(climbing) { if (climbing) vm.openGroupClimb() }
    val drawing = game is nl.ergobuddy.core.group.Game.Bingo && lobby?.startsInSec != null
    LaunchedEffect(drawing) { if (drawing) vm.openGroupBingo() }
    val diving = game is nl.ergobuddy.core.group.Game.Dive && lobby?.startsInSec != null
    LaunchedEffect(diving) { if (diving) vm.openGroupDive() }
    val commanding = game == nl.ergobuddy.core.group.Game.Command && lobby?.startsInSec != null
    LaunchedEffect(commanding) { if (commanding) vm.openGroupCommand() }
    val tugging = game == nl.ergobuddy.core.group.Game.Tug && lobby?.startsInSec != null
    LaunchedEffect(tugging) { if (tugging) vm.openGroupTug() }
    val falling = game is nl.ergobuddy.core.group.Game.Knockout && lobby?.startsInSec != null
    LaunchedEffect(falling) { if (falling) vm.openGroupKnockout() }
    GroupPage(state, context, actions, landscape, entry)
}

/** A lobby this long before a planned start, or waiting this long, lets the screen sleep again. */
private const val AWAKE_MS = 30 * 60_000L

@Composable
private fun KeepScreenOn(host: AppHost, lobby: Lobby?, nowMs: Long) {
    val waiting = lobby != null && lobby.startsInSec == null
    val soon = lobby?.plannedAtMs?.let { it - nowMs <= AWAKE_MS } ?: true
    val on = lobby != null && (!waiting || soon)
    LaunchedEffect(on, waiting) {
        host.keepScreenOn(on)
        if (on && waiting) {
            delay(AWAKE_MS)
            host.keepScreenOn(false)
        }
    }
    DisposableEffect(Unit) { onDispose { host.keepScreenOn(false) } }
}
