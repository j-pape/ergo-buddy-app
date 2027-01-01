package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.ordinal
import androidx.compose.foundation.background
import nl.ergobuddy.ui.race.RaceBoatColours
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.KnockoutMeasure
import nl.ergobuddy.core.knockout.Fall
import nl.ergobuddy.core.knockout.KnockoutField
import nl.ergobuddy.core.knockout.KnockoutRun
import nl.ergobuddy.core.knockout.Racer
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
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GroupGameView
import nl.ergobuddy.ui.game.frame.KnockoutGame
import nl.ergobuddy.ui.game.frame.SoloGameRoute
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.knockout.KnockoutScene
import nl.ergobuddy.ui.knockout.LaneWho
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** The figures go to the others this often. */
private const val SEND_EVERY_MS = 5_000L

/** The group's Afvalrace, read from the board: the falls are the decisions everybody shares. */
internal class BoardKnockoutField(
    private val board: () -> GameBoard?,
    private val decide: (step: Int, minute: Int, target: String) -> Unit,
) : KnockoutField {
    override val own: String get() = board()?.rowers?.firstOrNull { it.you }?.id ?: ""

    override fun racers(elapsedMs: Long, mine: Int): List<Racer> =
        board()?.rowers.orEmpty().map { Racer(it.id, if (it.you) mine else it.value, !it.you && (it.gone || it.out)) }

    override val falls: List<Fall>
        get() {
            val decided = board()?.verdicts.orEmpty().associateBy { it.step }
            val out = ArrayList<Fall>()
            var step = 0
            while (true) {
                val verdict = decided[step] ?: break
                val target = verdict.target ?: break
                out += Fall(step++, target.value, verdict.value)
            }
            return out
        }

    override fun propose(fall: Fall) = decide(fall.step, fall.minute, fall.id)
}

private fun who(board: GameBoard?, id: String, you: String): LaneWho {
    val rower = board?.rowers?.firstOrNull { it.id == id }
    return LaneWho(
        if (rower?.you == true) you else rower?.name.orEmpty(), if (rower?.you == true) you else rower?.letters ?: rower?.name?.take(2)?.uppercase().orEmpty(),
        rower?.colour ?: 0, rower?.you == true,
    )
}

/** An Afvalrace with a group: the frame of the games on the group's clock, everybody's lane, and the end for everybody. */
@Composable
fun GroupKnockoutRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    val game = remember(run) { (state.step as? GroupStep.InLobby)?.lobby?.preview?.game as? Game.Knockout }
    if (game == null) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val watts = game.measure == KnockoutMeasure.WATT
    val board by controller.board.collectAsState()
    val play by controller.run.collectAsState()
    val build = remember(play) {
        GameBuild(
            tile = { nl.ergobuddy.ui.knockout.KnockoutTile(it, watts) },
            create = { KnockoutRun(BoardKnockoutField({ controller.board.value }, { step, minute, id -> controller.decide(step, minute, id) }), watts, solo = false) },
            intro = {},
            scene = { input ->
                val you = stringResource(Res.string.race_you)
                KnockoutScene(input, watts) { who(controller.board.value, it, you) }
            },
        )
    }
    val gvm: SoloGameViewModel = viewModel(key = "group-knockout-$run-$play") {
        val provider = WorkoutSourceProvider(host.devices)
        val records = vm.sessions.value.map { it.record }
        var sent = -1L
        SoloGameViewModel(
            KnockoutGame, build, GameHistory(null, null), FtpBasis.of(profile, records), host.speaker, sourcesProvider = { scope -> provider.create(scope, false) },
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            startsInMs = controller::startsInMs,
            onTick = { elapsed, engine, _ ->
                val bucket = elapsed / SEND_EVERY_MS
                if (bucket != sent) {
                    sent = bucket
                    controller.live((engine as KnockoutRun).view.ownValue)
                }
            },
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
                controller.live(0, out = true, final = true)
                controller.leave()
            },
            result = { result, save, discard ->
                GroupKnockoutResult(
                    board, watts, result, starter = board?.starter == true,
                    onAgain = { scope.launch { gvm.saveNow(); controller.again() } }, onSave = save, onDiscard = discard,
                )
            },
        ),
    )
}

