package nl.ergobuddy.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceTime
import nl.ergobuddy.core.race.RankedRower
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.group.GroupController
import nl.ergobuddy.group.GroupRaceUi
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.RaceRower
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.race.GroupRaceLine
import nl.ergobuddy.ui.race.GroupRaceView
import nl.ergobuddy.ui.race.RaceLane
import nl.ergobuddy.ui.race.RaceResultUi
import nl.ergobuddy.ui.race.RaceRoute
import nl.ergobuddy.ui.race.RaceViewModel
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** More boats than this do not fit on the water: then the own, the leader and those nearest to the own are drawn. */
private const val MAX_LANES = 6

/** A race of a group: the race screen of a solo race on the group's clock, with the others' boats, and the standing afterwards. */
@Composable
fun GroupRaceRoute(vm: AppViewModel, host: AppHost, controller: GroupController, profile: UserProfile, run: Int) {
    val state by controller.state.collectAsState()
    // as it was at the start: the screen stays when the group is lost
    val course = remember(run) { ((state.step as? GroupStep.InLobby)?.lobby?.preview?.game as? Game.Race)?.course }
    if (course == null) {
        LaunchedEffect(run) { vm.open(NavItem.WORKOUTS) }
        return
    }
    val rvm: RaceViewModel = viewModel(key = "group-race-$run") {
        val provider = WorkoutSourceProvider(host.devices)
        RaceViewModel(
            course, ghost = null, RaceOpponent(RaceOpponent.NONE, null), bests = vm.raceBests.value, host.speaker,
            sourcesProvider = { scope -> provider.create(scope, false) },
            sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            startsInMs = controller::startsInMs,
        )
    }
    LaunchedEffect(rvm) { controller.rowing(rvm.track) }
    DisposableEffect(Unit) { onDispose { } }
    val race by controller.race.collectAsState()
    val names = race?.rowers.orEmpty()
    val others = stringResource(Res.string.race_you)
    RaceRoute(
        rvm, host, vm::utcOffsetMinutes,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupRaceView(
            lanes = { ui -> lanes(names, others, ui.race.courseMetres) },
            line = race?.let { line(it) },
            onStop = controller::leave,
            result = { own, landscape, save, discard -> GroupRaceResult(course, race, own, landscape, save, discard) },
        ),
    )
}

/** The own boat from the own engine (exact), the others from what they sent. */
private fun lanes(rowers: List<RaceRower>, you: String, ownMetres: Double): List<RaceLane> {
    val own = RaceLane("you", you, ownMetres, you = true)
    val others = rowers.filterNot { it.you }
    val shown = if (others.size < MAX_LANES) others else {
        val leader = others.maxBy { it.metres }
        (listOf(leader) + others.filterNot { it === leader }.sortedBy { kotlin.math.abs(it.metres - ownMetres) }.take(MAX_LANES - 2))
    }
    // in the order of the letters, so that a boat keeps its lane
    return (shown.map { RaceLane(it.id, it.letters ?: it.name.take(2), it.metres) } + own).sortedBy { it.label }
}

/** The own place, and the metres to the one above (the one below for who leads). */
private fun line(race: GroupRaceUi): GroupRaceLine? {
    val rows = race.ranking.rows
    val mine = race.rowers.firstOrNull { it.you } ?: return null
    val at = rows.indexOfFirst { it.id == mine.id }
    if (at < 0) return null
    val other = rows.getOrNull(if (at > 0) at - 1 else 1)?.let { row -> race.rowers.firstOrNull { it.id == row.id } }
    return GroupRaceLine(rows[at].place, rows.size, other?.name, other?.let { mine.metres - it.metres })
}

@Composable
private fun GroupRaceResult(course: RaceCourse, race: GroupRaceUi?, own: RaceResultUi, landscape: Boolean, onSave: () -> Unit, onDiscard: () -> Unit) {
    val rows = race?.ranking?.rows.orEmpty()
    val people = race?.rowers.orEmpty().associateBy { it.id }
    val mine = rows.firstOrNull { people[it.id]?.you == true }
    val courseName = stringResource(nl.ergobuddy.ui.race.raceNameRes(course))
    PageBody {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Title(stringResource(Res.string.grace_result), size = if (landscape) 28 else 26)
            Muted(stringResource(Res.string.grace_result_sub, courseName, rows.size), size = 13)
        }
        if (mine != null && mine.finished) {
            Txt(
                if (mine.place == 1) stringResource(Res.string.grace_won) else stringResource(Res.string.grace_place, mine.place, rows.size),
                22, weight = FontWeight.Bold,
            )
        }
        Card(Modifier.fillMaxWidth(), radius = 22.dp) {
            val best = rows.firstOrNull()?.scoredMs
            for (row in rows) {
                val who = people[row.id]
                ResultRow(row, who?.name ?: "", who?.you == true, best)
            }
        }
        if (course.isBroken) Muted(stringResource(Res.string.grace_easy_note), size = 13)
        if (race?.ranking?.final == false) Muted(stringResource(Res.string.grace_provisional), size = 13)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                stringResource(if (own.saved) Res.string.race_saved else Res.string.race_save), onSave, Modifier.weight(1f), ButtonStyle.PRIMARY,
                icon = Glyph.CHECK, enabled = !own.saved, height = 48.dp,
            )
            PillButton(stringResource(Res.string.race_discard), onDiscard, Modifier.weight(1f), ButtonStyle.DANGER_OUTLINE, icon = Glyph.TRASH, height = 48.dp)
        }
    }
}

@Composable
private fun ResultRow(row: RankedRower, name: String, you: Boolean, best: Long?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("${row.place}", 17, weight = FontWeight.Bold)
        Txt(name, 17, Modifier.weight(1f), weight = if (you) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        val scored = row.scoredMs
        val metres = kotlin.math.floor(row.courseMetres).toInt().let { if (it >= 1000) "${it / 1000}.${(it % 1000).toString().padStart(3, '0')}" else "$it" }
        Txt(
            when {
                scored != null -> RaceTime.format(scored)
                row.out -> stringResource(Res.string.grace_stopped_at, metres)
                else -> stringResource(Res.string.grace_rowing, metres)
            },
            17, weight = if (scored != null) FontWeight.Bold else FontWeight.Normal, color = if (scored != null) Palette.ink else Palette.mute,
        )
        if (scored != null && best != null && scored > best) Txt("${RaceTime.signedSeconds(scored - best)} ${stringResource(Res.string.race_s)}", 13, color = Palette.mute)
    }
}
