package nl.ergobuddy.ui.climb

import nl.ergobuddy.ui.components.counted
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.ClimbGame
import nl.ergobuddy.ui.game.frame.FrameLayout
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GroupGameView
import nl.ergobuddy.ui.game.frame.SoloGameRoute
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.game.frame.splitText
import nl.ergobuddy.ui.game.frame.thousands
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/** With more than this many rowers: the top three, the own neighbours and a line for the others. */
private const val ALL_ROWS = 6

/**
 * Bergop of a group: the solo screen on the group's clock, everybody pushing a rock up the same mountain. Only the height goes over the network, once a
 * second and every 5 s at the latest as far as the controller sends it; the others are small rocks on the slope, the standing takes the place of the three
 * tiles. At the end the standing stays on the result and the starter can play once more.
 */
@Composable
fun GroupClimbRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val playing = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game == Game.Climb }
    if (!playing) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val board by controller.board.collectAsState()
    // the starter played once more: this screen begins afresh
    val groupRun by controller.run.collectAsState()
    val first = remember(run) { groupRun }
    LaunchedEffect(groupRun) { if (groupRun != first && groupRun != 0L) vm.openGroupClimb() }
    val gvm: SoloGameViewModel = viewModel(key = "group-climb-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        val build = ClimbBuild.build
        SoloGameViewModel(
            ClimbGame, build, GameHistory(null, null), FtpBasis.of(profile, vm.sessions.value.map { it.record }), host.speaker,
            sourcesProvider = { scope -> provider.create(scope, false) }, usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
            zones = profile.heartRateZones(vm.currentYear), startsInMs = controller::startsInMs,
            onTick = { _, r, _ -> controller.live((r as ClimbRun).height.toInt()) },
            onEnd = { o -> controller.live(o.score, final = true) },
        )
    }
    val ui by gvm.ui.collectAsState()
    val others = remember(board?.rowers?.size) { ClimbPainter.OtherRocks(board?.rowers?.count { !it.you } ?: 0) }
    LaunchedEffect(board) {
        val b = board ?: return@LaunchedEffect
        var i = 0
        for (r in b.rowers) if (!r.you && i < others.count) { others.metres[i] = r.value.toDouble(); others.color[i] = colourOf(r).toArgb(); others.letters[i] = r.letters.orEmpty(); i++ }
    }
    val build = remember(others) {
        GameBuild(
            create = { ClimbRun() }, intro = {}, scene = { input -> ClimbScene(input, others) },
            // the standing of everybody comes first on the result, with the winner; then what Bergop shows of the own game
            resultExtra = { info -> Standings(board, expanded = true, result = true); ClimbBuild.build.resultExtra(info) },
        )
    }
    val scope = rememberCoroutineScope()
    SoloGameRoute(
        gvm, build, host,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        onAgain = if (board?.starter == true) ({ save -> scope.launch { save(); controller.again() } }) else null,
        group = GroupGameView(
            overlay = { Standing(board, ui.spm, ui.heartRate, ui.splitSec, ui.watts) },
            onStop = controller::leave,
            result = { own, save, discard ->
                val res = own
                nl.ergobuddy.ui.game.frame.SoloGameResultScreen(
                    ClimbGame, res, build, onSave = save, onDiscard = discard,
                    onAgain = if (board?.starter == true) ({ scope.launch { gvm.saveNow(); controller.again() } }) else null,
                )
            },
        ),
    )
}

private fun colourOf(r: BoardRower): Color = RaceBoatColours[(r.colour ?: 0).mod(RaceBoatColours.size)]

/** One line of the standing: a rower, or how many are left out at this place. */
private class Line(val place: Int, val rower: BoardRower?, val hidden: Int = 0)

