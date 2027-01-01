package nl.ergobuddy.ui.group

import androidx.compose.foundation.background
import nl.ergobuddy.ui.race.RaceBoatColours
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.tug.TugResult
import nl.ergobuddy.core.tug.TugRules
import nl.ergobuddy.core.tug.TugRun
import nl.ergobuddy.core.tug.TugTeams
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.group.GameBoard
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GroupGameView
import nl.ergobuddy.ui.game.frame.SoloGameRoute
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.game.frame.TugGame
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.tug.TugFigures
import nl.ergobuddy.ui.tug.TugRowerUi
import nl.ergobuddy.ui.tug.TugScreenScene
import nl.ergobuddy.ui.tug.teamName
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The two teams of a group, read from the board: the effort of a team is the average of those who still pull. */
internal class BoardTugTeams(
    private val board: () -> GameBoard?,
    override val own: Int,
    private val decide: (step: Int, value: Int) -> Unit,
) : TugTeams {
    override val results: List<TugResult>
        get() {
            val decided = board()?.verdicts.orEmpty().associateBy { it.step }
            return generateSequence(0) { it + 1 }.map { decided[it]?.let { v -> TugRules.decode(v.value) } }.takeWhile { it != null }.filterNotNull().toList()
        }

    override fun efforts(elapsedMs: Long, mine: Double, advantage: Double): Pair<Double, Double> {
        val rowers = board()?.rowers.orEmpty().filter { !it.out && (it.you || !it.gone) }
        fun of(team: Int) = rowers.filter { it.team == team }.map { if (it.you) mine else it.value.toDouble() }.let { if (it.isEmpty()) 0.0 else it.average() }
        return of(0) to of(1)
    }

    override fun propose(round: Int, result: TugResult) = decide(round, TugRules.encode(result))
}

/** Own team first, the rower first of all. */
internal fun tugOrder(rowers: List<BoardRower>, own: Int): List<BoardRower> =
    rowers.sortedWith(compareBy<BoardRower> { it.team != own }.thenBy { !it.you })

