package nl.ergobuddy.ui.group

import nl.ergobuddy.core.language.decimalText
import nl.ergobuddy.core.language.Language
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.race.GapTrend
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceState
import nl.ergobuddy.core.race.RaceStatus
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
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.race.RaceLane
import nl.ergobuddy.ui.race.RaceResultUi
import nl.ergobuddy.ui.race.RaceRoute
import nl.ergobuddy.ui.race.RaceViewModel
import nl.ergobuddy.ui.race.metresText
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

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
            usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None,
            usageRole = nl.ergobuddy.usage.usageRoleOf((state.step as? GroupStep.InLobby)?.lobby?.starter), sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
            startsInMs = controller::startsInMs,
        )
    }
    LaunchedEffect(rvm) { controller.rowing(rvm.track) }
    OnceMore(controller, run, keep = { if (rvm.ui.value.result?.game?.complete == true) rvm.save() }, reopen = vm::openGroupRace)
    val race by controller.race.collectAsState()
    val you = stringResource(Res.string.race_you)
    val words = LaneWords(
        toGo = stringResource(Res.string.grace_to_go), fastest = stringResource(Res.string.grace_fastest), easy = stringResource(Res.string.grace_easy),
        plus = stringResource(Res.string.grace_plus), gone = stringResource(Res.string.grace_gone), language = LocalLanguage.current,
    )
    val ui by rvm.ui.collectAsState()
    var trend by remember(run) { mutableStateOf<Double?>(null) }
    // the trend against whoever is next in the standing; it starts over when that is somebody else
    val rival = race?.let { rivalOf(it) }
    val gaps = remember(rival?.id) { GapTrend() }
    SideEffect {
        val mine = race?.rowers?.firstOrNull { it.you }
        if (rival != null && mine != null) {
            gaps.add(ui.race.elapsedMs, mine.metres - rival.metres)
            trend = gaps.metresPer10s()
        }
    }
    RaceRoute(
        rvm, host, vm::utcOffsetMinutes,
        onExit = {
            controller.leave()
            vm.open(NavItem.WORKOUTS)
        },
        group = GroupRaceView(
            lanes = { own -> lanes(course, race, own.race, you, words) },
            line = race?.let { line(course, it, ui.race, trend) },
            onStop = controller::leave,
            result = { own, landscape, save, discard ->
                AgainFooter(controller, keep = { if (own.game.complete) rvm.save() }) { GroupRaceResult(course, race, own, landscape, save, discard) }
            },
        ),
    )
}

internal class LaneWords(val toGo: String, val fastest: String, val easy: String, val plus: String, val gone: String, val language: Language = Language.CANONICAL)

/** The rower next to the own one in the standing: the one above, for who leads the one below. */
internal fun rivalOf(race: GroupRaceUi): RaceRower? {
    val at = race.ranking.rows.indexOfFirst { row -> race.rowers.any { it.you && it.id == row.id } }
    if (at < 0) return null
    val other = race.ranking.rows.getOrNull(if (at > 0) at - 1 else 1) ?: return null
    return race.rowers.firstOrNull { it.id == other.id }
}

private fun seconds1(s: Double, language: Language): String = if (s >= 10) "${s.roundToInt()}" else decimalText((s * 10).roundToInt().toLong(), language)

/**
 * Everybody's boat in the order of the standing, by name; the race screen itself gives the leader, the own, two on each side and the last a lane and
 * draws the others as dots. The own boat is the own engine's (exact).
 */
internal fun lanes(course: RaceCourse, race: GroupRaceUi?, own: RaceState, you: String, words: LaneWords): List<RaceLane> {
    val rowers = race?.rowers.orEmpty()
    // a broken 2k after its first hard part: place on the water is not the standing any more
    val inSeconds = course.isBroken && own.leg >= 1
    if (rowers.none { it.you }) return listOf(RaceLane("you", you, own.courseMetres, you = true))
    val rows = race!!.ranking.rows.associateBy { it.id }
    val finishing = own.status == RaceStatus.FINISHED
    return rowers.map { rower ->
        val row = rows.getValue(rower.id)
        val metres = if (rower.you) own.courseMetres else rower.metres
        val scored = row.scoredMs
        val sub = when {
            row.out && !row.finished -> words.gone
            finishing && scored != null -> RaceTime.format(scored, words.language)
            finishing -> words.toGo.replace("%1\$s", metresText(course.totalMetres - metres))
            !inSeconds -> null
            !course.legs[course.legAt(metres)].hard -> words.easy
            rower.behindS <= 0.0 -> words.fastest
            else -> words.plus.replace("%1\$s", seconds1(rower.behindS, words.language))
        }
        RaceLane(
            rower.id, if (rower.you) you else rower.name, metres, you = rower.you,
            colour = if (rower.you) Palette.ink else RaceBoatColours[(rower.colour ?: 0).mod(RaceBoatColours.size)],
            sub = sub, behindS = if (inSeconds) rower.behindS else null,
        )
    }
}

