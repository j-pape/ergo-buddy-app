package nl.ergobuddy.ui.group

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.bingo.BingoHistory
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupRoundsUi
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.RoundsRow
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.bingo.BingoResultUi
import nl.ergobuddy.ui.bingo.BingoRoute
import nl.ergobuddy.ui.bingo.BingoViewModel
import nl.ergobuddy.ui.bingo.GroupBingoView
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** With more than this many rowers: the top three and the own neighbours. */
private const val ALL_ROWS = 6

/** Bingo of a group: the solo screen with the group's targets on the group's clock, the standing in every rest and at the end. */
@Composable
fun GroupBingoRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val level = remember(run) { ((state.step as? GroupStep.InLobby)?.lobby?.preview?.game as? Game.Bingo)?.level }
    if (level == null) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val bvm: BingoViewModel = viewModel(key = "group-bingo-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        BingoViewModel(
            level, BingoHistory(null, null), host.speaker, sourcesProvider = { scope -> provider.create(scope, false) },
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            explain = !vm.hasPlayedBingo(), groupTargets = { controller.draw.value }, report = controller::report, startsInMs = controller::startsInMs,
        )
    }
    OnceMore(controller, run, keep = bvm::save, reopen = vm::openGroupBingo)
    val rounds by controller.rounds.collectAsState()
    BingoRoute(
        bvm, host,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupBingoView(
            standing = { compact, round, own, s -> rounds?.let { BingoStanding(it, compact, round, own, s) } },
            onStop = controller::leave,
            result = { own, save, discard -> AgainFooter(controller, keep = bvm::save) { GroupBingoResult(level, rounds, own, save, discard) } },
        ),
    )
}

/** Everybody up to six; else the top three, the own neighbours and a line for each stretch left out before them. */
private fun bingoRows(rows: List<RoundsRow>): List<StandLine> = if (rows.size <= ALL_ROWS) rows.map { StandLine(it) } else shownRows(rows).dropLastWhile { it.row == null }

/** The standing after a round, in the design size of 700 x 330: large with the own round next to it, or [compact] on the left of the tombola. */
@Composable
internal fun BingoStanding(rounds: GroupRoundsUi, compact: Boolean, round: Int, ownRoundPoints: Int, s: Float) {
    val count = rounds.totals.size
    val many = count > ALL_ROWS
    val mine = rounds.totals.firstOrNull { it.you }
    val ofRound = rounds.ofRound.associate { it.id to it.points }
    val x = if (compact) 16f else 48f
    val top = if (many) 70f else 72f
    Column(Modifier.offset((x * s).dp, (top * s).dp).width(((if (compact) 256f else 400f) * s).dp), verticalArrangement = Arrangement.spacedBy(((if (many) 2 else 4) * s).dp)) {
        if (many && mine != null && !compact) GameText(stringResource(Res.string.gbi_stand_after, round, ordinal(mine.place), count), 17f, s, weight = FontWeight.Bold)
        for (line in bingoRows(rounds.totals)) {
            val row = line.row
            if (row == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { GameText(counted(line.hidden, Res.string.gsl_others_one, Res.string.gsl_others, line.hidden), 11f, s, color = Palette.mute) }
                continue
            }
            BingoRow(row, (if (many) 29f else 38f), if (compact) 15f else 18f, s) {
                if (!compact) ofRound[row.id]?.let { GameText(stringResource(Res.string.gbi_round_plus, it), 12f, s, color = if (row.you) Palette.ink else Palette.mute) }
                GameText("${row.points ?: 0}", if (compact) 15f else 18f, s, weight = FontWeight.Bold)
            }
        }
    }
    if (compact) return
    Column(
        Modifier.offset((478 * s).dp, (72 * s).dp).width((200 * s).dp).clip(RoundedCornerShape((16 * s).dp)).background(Color.White).padding((14 * s).dp),
    ) {
        GameText(stringResource(Res.string.gbi_your_round_caps), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
        // the same figure as in the list
        GameText("+${rounds.ofRound.firstOrNull { it.you }?.points ?: ownRoundPoints}", 56f, s, weight = FontWeight.Bold)
        val place = rounds.ofRound.firstOrNull { it.you }?.place
        GameText(
            if (many && place != null) stringResource(Res.string.gbi_round_place, round, ordinal(place), count) else stringResource(Res.string.bingo_points_in_round, round),
            12f, s, color = Palette.mute, maxLines = 2,
        )
    }
    Box(Modifier.offset((478 * s).dp, (200 * s).dp).width((200 * s).dp)) { GameText(stringResource(Res.string.bingo_soon_draw), 15f, s, color = Palette.mute, maxLines = 3) }
}

@Composable
private fun BingoRow(row: RoundsRow, height: Float, size: Float, s: Float, end: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height((height * s).dp).clip(RoundedCornerShape((12 * s).dp)).background(if (row.you) Palette.accent else Color.White.copy(alpha = 0.6f))
            .padding(horizontal = (10 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8 * s).dp),
    ) {
        Box(Modifier.width((20 * s).dp)) { GameText("${row.place}", size - 2, s, weight = FontWeight.Bold) }
        Box(
            Modifier.size((22 * s).dp).clip(CircleShape).background(if (row.you) Palette.ink else RaceBoatColours[(row.colour ?: 0).mod(RaceBoatColours.size)]),
            contentAlignment = Alignment.Center,
        ) {
            GameText(if (row.you) stringResource(Res.string.race_you) else row.letters.orEmpty(), 9f, s, weight = FontWeight.Bold, color = if (row.you) Color.White else Palette.ink)
        }
        Box(Modifier.weight(1f)) { GameText(if (row.you) stringResource(Res.string.race_you) else row.name, size, s, weight = FontWeight.Bold) }
        end()
    }
}