/** Touwtrekken with a group: the frame of the games on the group's clock, the teams on the rope, and the end for everybody. */
@Composable
fun GroupTugRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    val playing = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game == Game.Tug }
    if (!playing) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val board by controller.board.collectAsState()
    val play by controller.run.collectAsState()
    val own = board?.rowers?.firstOrNull { it.you }?.team ?: return
    val build = remember(own, play) {
        val figures = TugFigures { input, engine ->
            val effort = input.effort()
            tugOrder(controller.board.value?.rowers.orEmpty(), own).map {
                val pulls = if (it.you) engine.view.ownEffort else it.value
                TugRowerUi(
                    it.id, it.letters ?: it.name.take(2).uppercase(), if (it.team == own) 0 else 1, it.you, pulls,
                    if (it.you) effort.strokes else 0, if (it.you) input.ui.spm ?: 0 else if (pulls > 0) 24 else 0, it.out || it.gone && !it.you,
                )
            }
        }
        GameBuild(
            create = { TugRun(BoardTugTeams({ controller.board.value }, own, { step, value -> controller.decide(step, value) })) },
            intro = {},
            scene = { TugScreenScene(it, own, figures, solo = false) },
        )
    }
    val gvm: SoloGameViewModel = viewModel(key = "group-tug-$run-$play") {
        val provider = WorkoutSourceProvider(host.devices)
        val records = vm.sessions.value.map { it.record }
        SoloGameViewModel(
            TugGame, build, GameHistory(null, null), FtpBasis.of(profile, records), host.speaker, sourcesProvider = { scope -> provider.create(scope, false) },
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            startsInMs = controller::startsInMs,
            onTick = { _, engine, effort -> controller.live(effort.percentOrZero.roundToInt(), (engine as TugRun).averageEffort) },
            onEnd = { controller.live(0, (it.detail["effort"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0, final = true) },
        )
    }
    val scope = rememberCoroutineScope()
    // once more (or leaving): a complete game that was not thrown away is kept before the next one takes its place
    androidx.compose.runtime.DisposableEffect(gvm) { onDispose { if (gvm.ui.value.result?.outcome?.complete == true) gvm.save() } }
    SoloGameRoute(
        gvm, build, host,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupGameView(
            overlay = {},
            onStop = {
                controller.live(0, 0, out = true, final = true)
                controller.leave()
            },
            result = { result, save, discard ->
                GroupTugResult(
                    board, own, result, starter = board?.starter == true,
                    onAgain = { scope.launch { gvm.saveNow(); controller.again() } }, onSave = save, onDiscard = discard,
                )
            },
        ),
    )
}

/** The end of a match: who won, what you pulled and your team, and for the starter "Nog een keer!". */
@Composable
internal fun GroupTugResult(board: GameBoard?, own: Int, result: FrameResult, starter: Boolean, onAgain: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    val rounds = board?.verdicts.orEmpty().map { TugRules.decode(it.value) }
    val mine = rounds.count { it.winner == own }
    val other = rounds.size - mine
    fun number(name: String) = (result.outcome.detail[name] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
    val effort = number("effort")
    Box(Modifier.fillMaxSize().background(Palette.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (rounds.isNotEmpty()) Txt(stringResource(Res.string.tug_match_won, teamName(if (mine > other) own else 1 - own), maxOf(mine, other), minOf(mine, other)), 26, weight = FontWeight.Bold)
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Muted(stringResource(Res.string.tug_your_pull), size = 12)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt("$effort", 56, weight = FontWeight.Bold)
                        Txt(stringResource(Res.string.tug_percent_ftp), 18, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                    }
                    Muted(stringResource(Res.string.tug_team_average, number("teamEffort")), size = 14)
                    val team = board?.rowers.orEmpty().filter { it.team == own && !it.you }
                    if (team.isNotEmpty() && team.all { effort > it.score }) Txt(stringResource(Res.string.tug_strongest), 14, weight = FontWeight.Bold, color = Palette.good)
                }
            }
            if (starter) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY)
            else Muted(stringResource(Res.string.tug_wait_starter), size = 13)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(Res.string.bingo_save), onSave, Modifier.weight(1f), ButtonStyle.OUTLINE, enabled = !result.saved)
                PillButton(stringResource(Res.string.bingo_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE)
            }
        }
    }
}

/** The teams in the lobby as drawn: a card per team with the rowers; the starter taps a name to move them, or draws again. */
@Composable
internal fun TugTeamsCard(board: GameBoard?, onRedraw: () -> Unit, onMove: (member: String, team: Int) -> Unit) {
    if (board == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Txt(stringResource(Res.string.tug_teams), 22, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.tug_teams_drawn), size = 13)
            }
            if (board.starter) PillButton(stringResource(Res.string.tug_redraw), onRedraw, style = ButtonStyle.OUTLINE, height = 40.dp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            for (team in 0..1) {
                val colour = if (team == 0) nl.ergobuddy.ui.tug.TugBlue else nl.ergobuddy.ui.tug.TugOrange
                val rowers = board.rowers.filter { it.team == team }
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(colour))
                        Txt(teamName(team), 15, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 1)
                    }
                    Muted(if (rowers.size == 1) stringResource(Res.string.tug_rower_one) else stringResource(Res.string.tug_rowers, rowers.size), size = 12)
                    for (rower in rowers) {
                        val name = if (rower.you) stringResource(Res.string.grp_you_short) else rower.name
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFFBF6EC))
                                .then(if (board.starter) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { onMove(rower.id, 1 - team) } else Modifier)
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape).background(if (rower.you) Palette.ink else RaceBoatColours[(rower.colour ?: 0).mod(RaceBoatColours.size)]),
                                contentAlignment = Alignment.Center,
                            ) {
                                Txt(if (rower.you) stringResource(Res.string.race_you) else rower.letters ?: rower.name.take(2).uppercase(), 9, weight = FontWeight.Bold, color = if (rower.you) Color.White else Palette.ink)
                            }
                            Txt(name, 14, Modifier.weight(1f), maxLines = 1)
                        }
                    }
                }
            }
        }
        Muted(stringResource(Res.string.tug_fair_note), size = 12)
    }
}
