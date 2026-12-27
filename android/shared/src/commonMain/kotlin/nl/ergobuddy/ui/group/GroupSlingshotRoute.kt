package nl.ergobuddy.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.slingshot.SlingshotHistory
import nl.ergobuddy.core.slingshot.SlingshotPhase
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupRoundsUi
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.RoundsRow
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.slingshot.GroupSlingshotView
import nl.ergobuddy.ui.slingshot.SlingshotResultUi
import nl.ergobuddy.ui.slingshot.SlingshotRoute
import nl.ergobuddy.ui.slingshot.SlingshotViewModel
import nl.ergobuddy.ui.slingshot.metresText
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** In the rest between two shots only so many rows fit beside the scene; the own row is always among them. */
private const val ROWS_IN_REST = 5

/** Slingshot of a group: the solo screen on the group's clock without a ghost, the standing in every rest and at the end. */
@Composable
fun GroupSlingshotRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val playing = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game == Game.Slingshot }
    if (!playing) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val svm: SlingshotViewModel = viewModel(key = "group-slingshot-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        SlingshotViewModel(
            SlingshotHistory(null, null), host.speaker, sourcesProvider = { scope -> provider.create(scope, false) },
            sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            report = controller::report, startsInMs = controller::startsInMs,
        )
    }
    val rounds by controller.rounds.collectAsState()
    val ui by svm.ui.collectAsState()
    SlingshotRoute(
        svm, host,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupSlingshotView(
            overlay = {
                val phase = ui.state.phase
                if (phase == SlingshotPhase.REST || phase == SlingshotPhase.FINISHED) rounds?.let { RestStandings(it) }
            },
            onStop = controller::leave,
            result = { own, save, discard -> GroupSlingshotResult(rounds, own, save, discard) },
        ),
    )
}

/** The first rows, with the own row in the last place of them when it is further down. */
private fun top(rows: List<RoundsRow>): List<RoundsRow> {
    val first = rows.take(ROWS_IN_REST)
    val mine = rows.firstOrNull { it.you }
    return if (mine == null || mine in first) first else first.dropLast(1) + mine
}

/** The shot of the round that just ended and the totals, on the right of the scene. */
@Composable
internal fun RestStandings(rounds: GroupRoundsUi) {
    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 70.dp), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.94f)).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Standing(stringResource(Res.string.gsl_round, rounds.round), top(rounds.ofRound))
            Standing(stringResource(Res.string.gsl_total), top(rounds.totals))
        }
    }
}

@Composable
private fun Standing(title: String, rows: List<RoundsRow>) {
    Column(Modifier.widthIn(min = 140.dp, max = 190.dp)) {
        Muted(title, size = 12)
        for (row in rows) StandingRow(row, 14)
    }
}

@Composable
private fun StandingRow(row: RoundsRow, size: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt("${row.place}", size, weight = FontWeight.Bold)
        Txt(row.name, size, Modifier.weight(1f), weight = if (row.you) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        val points = row.points
        Txt(
            if (points == null) stringResource(Res.string.gsl_no_score) else stringResource(Res.string.gsl_metres, metresText(Game.Slingshot.metres(points))),
            size, weight = if (points == null) FontWeight.Normal else FontWeight.Bold, color = if (points == null) Palette.mute else Palette.ink,
        )
    }
}

@Composable
internal fun GroupSlingshotResult(rounds: GroupRoundsUi?, own: SlingshotResultUi, onSave: () -> Unit, onDiscard: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) { PageBody {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Title(stringResource(Res.string.gsl_result), size = 26)
            Muted(stringResource(Res.string.gsl_result_sub, rounds?.totals?.size ?: 0), size = 13)
        }
        Card(Modifier.fillMaxWidth(), radius = 22.dp) {
            for (row in rounds?.totals.orEmpty()) StandingRow(row, 18)
        }
        if (rounds?.final == false) Muted(stringResource(Res.string.gsl_provisional), size = 13)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                stringResource(if (own.saved) Res.string.race_saved else Res.string.slingshot_save), onSave, Modifier.weight(1f), ButtonStyle.PRIMARY,
                icon = Glyph.CHECK, enabled = !own.saved, height = 48.dp,
            )
            PillButton(stringResource(Res.string.slingshot_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 48.dp)
        }
    }
} }
