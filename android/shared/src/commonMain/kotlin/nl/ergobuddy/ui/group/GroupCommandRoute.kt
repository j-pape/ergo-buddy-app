package nl.ergobuddy.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.command.CommandRun
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.command.CommandPlayerUi
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.command.CommandCrowd
import nl.ergobuddy.ui.game.command.commandBuild
import nl.ergobuddy.ui.game.frame.CommandGame
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.GroupGameView
import nl.ergobuddy.ui.game.frame.SoloGameRoute
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The same text gives the same number on every phone, on every platform (FNV-1a over the characters). */
internal fun seedOf(text: String): Long {
    var h = -3750763034362895579L
    for (c in text) { h = h xor c.code.toLong(); h *= 1099511628211L }
    return h
}

/**
 * Commando of a group: the same series of orders on every phone (from the seed of the group's start), each phone judges its own rowing and tells the group only
 * the number of the order it is at and whether it is out. Who is out sits in the water by the duck and watches; the last one in wins.
 */
@Composable
fun GroupCommandRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    val playing = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game == Game.Command }
    if (!playing) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val board by controller.board.collectAsState()
    val playRun by controller.run.collectAsState()
    val firstRun = remember(run) { playRun }
    // "Nog een keer!": the starter started again, the screen begins afresh
    LaunchedEffect(playRun) { if (playRun != firstRun && playRun != 0L) vm.openGroupCommand() }
    val seedText = board?.seed ?: return
    val build = remember(seedText) {
        commandBuild(
            seedOf(seedText),
            CommandCrowd(
                players = { controller.board.value?.rowers.orEmpty().filter { it.you || !it.gone }.map { CommandPlayerUi(it.id, it.name, it.you, it.out) } },
                footer = { left, total -> getString(Res.string.cmd_footer_group, left.toString(), total.toString()) },
            ),
        )
    }
    val gvm: SoloGameViewModel = viewModel(key = "group-command-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        val records = vm.sessions.value.map { it.record }
        SoloGameViewModel(
            CommandGame, build, GameHistory(null, null), FtpBasis.of(profile, records), host.speaker,
            sourcesProvider = { scope -> provider.create(scope, false) }, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
            zones = profile.heartRateZones(vm.currentYear), startsInMs = controller::startsInMs,
            onTick = { _, r, _ -> (r as? CommandRun)?.let { controller.live(it.reached, it.good, out = it.over) } },
            onEnd = { o ->
                val reached = (o.detail["reached"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
                controller.live(reached, o.score, out = (o.detail["fell"] as? kotlinx.serialization.json.JsonPrimitive)?.content != "0", final = true)
            },
            seed = seedOf(seedText),
        )
    }
    SoloGameRoute(
        gvm, build, host,
        onExit = { controller.leave(); vm.open(NavItem.WORKOUTS) },
        group = GroupGameView(
            overlay = {},
            // stopping early is dropping out: the others see the rower in the water
            onStop = { controller.live(0, 0, out = true, final = true); controller.leave() },
            result = { own, save, discard -> CommandGroupResult(board, own, controller::again, save, discard) },
        ),
    )
}

/** The end of Commando of a group: the last ones in first, then by the order they fell on. */
@Composable
private fun CommandGroupResult(board: GameBoard?, own: FrameResult, onAgain: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE0E0), Color(0xFFFFF1DE))))) {
        val s = (if (maxWidth > maxHeight) maxWidth.value / 822f else maxWidth.value / 411f).coerceIn(0.8f, 1.6f)
        val texts = board?.rowers.orEmpty().associate { it.id to (if (it.out) stringResource(Res.string.cmd_board_out, it.value.toString()) else stringResource(Res.string.cmd_board_in)) }
        val lines = boardLines(board?.rowers.orEmpty(), { if (it.out) 1_000L - it.value else 0L }) { texts[it.id].orEmpty() }
        Column(Modifier.fillMaxSize().padding(horizontal = (24 * s).dp, vertical = (10 * s).dp), verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(stringResource(Res.string.cmd_board_title), 24f, s, weight = FontWeight.Bold, maxLines = 2)
                if (board?.rowers?.any { !it.final && !it.gone && !it.you } == true) GameText(stringResource(Res.string.board_provisional), 12f, s, color = Palette.mute, maxLines = 2)
                BoardRows(shownBoard(lines, all = 12), s)
                if (board?.starter == false) GameText(stringResource(Res.string.board_wait_starter), 12f, s, color = Palette.mute, maxLines = 2)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (board?.starter == true) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1f), ButtonStyle.PRIMARY, icon = Glyph.CHECK, height = 44.dp)
                PillButton(stringResource(if (own.saved) Res.string.race_saved else Res.string.slingshot_save), onSave, Modifier.weight(1f), if (board?.starter == true) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY, enabled = !own.saved, height = 44.dp)
                PillButton(stringResource(Res.string.slingshot_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 44.dp)
            }
        }
    }
}