/** The rows that fit: everybody up to [ALL_ROWS], else the top three and the own neighbours, with a line for every stretch left out. */
private fun lines(sorted: List<BoardRower>): List<Line> {
    if (sorted.size <= ALL_ROWS) return sorted.mapIndexed { i, r -> Line(i + 1, r) }
    val at = sorted.indexOfFirst { it.you }.coerceAtLeast(0)
    val keep = ((0..2) + (at - 1..at + 1)).filter { it in sorted.indices }.distinct().sorted()
    val out = ArrayList<Line>()
    var last = -1
    for (i in keep) {
        if (i > last + 1) out += Line(0, null, i - last - 1)
        out += Line(i + 1, sorted[i])
        last = i
    }
    if (last < sorted.lastIndex) out += Line(0, null, sorted.lastIndex - last)
    return out
}

/** The standing in place of the three tiles of the frame, with SPM, heart rate and split small underneath: the design "Groep van 20". */
@Composable
internal fun Standing(board: GameBoard?, spm: Int?, hr: Int?, splitSec: Int?, watts: Int?) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = min(maxWidth.value / FrameLayout.WIDTH, maxHeight.value / FrameLayout.HEIGHT)
        val stageX = (maxWidth - (FrameLayout.WIDTH * s).dp) / 2
        Box(
            Modifier.offset(stageX + (FrameLayout.COLUMN_X * s).dp, (58 * s).dp).size((FrameLayout.COLUMN_W * s).dp, (304 * s).dp)
                .shadow((3 * s).dp, RoundedCornerShape((18 * s).dp)).clip(RoundedCornerShape((18 * s).dp)).background(Color.White).padding((10 * s).dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
                Standings(board, expanded = false, s = s)
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Small(stringResource(Res.string.slingshot_spm), spm?.toString() ?: "–", s)
                Small(stringResource(Res.string.gframe_hr_short), hr?.toString() ?: "–", s)
                Small(stringResource(Res.string.gframe_split_short), splitSec?.let(::splitText) ?: "–", s)
            }
        }
    }
}

@Composable
private fun Small(label: String, value: String, s: Float) {
    Column {
        GameText(label, 10f, s, weight = FontWeight.Bold, color = Color(0xFF5F5A7E))
        GameText(value, 22f, s, weight = FontWeight.Bold)
    }
}

/** The standing by height. [expanded] on the result: everybody. */
@Composable
internal fun Standings(board: GameBoard?, expanded: Boolean, s: Float = 1f, result: Boolean = false) {
    if (board == null) return
    val sorted = remember(board.rowers.map { it.id to it.value }) { board.rowers.sortedByDescending { it.value } }
    GameText(stringResource(Res.string.gclimb_standing, sorted.size), 11f, s, weight = FontWeight.Bold, color = Color(0xFF5F5A7E))
    if (result) {
        val done = board.rowers.all { it.final || it.gone }
        val top = sorted.firstOrNull()
        GameText(
            when {
                !done || top == null -> stringResource(Res.string.gclimb_waiting)
                top.you -> stringResource(Res.string.gclimb_you_won, thousands(top.value))
                else -> stringResource(Res.string.gclimb_winner, top.name, thousands(top.value))
            },
            16f, s, weight = FontWeight.Bold, color = Color(0xFF0E7C45),
        )
    }
    val shown = if (expanded) sorted.mapIndexed { i, r -> Line(i + 1, r) } else lines(sorted)
    Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
        for (l in shown) {
            val r = l.rower
            if (r == null) { GameText(counted(l.hidden, Res.string.gclimb_others_one, Res.string.gclimb_others, l.hidden), 11f, s, color = Color(0xFF5F5A7E)); continue }
            Row(
                Modifier.fillMaxWidth().height((24 * s).dp).clip(RoundedCornerShape((10 * s).dp)).background(if (r.you) Palette.accent else Color(0xFFFBF6EE)).padding(horizontal = (6 * s).dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp),
            ) {
                GameText(l.place.toString(), 13f, s, weight = FontWeight.Bold, modifier = Modifier.width((16 * s).dp))
                Box(Modifier.size((18 * s).dp).clip(CircleShape).background(colourOf(r)), contentAlignment = Alignment.Center) { GameText(r.letters.orEmpty(), 8f, s, weight = FontWeight.Bold) }
                GameText(if (r.you) stringResource(Res.string.gclimb_you) else r.name, 13f, s, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                GameText(thousands(r.value), 13f, s, weight = FontWeight.Bold)
            }
        }
    }
}