/** The end of the race as drawn: who won, the list on the left and your effort on the right (under each other in portrait). */
@Composable
internal fun GroupKnockoutResult(board: GameBoard?, watts: Boolean, result: FrameResult, starter: Boolean, onAgain: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    val falls = board?.verdicts.orEmpty().sortedBy { it.step }
    val rowers = board?.rowers.orEmpty()
    val fallen = falls.mapNotNull { it.target?.value }
    // the winner first, then from the last to fall to the first
    val order = rowers.filter { it.id !in fallen }.sortedByDescending { it.value }.map { it.id } + fallen.asReversed()
    val place = order.indexOfFirst { id -> rowers.firstOrNull { it.id == id }?.you == true } + 1
    val minutes = falls.maxOfOrNull { it.value } ?: 0
    fun number(name: String) = (result.outcome.detail[name] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
    val word = stringResource(if (watts) Res.string.ko_watt_word else Res.string.ko_percent_word)
    // the figures at the end are the averages of the final minute
    val winner = order.getOrNull(0)?.let { id -> rowers.firstOrNull { it.id == id }?.value } ?: 0
    val second = order.getOrNull(1)?.let { id -> rowers.firstOrNull { it.id == id }?.value } ?: 0
    val list: @Composable () -> Unit = {
        Card(radius = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Muted(stringResource(Res.string.ko_result), size = 12)
                for ((i, id) in order.withIndex()) {
                    val rower = rowers.firstOrNull { it.id == id } ?: continue
                    val fall = falls.firstOrNull { it.target?.value == id }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (rower.you) Palette.accent else Color.Transparent).padding(horizontal = 10.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Txt("${i + 1}", 15, Modifier.width(24.dp), weight = FontWeight.Bold)
                        Box(
                            Modifier.size(18.dp).clip(CircleShape).background(if (rower.you) Palette.ink else RaceBoatColours[(rower.colour ?: 0).mod(RaceBoatColours.size)]),
                            contentAlignment = Alignment.Center,
                        ) {
                            Txt(if (rower.you) stringResource(Res.string.race_you) else rower.letters ?: rower.name.take(2).uppercase(), 7, weight = FontWeight.Bold, color = if (rower.you) Color.White else Palette.ink)
                        }
                        Txt(if (rower.you) stringResource(Res.string.race_you) else rower.name, 15, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 1)
                        Muted(
                            when (i) {
                                0 -> stringResource(Res.string.ko_winner)
                                1 -> stringResource(Res.string.ko_finalist)
                                else -> fall?.let { stringResource(Res.string.ko_fell_in, it.value) }.orEmpty()
                            },
                            size = 12,
                        )
                    }
                }
            }
        }
    }
    val effort: @Composable () -> Unit = {
        Card(radius = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Muted(stringResource(Res.string.ko_your_effort), size = 12)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt("${number("effort")}", 56, weight = FontWeight.Bold)
                    Txt(stringResource(if (watts) Res.string.ko_unit_watt else Res.string.ko_unit_ftp), 18, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                }
                Muted(if (number("finale") > 0) stringResource(Res.string.ko_average_final, number("finale"), word) else stringResource(Res.string.ko_average_race), size = 13)
                Muted(stringResource(Res.string.ko_no_best), size = 12)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg)) {
        val wide = maxWidth > maxHeight
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(if (place == 1) stringResource(Res.string.ko_won) else stringResource(Res.string.ko_done, ordinal(place)), 26, weight = FontWeight.Bold)
                Muted(
                    if (place == 1 && second > 0) stringResource(Res.string.ko_won_with, minutes, rowers.size, winner, second, word) else stringResource(Res.string.ko_summary, minutes, rowers.size),
                    size = 14,
                )
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.weight(1.4f)) { list() }
                    Box(Modifier.weight(1f)) { effort() }
                } else {
                    list()
                    effort()
                }
            }
            if (!starter) Muted(stringResource(Res.string.tug_wait_starter), size = 13)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (starter) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1.2f), ButtonStyle.PRIMARY, height = 44.dp)
                PillButton(stringResource(Res.string.bingo_save), onSave, Modifier.weight(1f), ButtonStyle.OUTLINE, enabled = !result.saved, height = 44.dp)
                PillButton(stringResource(Res.string.bingo_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 44.dp)
            }
        }
    }
}