/** The own place and the difference with [rivalOf]: metres on the water, seconds at the finish and in a broken 2k. */
internal fun line(course: RaceCourse, race: GroupRaceUi, own: RaceState, trend: Double?): GroupRaceLine? {
    val mine = race.rowers.firstOrNull { it.you } ?: return null
    val row = race.ranking.rows.firstOrNull { it.id == mine.id } ?: return null
    val rival = rivalOf(race)
    val rivalRow = rival?.let { r -> race.ranking.rows.firstOrNull { it.id == r.id } }
    val scored = row.scoredMs
    val theirs = rivalRow?.scoredMs
    val hardOnly = course.isBroken && own.leg >= 1 && own.status != RaceStatus.FINISHED
    val seconds = when {
        own.status == RaceStatus.FINISHED -> if (scored != null && theirs != null) (theirs - scored) / 1000.0 else null
        hardOnly -> rival?.let { it.behindS - mine.behindS }
        else -> null
    }
    val metres = if (seconds == null && own.status != RaceStatus.FINISHED) rival?.let { own.courseMetres - it.metres } else null
    // after the own finish there is nothing left to win or lose
    return GroupRaceLine(row.place, race.ranking.rows.size, rival?.name, metres, seconds, trend.takeIf { own.status != RaceStatus.FINISHED }, hardOnly)
}

/** The standing of a group race (designs/race/schermen 08 and 09): the table, and beside it (under it in portrait) what it was for the own rower. */
@Composable
internal fun GroupRaceResult(course: RaceCourse, race: GroupRaceUi?, own: RaceResultUi, landscape: Boolean, onSave: () -> Unit, onDiscard: () -> Unit) {
    val rows = race?.ranking?.rows.orEmpty()
    val people = race?.rowers.orEmpty().associateBy { it.id }
    val courseName = stringResource(nl.ergobuddy.ui.race.raceNameRes(course))
    PageBody {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Title(stringResource(Res.string.grace_result), size = if (landscape) 28 else 26)
            Muted(counted(rows.size, Res.string.grace_result_sub_one, Res.string.grace_result_sub, courseName, rows.size), size = 13)
        }
        val table: @Composable () -> Unit = {
            Card(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(10.dp)) {
                if (course.isBroken) {
                    Txt(stringResource(Res.string.grace_broken_head), 15, Modifier.padding(start = 6.dp, bottom = 2.dp), weight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f))
                        for (leg in course.legs.filter { it.hard }) Column(Modifier.width(62.dp), horizontalAlignment = Alignment.End) { Muted(stringResource(Res.string.grace_metres, leg.metres), size = 11) }
                        Column(Modifier.width(72.dp), horizontalAlignment = Alignment.End) { Muted(stringResource(Res.string.grace_total), size = 11) }
                    }
                }
                val best = rows.firstOrNull()?.scoredMs
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (row in rows) people[row.id]?.let { ResultRow(course, row, it, best) }
                }
                if (course.isBroken) Muted(stringResource(Res.string.grace_easy_note), Modifier.padding(start = 6.dp, top = 4.dp), size = 12)
                if (race?.ranking?.final == false) Muted(stringResource(Res.string.grace_provisional), Modifier.padding(start = 6.dp, top = 4.dp), size = 12)
            }
        }
        val mine: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Headline(rows, people)
                // known from the result itself: the time over the metres it counts (a broken 2k: the hard 1500 m)
                val split = own.avgSplitSec ?: own.scoredMs?.let { (it * 500 / course.hardMetres / 1000).toInt() }
                if (own.game.complete && (split != null || own.avgSpm != null)) {
                    Muted(stringResource(Res.string.grace_averages), size = 12)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Average(stringResource(Res.string.race_avg_split), split?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: "–", Modifier.weight(1f))
                        Average(stringResource(Res.string.race_avg_spm), own.avgSpm?.toString() ?: "–", Modifier.weight(1f))
                        own.avgHeartRate?.let { Average(stringResource(Res.string.race_avg_hr), it.toString(), Modifier.weight(1f)) }
                    }
                }
                PillButton(
                    stringResource(if (own.saved) Res.string.race_saved else Res.string.race_save), onSave, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY,
                    icon = Glyph.CHECK, enabled = !own.saved, height = 48.dp,
                )
                PillButton(stringResource(Res.string.race_discard), onDiscard, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 44.dp)
            }
        }
        if (landscape) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1.6f)) { table() }
            Box(Modifier.weight(1f)) { mine() }
        } else {
            table()
            mine()
        }
    }
}