/** The end: place, name and points of everybody; under the own row the own bingos and longest row, which only this phone knows. */
@Composable
internal fun GroupBingoResult(level: BingoLevel, rounds: GroupRoundsUi?, own: BingoResultUi, onSave: () -> Unit, onDiscard: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFFFFF0DC))) {
        val s = (if (maxWidth > maxHeight) minOf(maxWidth.value / 700f, maxHeight.value / 370f) else maxWidth.value / 411f).coerceIn(0.85f, 1.5f)
        Column(Modifier.fillMaxSize().padding(horizontal = (24 * s).dp, vertical = (8 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            val mine = rounds?.totals?.firstOrNull { it.you }
            val points = mine?.points ?: own.attempt.points
            GameText(
                if (mine == null || mine.place == 1) stringResource(Res.string.gbi_won, points) else stringResource(Res.string.gbi_placed, ordinal(mine.place), points),
                22f, s, weight = FontWeight.Bold, maxLines = 2,
            )
            GameText(stringResource(Res.string.gbi_sub, bingoLevelName(level)), 12f, s, color = Palette.mute)
            if (rounds?.final == false) GameText(stringResource(Res.string.gbi_provisional), 12f, s, color = Palette.mute)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { GameText(stringResource(Res.string.bingo_points_total_caps), 11f, s, weight = FontWeight.Bold, color = Palette.mute) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                for (row in rounds?.totals.orEmpty()) {
                    BingoRow(row, 27f, 15f, s) { GameText("${row.points ?: 0}", 17f, s, weight = FontWeight.Bold) }
                    if (row.you) Box(Modifier.padding(start = (40 * s).dp)) {
                        val longest = own.attempt.rounds.maxOfOrNull { it.streakBest } ?: 0
                        GameText(stringResource(Res.string.gbi_own, own.attempt.hits, longest), 12f, s, color = Palette.mute)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(if (own.saved) Res.string.race_saved else Res.string.bingo_save), onSave, Modifier.weight(1f), ButtonStyle.PRIMARY, enabled = !own.saved, height = 36.dp)
                PillButton(stringResource(Res.string.bingo_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 36.dp)
            }
        }
    }
}
