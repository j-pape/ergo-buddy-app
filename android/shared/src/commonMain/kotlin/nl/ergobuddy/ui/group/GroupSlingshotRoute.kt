package nl.ergobuddy.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.slingshot.SlingshotConfig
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
import nl.ergobuddy.ui.game.GameHoldButton
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.slingshot.COUNTDOWN_MS
import nl.ergobuddy.ui.slingshot.GroupSlingshotView
import nl.ergobuddy.ui.slingshot.GroupStone
import nl.ergobuddy.ui.slingshot.SlingshotResultUi
import nl.ergobuddy.ui.slingshot.SlingshotRoute
import nl.ergobuddy.ui.slingshot.SlingshotViewModel
import nl.ergobuddy.ui.slingshot.metresText
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** With more than this many rowers: the top three, the own neighbours and a line for the others. */
private const val ALL_ROWS = 6

/** How long the release waits at most for the others' distances, and how much of them is enough. */
private const val HOLD_MS = 1_500L
private const val ENOUGH = 0.75

/** How long the landing stays before the standing covers the scene. */
private const val LANDING_SHOWN_S = 2.5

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
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            report = controller::report, startsInMs = controller::startsInMs, releaseHoldMs = HOLD_MS,
        )
    }
    OnceMore(controller, run, keep = svm::save, reopen = vm::openGroupSlingshot)
    val rounds by controller.rounds.collectAsState()
    val ui by svm.ui.collectAsState()
    // the release waits (at most 1,5 s) until most distances of the round are in, so that the stones leave together
    val shot = ui.state.finished.size
    LaunchedEffect(shot) {
        if (shot == 0) return@LaunchedEffect
        withTimeoutOrNull(HOLD_MS) {
            controller.rounds.first { it != null && it.round == shot && it.ofRound.count { row -> row.points != null } >= ENOUGH * it.ofRound.size }
        }
        svm.visual.others = stones(controller.rounds.value, shot)
        svm.visual.launch(svm.sourceNow() ?: return@LaunchedEffect)
    }
    // who comes in later is seen where it lands
    LaunchedEffect(rounds?.ofRound) { if (rounds != null && rounds!!.round == svm.visual.shotRound) svm.visual.others = stones(rounds, svm.visual.shotRound) }
    val place = placeLine(rounds)
    SlingshotRoute(
        svm, host,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupSlingshotView(
            overlay = {
                val flight = svm.visual.flight
                val now = svm.sourceNow()
                val landed = flight != null && now != null && (now - svm.visual.releaseMs) / 1000.0 > flight.shot.landingT + LANDING_SHOWN_S
                // the countdown to the next round is the solo screen's again
                if (ui.state.phase == SlingshotPhase.REST && landed && ui.state.msLeftInPhase > COUNTDOWN_MS) rounds?.let {
                    RestStandings(it, ((ui.state.msLeftInPhase + 999) / 1000).toInt(), ui.heartRate, ui.voiceOn, svm::toggleVoice) { svm.stop(); controller.leave() }
                }
            },
            onStop = controller::leave,
            result = { own, save, discard -> AgainFooter(controller, keep = svm::save) { GroupSlingshotResult(rounds, own, save, discard) } },
            place = place,
        ),
    )
}

/** "2e van 6 · ronde 4 van 10" from the same standing the stones come from; null while the own shot is not in it. */
@Composable
internal fun placeLine(rounds: GroupRoundsUi?): String? {
    val mine = rounds?.ofRound?.firstOrNull { it.you }
    return if (rounds == null || mine?.points == null) null
    else stringResource(Res.string.gsl_place, ordinal(mine.place), rounds.ofRound.size, rounds.round, SlingshotConfig.ROUNDS)
}

private fun colourOf(row: RoundsRow) = RaceBoatColours[(row.colour ?: 0).mod(RaceBoatColours.size)]

