package nl.ergobuddy.ui.plan

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.present.PowerDisplay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import nl.ergobuddy.core.plan.PlanStatus
import nl.ergobuddy.core.plan.PlanSummary
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.plan.WeekView
import nl.ergobuddy.core.plan.WorkoutStatus
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.workoutView
import org.jetbrains.compose.resources.stringResource

private enum class Sheet { NONE, MANAGE, STOP, OFFERS }

/** The Schema tab (screens 13-15 and 22). */
@Composable
fun PlanTab(
    content: PlanContent, profile: UserProfile, currentYear: Int, landscape: Boolean, actions: PlanActions, plannedTest: String? = null,
    /** Schedules of the account that can be started. */
    offers: List<ScheduleOffer> = emptyList(),
    /** How the last sync went, when the user should know (the conflict card shows it after a choice that could not be carried out). */
    syncProblem: nl.ergobuddy.storage.sync.SyncResult? = null,
) {
    when (content) {
        PlanContent.Loading -> Unit
        PlanContent.None -> NoPlan(actions, offers)
        is PlanContent.Active -> {
            val plan = content.plan
            val today = plan.today
            if (today is PlanToday.Completed) Finished(today.summary, landscape, actions) else Running(plan, profile, currentYear, landscape, actions, plannedTest, offers, syncProblem)
        }
    }
}

@Composable
private fun NoPlan(actions: PlanActions, offers: List<ScheduleOffer>) {
    PageBody {
        Title(stringResource(Res.string.plan_title), size = 24)
        Card(radius = 22.dp) {
            Txt(stringResource(Res.string.plan_none_title), 18, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.plan_none_text), Modifier.padding(top = 4.dp), 14)
            PillButton(stringResource(Res.string.plan_none_button), actions.chooseGoal, Fill.padding(top = 14.dp), ButtonStyle.PRIMARY, height = 52.dp)
        }
        ScheduleOffers(offers, replacing = false, actions)
    }
}

@Composable
private fun Running(
    plan: ActivePlan, profile: UserProfile, currentYear: Int, landscape: Boolean, actions: PlanActions, plannedTest: String?, offers: List<ScheduleOffer> = emptyList(),
    syncProblem: nl.ergobuddy.storage.sync.SyncResult? = null,
) {
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var picked by remember(plan.id) { mutableStateOf<Int?>(null) }
    val current = plan.current
    val shown = plan.weeks.firstOrNull { it.week.number == picked } ?: current
    PageBody {
        Row(Fill, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Title(stringResource(Res.string.plan_title), size = 24)
                val length = if (plan.weeks.size == 1) stringResource(Res.string.plan_chip_week) else stringResource(Res.string.plan_chip_weeks, plan.weeks.size)
                Muted(stringResource(Res.string.plan_subtitle, stringResource(plan.request.goal.title()), length), size = 14)
            }
            RoundButton({ sheet = Sheet.MANAGE }) { PlanIcon(PlanGlyph.DOTS, 22.dp) }
        }
        ScheduleRemoteCard(plan, actions, syncProblem)
        if (plan.today is PlanToday.Paused || plan.today is PlanToday.WeekMissed) PlanHero(plan, profile, currentYear, actions)
        val progress: @Composable () -> Unit = {
            Card(radius = 20.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeekHeader(plan)
                    WeekProgress(current.week.number, plan.weeks.size)
                    Muted(stringResource(Res.string.plan_done_of, plan.summary.done, plan.summary.planned), size = 13)
                    if (!plan.uploaded) Muted(stringResource(Res.string.plan_rhythm, plan.request.perWeek, plan.request.maxMinutes), size = 13)
                    plan.request.longDay?.let { Muted(stringResource(Res.string.plan_long_day_rhythm, weekdayLong(it), plan.request.longDayMinutes), size = 13) }
                }
            }
        }
        val week: @Composable () -> Unit = { WeekList(plan, shown, shown.week.number == current.week.number, landscape, profile, currentYear, actions) }
        val all: @Composable () -> Unit = { AllWeeks(plan, shown.week.number) { picked = it } }
        // the race day of a long race: on top in the last two weeks, at the bottom before that
        val race = plan.request.race
        val raceCard: @Composable () -> Unit = { if (plan.request.longDay != null && race != null) RaceDayCard(plan, race, profile, landscape, actions) }
        val soon = race != null && race.epochDay - plan.todayDay <= RACE_SOON_DAYS
        if (soon) raceCard()
        if (landscape) TwoPane(true, leftWeight = 1.15f, left = week, right = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { progress(); all() } })
        else { progress(); week(); all() }
        if (!soon) raceCard()
    }
    when (sheet) {
        Sheet.NONE -> Unit
        Sheet.MANAGE -> Manage(plan, landscape, { sheet = Sheet.NONE }, { sheet = Sheet.STOP }, actions, plannedTest, if (offers.isEmpty()) null else ({ sheet = Sheet.OFFERS }))
        Sheet.OFFERS -> ModalCard({ sheet = Sheet.NONE }) { ScheduleOffers(offers, replacing = true, actions) }
        Sheet.STOP -> StopQuestion({ sheet = Sheet.NONE }) { sheet = Sheet.NONE; actions.stop() }
    }
}