/** "Je won!" or the own place, with the own time and the difference to the fastest (to the next for who won). */
@Composable
private fun Headline(rows: List<RankedRower>, people: Map<String, RaceRower>) {
    val row = rows.firstOrNull { people[it.id]?.you == true } ?: return
    val time = row.scoredMs ?: return
    Card(Modifier.fillMaxWidth(), radius = 22.dp) {
        Txt(if (row.place == 1) stringResource(Res.string.grace_won) else stringResource(Res.string.grace_place, ordinal(row.place), rows.size), 26, weight = FontWeight.Bold)
        val other = rows.firstOrNull { it.id != row.id && it.scoredMs != null }
        val name = other?.let { people[it.id]?.name }
        val theirs = other?.scoredMs
        if (name != null && theirs != null) {
            val words = if (theirs >= time) Res.string.grace_won_by else Res.string.grace_lost_by
            Muted(stringResource(words, RaceTime.format(time, LocalLanguage.current), RaceTime.signedSeconds(theirs - time, LocalLanguage.current).drop(1), name), size = 13)
        } else Muted(RaceTime.format(time, LocalLanguage.current), size = 13)
    }
}

@Composable
private fun Average(label: String, value: String, modifier: Modifier) {
    Card(modifier, radius = 16.dp, padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
        Muted(label, size = 11)
        Txt(value, 20, weight = FontWeight.Bold)
    }
}

@Composable
private fun ResultRow(course: RaceCourse, row: RankedRower, who: RaceRower, best: Long?) {
    val you = who.you
    val ink = if (you) Color.White else Palette.ink
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (you) Palette.ink else Palette.bg).padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Txt("${row.place}", 17, weight = FontWeight.Bold, color = ink)
        Box(Modifier.size(24.dp).clip(CircleShape).background(if (you) Palette.accent else RaceBoatColours[(who.colour ?: 0).mod(RaceBoatColours.size)]), contentAlignment = Alignment.Center) {
            Txt(who.letters.orEmpty(), 10, weight = FontWeight.Bold, maxLines = 1)
        }
        Txt(who.name, 16, Modifier.weight(1f), weight = FontWeight.Bold, color = ink, maxLines = 1)
        if (course.isBroken) course.legs.indices.filter { course.legs[it].hard }.forEach { leg ->
            Txt(who.legsMs.getOrNull(leg)?.let { RaceTime.format(it, LocalLanguage.current) } ?: "–", 13, Modifier.width(62.dp), color = ink, align = TextAlign.End, maxLines = 1)
        }
        val scored = row.scoredMs
        val metres = kotlin.math.floor(row.courseMetres).toInt().let { if (it >= 1000) "${it / 1000}.${(it % 1000).toString().padStart(3, '0')}" else "$it" }
        if (scored != null) {
            Txt(RaceTime.format(scored, LocalLanguage.current), 17, Modifier.width(72.dp), weight = FontWeight.Bold, color = ink, align = TextAlign.End, maxLines = 1)
            if (!course.isBroken && best != null) Txt(
                if (scored > best) RaceTime.signedSeconds(scored - best, LocalLanguage.current) else "",
                12, Modifier.width(56.dp), color = if (you) Color.White else Palette.mute, align = TextAlign.End, maxLines = 1,
            )
        } else Txt(stringResource(if (row.out) Res.string.grace_stopped_at else Res.string.grace_rowing, metres), 14, color = if (you) Color.White else Palette.mute, maxLines = 1)
    }
}