/** The others' stones of round [shot]: flags for the top three and the own neighbours. */
internal fun stones(rounds: GroupRoundsUi?, shot: Int): List<GroupStone> {
    if (rounds == null || rounds.round != shot) return emptyList()
    val at = rounds.ofRound.indexOfFirst { it.you }
    return rounds.ofRound.mapIndexedNotNull { i, row ->
        val points = row.points
        if (row.you || points == null) null
        else GroupStone(row.id, Game.Slingshot.metres(points), colourOf(row), row.letters.orEmpty(), flag = i < 3 || abs(i - at) <= 1)
    }
}

/** A line of a standing: a rower, or how many are left out at this place. */
internal class StandLine(val row: RoundsRow?, val hidden: Int = 0)

/** The rows that fit: everybody up to [ALL_ROWS], else the top three and the own neighbours, with a line for every stretch left out. */
internal fun shownRows(rows: List<RoundsRow>): List<StandLine> {
    if (rows.size <= ALL_ROWS) return rows.map { StandLine(it) }
    val at = rows.indexOfFirst { it.you }.coerceAtLeast(0)
    val keep = ((0..2) + (at - 1..at + 1)).filter { it in rows.indices }.distinct().sorted()
    val out = ArrayList<StandLine>()
    var last = -1
    for (i in keep) {
        if (i > last + 1) out += StandLine(null, i - last - 1)
        out += StandLine(rows[i])
        last = i
    }
    if (last < rows.lastIndex) out += StandLine(null, rows.lastIndex - last)
    return out
}

/** The full-width standing of a rest: the round and the totals side by side. */
@Composable
internal fun RestStandings(rounds: GroupRoundsUi, seconds: Int, heartRate: Int?, voiceOn: Boolean, onToggleVoice: () -> Unit, onStop: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE5F0FF), Color(0xFFFFF1DE))))) {
        val s = minOf(maxWidth.value / 822f, maxHeight.value / 369f)
        Column(Modifier.fillMaxSize().padding(horizontal = (24 * s).dp, vertical = (8 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
                Box(Modifier.size((50 * s).dp).border((5 * s).dp, Palette.accent, CircleShape), contentAlignment = Alignment.Center) { GameText("$seconds", 20f, s, weight = FontWeight.Bold) }
                Column(Modifier.weight(1f)) {
                    GameText(stringResource(Res.string.gsl_rest_title, rounds.round + 1, seconds), 24f, s, weight = FontWeight.Bold)
                    GameText(stringResource(Res.string.gsl_rest_sub, rounds.round, SlingshotConfig.ROUNDS, rounds.totals.size), 13f, s, color = Palette.mute)
                }
                heartRate?.let { nl.ergobuddy.ui.game.GameMarked(nl.ergobuddy.ui.game.GameMark.HEART, "$it", 22f, s, Palette.high) }
                nl.ergobuddy.ui.game.GameVoiceButton(voiceOn, s, onToggleVoice)
                Column(horizontalAlignment = Alignment.End) {
                    GameHoldButton(stringResource(Res.string.slingshot_stop), s, onStop)
                    GameText(stringResource(Res.string.slingshot_stop_hold), 11f, s, color = Palette.mute)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                    GameText(stringResource(Res.string.gsl_this_round), 17f, s, weight = FontWeight.Bold)
                    Rows(shownRows(rounds.ofRound), s, gapTo = null)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                    GameText(if (rounds.round == 1) stringResource(Res.string.gsl_total_after_one) else stringResource(Res.string.gsl_total_after, rounds.round), 17f, s, weight = FontWeight.Bold)
                    Rows(shownRows(rounds.totals), s, gapTo = rounds.totals.firstOrNull()?.points)
                }
            }
        }
    }
}