@Composable
private fun WeekList(plan: ActivePlan, week: WeekView, current: Boolean, narrow: Boolean, profile: UserProfile, currentYear: Int, actions: PlanActions) {
    Card(radius = 20.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Cap(if (current) stringResource(Res.string.plan_this_week) else stringResource(Res.string.plan_that_week, week.week.number))
        week.week.note?.let { Muted(it, Modifier.padding(top = 6.dp), 14) }
        if (week.items.isEmpty()) {
            val text = if (plan.uploaded) Res.string.plan_rest_week else Res.string.plan_no_workouts
            Muted(stringResource(text), Modifier.padding(top = 8.dp), 14)
        }
        week.items.forEachIndexed { i, item -> WorkoutRow(plan, week, item, i, narrow, profile, currentYear, actions) }
    }
}

@Composable
private fun WorkoutRow(plan: ActivePlan, week: WeekView, item: WorkoutStatus, index: Int, narrow: Boolean, profile: UserProfile, currentYear: Int, actions: PlanActions) {
    val template = plan.template(item.workout.workoutId, profile.effectiveFtp().value) ?: return
    val view = workoutView(template, profile, currentYear)
    val today = item.status == PlanStatus.OPEN && item.day == plan.todayDay
    val day = item.day?.let { civil(it).weekday } ?: item.workout.weekday
    Row(
        Fill.clip(RoundedCornerShape(12.dp)).clickable { actions.openWorkout(template.id) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DayCircle(day?.let { weekdayShort(it) } ?: "${index + 1}", today)
        val status: @Composable () -> Unit = { StatusChip(item, today) }
        Column(Modifier.weight(1f)) {
            Txt(contentNames().workoutName(template.id, template.name), 15, weight = FontWeight.Bold)
            val minutes = stringResource(if (view.estimated) Res.string.wk_about_minutes else Res.string.wk_minutes, view.minutes)
            val moved = item.movedFrom
            val pair = week.items.filter { WorkoutLibrary.longSpellMinutesOf(it.workout.workoutId) != null && it.workout.weekday == item.workout.weekday }
            val text = if (pair.size > 1 && item in pair) "${stringResource(Res.string.plan_block_of, pair.indexOf(item) + 1, pair.size)} · $minutes" else minutes
            Muted(if (moved == null) text else "${stringResource(Res.string.plan_moved_from, weekdayShort(moved).midSentence())} · $text", size = 13)
            item.workout.note?.let { Muted(it, Modifier.padding(top = 2.dp), 13) }
            // in a narrow column the chip goes below, so the name keeps the width
            if (narrow) Box(Modifier.padding(top = 4.dp)) { status() }
        }
        if (!narrow) status()
    }
}

@Composable
private fun StatusChip(item: WorkoutStatus, today: Boolean) {
    when {
        item.status == PlanStatus.DONE -> Chip(stringResource(Res.string.plan_status_done), Palette.softIn, PlanColors.goodText)
        item.status == PlanStatus.DROPPED -> Chip(stringResource(Res.string.plan_status_dropped), Palette.chip, Palette.subtle)
        today -> Chip(stringResource(Res.string.plan_status_today), Palette.softLow, Color(0xFF1D4FBD))
        item.movedFrom != null -> Chip(stringResource(Res.string.plan_status_moved), Palette.warn, Palette.ink)
        else -> Chip(stringResource(Res.string.plan_status_planned), Palette.chip, Palette.subtle)
    }
}

@Composable
private fun AllWeeks(plan: ActivePlan, shown: Int, onPick: (Int) -> Unit) {
    val max = plan.weeks.maxOf { it.week.load }.coerceAtLeast(1)
    Card(radius = 20.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Fill, verticalAlignment = Alignment.CenterVertically) {
            Cap(stringResource(Res.string.plan_all_weeks), Modifier.weight(1f))
            Chip(stringResource(Res.string.plan_light_short), Color(0xFFE5F4EC), PlanColors.goodText)
        }
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in plan.weeks.chunked(4)) {
                Row(Fill, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (week in row) {
                        val number = week.week.number
                        val past = week.week.sunday < plan.todayDay && week.done > 0
                        val shape = RoundedCornerShape(14.dp)
                        var box = Modifier.weight(1f).height(64.dp).clip(shape).background(if (past) Palette.softIn else Palette.field)
                        box = box.border(if (number == shown) 3.dp else 2.dp, if (number == shown) Palette.dark else Palette.fieldBorder, shape)
                        Column(box.clickable { onPick(number) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                            if (past) GlyphIcon(Glyph.CHECK, 16.dp, PlanColors.goodText) else Txt("$number", 14, weight = FontWeight.Bold, maxLines = 1)
                            Box(
                                Fill.height((22f * week.week.load / max).coerceAtLeast(3f).dp).clip(RoundedCornerShape(5.dp))
                                    .background(if (week.week.skipped) Palette.tlTodo else if (week.week.kind == WeekKind.BUILD) Palette.good else PlanColors.lightBar),
                            )
                        }
                    }
                    for (i in row.size until 4) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun Manage(
    plan: ActivePlan, landscape: Boolean, onClose: () -> Unit, onStop: () -> Unit, actions: PlanActions, plannedTest: String? = null, onOffers: (() -> Unit)? = null,
) {
    ModalCard(onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(if (landscape) 2.dp else 6.dp)) {
            Txt(stringResource(Res.string.plan_manage), 18, weight = FontWeight.Bold)
            if (plan.paused) {
                ManageRow(PlanGlyph.PAUSE, stringResource(Res.string.plan_resume), stringResource(Res.string.plan_paused_title), compact = landscape) { onClose(); actions.resume() }
            } else {
                val text = if (plan.request.race == null) Res.string.plan_pause_text else Res.string.plan_pause_race_text
                ManageRow(PlanGlyph.PAUSE, stringResource(Res.string.plan_pause), stringResource(text), compact = landscape) { onClose(); actions.pause() }
            }
            // an uploaded schedule is what its maker wrote: it is not planned again
            if (!plan.request.uploaded) {
                ManageRow(null, stringResource(Res.string.plan_adjust), stringResource(Res.string.plan_adjust_text), compact = landscape) { onClose(); actions.change() }
            } else {
                Muted(stringResource(Res.string.plan_uploaded_fixed), Modifier.padding(vertical = 6.dp), 13)
            }
            if (onOffers != null) ManageRow(null, stringResource(Res.string.plan_account_other_title), stringResource(Res.string.plan_account_other_text), compact = landscape) { onOffers() }
            if (plannedTest == null) {
                ManageRow(PlanGlyph.TROPHY, stringResource(Res.string.plan_test_menu), stringResource(Res.string.plan_test_menu_text), compact = landscape) { onClose(); actions.planTest() }
            } else {
                val name = WorkoutLibrary.byId(plannedTest)?.name.orEmpty()
                ManageRow(PlanGlyph.TROPHY, stringResource(Res.string.plan_test_remove), name, compact = landscape) { onClose(); actions.removeTest() }
            }
            ManageRow(null, stringResource(Res.string.plan_other), stringResource(Res.string.plan_other_text), compact = landscape) { onClose(); actions.otherPlan() }
            ManageRow(PlanGlyph.STOP, stringResource(Res.string.plan_stop), stringResource(Res.string.plan_stop_text), PlanColors.highText, landscape, onStop)
            PillButton(stringResource(Res.string.plan_close), onClose, Fill, ButtonStyle.GHOST, height = 44.dp)
        }
    }
}

@Composable
private fun ManageRow(glyph: PlanGlyph?, title: String, text: String, color: Color = Palette.ink, compact: Boolean = false, onClick: () -> Unit) {
    Row(
        Fill.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = if (compact) 3.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(if (compact) 40.dp else 44.dp).clip(RoundedCornerShape(14.dp)).background(if (color == Palette.ink) Palette.field else Palette.softHigh), contentAlignment = Alignment.Center) {
            if (glyph == null) GlyphIcon(Glyph.PENCIL, 22.dp, color) else PlanIcon(glyph, 22.dp, color)
        }
        Column(Modifier.weight(1f)) {
            Txt(title, 16, weight = FontWeight.Bold, color = color)
            Muted(text, size = 13)
        }
        GlyphIcon(Glyph.CHEVRON_RIGHT, 18.dp, Palette.mute)
    }
}

@Composable
internal fun StopQuestion(onCancel: () -> Unit, onStop: () -> Unit) {
    ModalCard(onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Palette.softHigh), contentAlignment = Alignment.Center) { PlanIcon(PlanGlyph.STOP, 26.dp, PlanColors.highText) }
                Txt(stringResource(Res.string.plan_stop_question), 20, Modifier.weight(1f), FontWeight.Bold)
            }
            Muted(stringResource(Res.string.plan_stop_body), size = 15)
            PillButton(stringResource(Res.string.plan_stop_yes), onStop, Fill, ButtonStyle.DANGER, height = 48.dp)
            PillButton(stringResource(Res.string.cancel), onCancel, Fill, ButtonStyle.OUTLINE, height = 48.dp)
        }
    }
}

