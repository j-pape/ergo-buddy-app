package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.counted
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.dive.DiveRoute
import nl.ergobuddy.core.dive.DiveRun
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
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.dive.drawSub
import nl.ergobuddy.ui.game.dive.yOf
import nl.ergobuddy.ui.game.frame.DiveGame
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.GroupGameView
import nl.ergobuddy.ui.game.frame.SoloGameRoute
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.game.frame.thousands
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * Schatduiken of a group: the solo screen on the shared clock. The others are drawn as transparent submarines with their initials at the depth they report,
 * and the standing (the points) takes the place of the three tiles, with the own figures in a row under it. Only the depth and the points are sent.
 */
@Composable
fun GroupDiveRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val game = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game as? Game.Dive }
    if (game == null) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val playRun by controller.run.collectAsState()
    val firstRun = remember(run) { playRun }
    // "Nog een keer!": the starter started again, the screen begins afresh
    LaunchedEffect(playRun) { if (playRun != firstRun && playRun != 0L) vm.openGroupDive() }
    val route = DiveRoute.of(game.route.id) ?: DiveRoute.REEF
    val build = DiveGame.build!!
    val gvm: SoloGameViewModel = viewModel(key = "group-dive-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        val records = vm.sessions.value.map { it.record }
        SoloGameViewModel(
            DiveGame, build, GameHistory.of(records, DiveGame.spec, route.id), FtpBasis.of(profile, records), host.speaker,
            sourcesProvider = { scope -> provider.create(scope, false) }, usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
            zones = profile.heartRateZones(vm.currentYear), startsInMs = controller::startsInMs,
            onTick = { _, r, _ -> (r as? DiveRun)?.let { controller.live(it.depth.toInt().coerceIn(0, 100), it.points) } },
            onEnd = { o -> controller.live(0, o.score, final = true) }, option = route.id,
        )
    }
    val ui by gvm.ui.collectAsState()
    val board by controller.board.collectAsState()
    SoloGameRoute(
        gvm, build, host,
        onExit = { controller.leave(); vm.open(NavItem.WORKOUTS) },
        group = GroupGameView(
            overlay = { DiveOthers(board, ui.spm, ui.heartRate, ui.splitSec) },
            onStop = controller::leave,
            result = { own, save, discard -> DiveGroupResult(board, own, controller::again, save, discard) },
        ),
    )
}

private val Ghosts = Color(0xFFFFE9B0)

/** The others as transparent submarines in the water, and the standing on the right. Everything is drawn in design units of 822 x 369 like the frame. */
@Composable
internal fun DiveOthers(board: GameBoard?, spm: Int?, heartRate: Int?, splitSec: Int?) {
    val rowers = board?.rowers.orEmpty()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = minOf(maxWidth.value / 822f, maxHeight.value / 369f)
        val stageX = (maxWidth - (822 * s).dp) / 2
        val density = LocalDensity.current.density
        // only the five nearest in the standing are drawn, with their initials: twenty submarines would be a mess
        val mine = rowers.firstOrNull { it.you }?.score ?: 0
        val others = rowers.filter { !it.you && !it.gone && !it.out }.sortedBy { kotlin.math.abs(it.score - mine) }.take(5)
        Canvas(Modifier.fillMaxSize()) {
            val u = s * density
            val ox = stageX.toPx()
            for ((i, r) in others.withIndex()) {
                val x = 84f + (i % 5) * 20f
                drawSub(this, ox + x * u, yOf(r.value.coerceIn(0, 100).toFloat()) * u, u * 0.55f, Ghosts, 0.6f)
            }
        }
        for ((i, r) in others.withIndex()) {
            val x = 84f + (i % 5) * 20f
            val y = yOf(r.value.coerceIn(0, 100).toFloat())
            Box(Modifier.offset(stageX + ((x + 12f) * s).dp, ((y - 22f) * s).dp).clip(RoundedCornerShape(50)).background(Color(0xCCFFFFFF)).padding(horizontal = (4 * s).dp)) {
                GameText(r.letters.orEmpty(), 9f, s, weight = FontWeight.Bold)
            }
        }
        val lines = boardLines(rowers, { -it.score.toLong() }) { thousands(it.score) }
        Column(
            Modifier.offset(stageX + (598 * s).dp, (58 * s).dp).width((216 * s).dp).height((308 * s).dp).shadow((3 * s).dp, RoundedCornerShape((18 * s).dp)).clip(RoundedCornerShape((18 * s).dp))
                .background(Color.White).padding(horizontal = (10 * s).dp, vertical = (8 * s).dp),
            verticalArrangement = Arrangement.spacedBy((4 * s).dp),
        ) {
            GameText(counted(lines.size, Res.string.board_title_one, Res.string.board_title, lines.size), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
            Box(Modifier.weight(1f)) { BoardRows(shownBoard(lines), s) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Mini(stringResource(Res.string.board_spm), spm?.toString() ?: "–", s)
                Mini(stringResource(Res.string.board_hr), heartRate?.toString() ?: "–", s)
                Mini(stringResource(Res.string.board_split), splitSec?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: "–", s)
            }
        }
    }
}

@Composable
private fun Mini(label: String, value: String, s: Float) {
    Column { GameText(label, 10f, s, color = Palette.mute); GameText(value, 22f, s, weight = FontWeight.Bold) }
}

/** The end of Schatduiken of a group: the standing of everybody, "Nog een keer!" for the starter, and what to do with the own game. */
@Composable
private fun DiveGroupResult(board: GameBoard?, own: FrameResult, onAgain: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFDDF1FA), Color(0xFFFFF1DE))))) {
        val s = (if (maxWidth > maxHeight) maxWidth.value / 822f else maxWidth.value / 411f).coerceIn(0.8f, 1.6f)
        val lines = boardLines(board?.rowers.orEmpty(), { -it.score.toLong() }) { thousands(it.score) }
        Column(Modifier.fillMaxSize().padding(horizontal = (24 * s).dp, vertical = (10 * s).dp), verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(stringResource(Res.string.board_done_title, thousands(own.outcome.score)), 24f, s, weight = FontWeight.Bold, maxLines = 2)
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