/** Place, coloured initials, name, the difference to the first (totals) and the distance; the own row in yellow. */
@Composable
private fun Rows(lines: List<StandLine>, s: Float, gapTo: Int?) {
    for (line in lines) {
        val row = line.row
        if (row == null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { GameText(counted(line.hidden, Res.string.gsl_others_one, Res.string.gsl_others, line.hidden), 12f, s, color = Palette.mute) }
            continue
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape((14 * s).dp)).background(if (row.you) Palette.accent else Color.White.copy(alpha = 0.75f))
                .padding(horizontal = (12 * s).dp, vertical = (2 * s).dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((9 * s).dp),
        ) {
            Box(Modifier.width((22 * s).dp)) { GameText("${row.place}", 17f, s, weight = FontWeight.Bold) }
            Box(Modifier.size((24 * s).dp).clip(CircleShape).background(if (row.you) Palette.ink else colourOf(row)), contentAlignment = Alignment.Center) {
                GameText(if (row.you) stringResource(Res.string.race_you) else row.letters.orEmpty(), 11f, s, weight = FontWeight.Bold, color = if (row.you) Color.White else Palette.ink)
            }
            Box(Modifier.weight(1f)) { GameText(if (row.you) stringResource(Res.string.race_you) else row.name, 18f, s, weight = FontWeight.Bold) }
            val points = row.points
            if (gapTo != null && points != null && points < gapTo) GameText("−" + metresText(Game.Slingshot.metres(gapTo) - Game.Slingshot.metres(points)), 13f, s, color = Palette.mute)
            GameText(
                if (points == null) stringResource(Res.string.gsl_no_score) else stringResource(Res.string.gsl_metres, metresText(Game.Slingshot.metres(points))),
                18f, s, weight = if (points == null) FontWeight.Normal else FontWeight.Bold,
            )
        }
    }
}

/** The end: the total of all shots and the farthest shot, side by side (under each other in portrait). */
@Composable
internal fun GroupSlingshotResult(rounds: GroupRoundsUi?, own: SlingshotResultUi, onSave: () -> Unit, onDiscard: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE5F0FF), Color(0xFFFFF1DE))))) {
        val landscape = maxWidth > maxHeight
        val s = (if (landscape) maxWidth.value / 822f else maxWidth.value / 411f).coerceIn(0.8f, 1.6f)
        Column(Modifier.fillMaxSize().padding(horizontal = (24 * s).dp, vertical = (10 * s).dp), verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(stringResource(Res.string.gsl_done, SlingshotConfig.ROUNDS), 24f, s, weight = FontWeight.Bold, maxLines = 2)
                val winner = rounds?.totals?.firstOrNull()
                val far = rounds?.best?.firstOrNull()
                val farPoints = far?.points
                if (winner != null && far != null && farPoints != null) {
                    val metres = metresText(Game.Slingshot.metres(farPoints))
                    GameText(
                        if (winner.id == far.id) stringResource(Res.string.gsl_won_both, winner.name, metres) else stringResource(Res.string.gsl_won_two, winner.name, far.name, metres),
                        13f, s, color = Palette.mute, maxLines = 2,
                    )
                }
                if (rounds?.final == false) GameText(stringResource(Res.string.gsl_provisional), 12f, s, color = Palette.mute)
                val totals: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                        GameText(stringResource(Res.string.gsl_total_shots, SlingshotConfig.ROUNDS), 17f, s, weight = FontWeight.Bold)
                        rounds?.let { Rows(it.totals.map(::StandLine), s, gapTo = it.totals.firstOrNull()?.points) }
                    }
                }
                val best: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                        GameText(stringResource(Res.string.gsl_best_shot), 17f, s, weight = FontWeight.Bold)
                        rounds?.let { Rows(it.best.map(::StandLine), s, gapTo = null) }
                    }
                }
                if (landscape) Row(horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
                    Box(Modifier.weight(1f)) { totals() }
                    Box(Modifier.weight(1f)) { best() }
                } else {
                    totals()
                    best()
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    stringResource(if (own.saved) Res.string.race_saved else Res.string.slingshot_save), onSave, Modifier.weight(1f), ButtonStyle.PRIMARY,
                    icon = Glyph.CHECK, enabled = !own.saved, height = 44.dp,
                )
                PillButton(stringResource(Res.string.slingshot_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 44.dp)
            }
        }
    }
}