@Composable
private fun Finished(s: PlanSummary, landscape: Boolean, actions: PlanActions) {
    val hero: @Composable () -> Unit = {
        Column(Fill, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(if (landscape) 44.dp else 72.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) {
                PlanIcon(PlanGlyph.TROPHY, if (landscape) 26.dp else 40.dp)
            }
            Txt(stringResource(Res.string.plan_finished_title), if (landscape) 20 else 24, weight = FontWeight.Bold, align = TextAlign.Center)
            Muted(stringResource(Res.string.plan_period, stringResource(s.goal.title()), dayText(s.firstDay), dayText(s.lastDay)), size = if (landscape) 12 else 14, align = TextAlign.Center)
        }
    }
    val tiles: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Fill, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stringResource(Res.string.plan_tile_workouts), "${s.done}", stringResource(Res.string.plan_tile_of, s.planned), Modifier.weight(1f))
                StatTile(stringResource(Res.string.plan_tile_time), formatHoursMinutes(s.totalSec), stringResource(Res.string.plan_tile_hours), Modifier.weight(1f))
            }
            Row(Fill, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val display = LocalPowerDisplay.current.display
                fun num(w: Int) = if (display == PowerDisplay.SPLIT) (nl.ergobuddy.core.profile.Pace.splitSec(w.toDouble())?.let(::formatClock) ?: "–") else "$w"
                val ftp = when {
                    s.ftpEndW == null -> "–"
                    s.ftpStartW == null || s.ftpStartW == s.ftpEndW -> num(s.ftpEndW!!)
                    else -> "${num(s.ftpStartW!!)} → ${num(s.ftpEndW!!)}"
                }
                val unit = if (s.ftpEndW == null) "" else if (display == PowerDisplay.SPLIT) stringResource(Res.string.wk_unit_s_per_500) else stringResource(Res.string.plan_tile_watt)
                StatTile(stringResource(Res.string.plan_tile_ftp), ftp, unit, Modifier.weight(1f))
                StatTile(stringResource(Res.string.plan_tile_best), s.strongestWeek?.let { stringResource(Res.string.plan_tile_week, it) } ?: "–", "", Modifier.weight(1f))
            }
        }
    }
    val bars: @Composable () -> Unit = {
        Card(radius = 20.dp) {
            Cap(stringResource(Res.string.plan_load))
            LoadBars(s.load.map { it.doneLoad to it.kind }, Modifier.padding(top = 8.dp), height = 54.dp)
        }
    }
    val buttons: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(Res.string.plan_new), actions.newPlan, Fill, ButtonStyle.PRIMARY, height = 52.dp)
            PillButton(stringResource(Res.string.plan_to_dashboard), actions.closeFinished, Fill, ButtonStyle.OUTLINE, height = 52.dp)
        }
    }
    PageBody {
        if (landscape) TwoPane(true, leftWeight = 0.9f, rightWeight = 1.1f, left = { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { hero(); buttons() } }, right = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { tiles(); bars() } })
        else { hero(); tiles(); bars(); buttons() }
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String, modifier: Modifier) {
    Card(modifier, radius = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Muted(label, size = 13)
        Txt(value, 20, weight = FontWeight.Bold)
        Muted(unit.ifEmpty { " " }, size = 12)
    }
}
