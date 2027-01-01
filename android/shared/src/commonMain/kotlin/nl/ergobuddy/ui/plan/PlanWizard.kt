package nl.ergobuddy.ui.plan

import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.core.plan.PlanRules
import nl.ergobuddy.core.plan.LongRaceReadiness
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanAdvisor
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.EditValueDialog
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.workoutView
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import org.jetbrains.compose.resources.stringResource

/** What the wizard can do; the view model in the app, nothing in previews. */
class WizardActions(
    val goal: (PlanGoal) -> Unit, val weeks: (Int) -> Unit, val raceDay: (Long) -> Unit, val distance: (Int) -> Unit, val count: (Int) -> Unit,
    val day: (Int) -> Unit, val noDays: () -> Unit, val minutes: (Int) -> Unit, val level: (Level) -> Unit, val start: (Long) -> Unit,
    val next: () -> Unit, val back: () -> Unit, val startPlan: () -> Unit, val save: () -> Unit,
    val inTurns: (Boolean) -> Unit = {}, val onMinutes: (Int) -> Unit = {}, val offMinutes: (Int) -> Unit = {}, val longDay: (Int) -> Unit = {},
    val longMinutes: (Int) -> Unit = {},
)

/** The wizard (screens 02-09 of the design): one question per screen, then the preview. */
@Composable
fun PlanWizardScreen(
    state: WizardState, canContinue: Boolean, preview: RunningPlan?, today: Long, profile: UserProfile, currentYear: Int, actions: WizardActions,
    /** A plan is running now: starting another one stops it, which is asked first. */
    replaces: Boolean = false,
) {
    AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
        Box(Modifier.fillMaxSize().windowInsetsPadding(appInsets().safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (state.step == WizardStep.PREVIEW) {
                if (preview != null) Preview(state, preview, today, profile, currentYear, landscape, replaces, actions)
            } else {
                val next = when {
                    state.changing && state.step == WizardStep.TIME -> Res.string.plan_save
                    state.step == WizardStep.LEVEL -> Res.string.plan_show
                    else -> Res.string.plan_next
                }
                Question(state, landscape, title(state), help(state), stringResource(next), canContinue, actions) {
                    when (state.step) {
                        WizardStep.GOAL -> Goals(state, landscape, actions)
                        WizardStep.LENGTH -> if (state.goal == PlanGoal.RACE) RaceStep(state, today, landscape, actions) else Lengths(state, landscape, actions)
                        WizardStep.TURNS -> TurnsStep(state, landscape, actions)
                        WizardStep.LONG_DAY -> LongDayStep(state, landscape, actions)
                        WizardStep.COUNT -> Counts(state, actions)
                        WizardStep.DAYS -> Days(state, actions)
                        WizardStep.TIME -> Times(state, landscape, actions)
                        WizardStep.LEVEL, WizardStep.PREVIEW -> Levels(state, landscape, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun title(s: WizardState) = stringResource(
    when (s.step) {
        WizardStep.GOAL -> Res.string.plan_goal_title
        WizardStep.LENGTH -> if (s.goal == PlanGoal.RACE) Res.string.plan_race_title else Res.string.plan_length_title
        WizardStep.TURNS -> Res.string.plan_turns_title
        WizardStep.LONG_DAY -> Res.string.plan_long_day_title
        WizardStep.COUNT -> Res.string.plan_count_title
        WizardStep.DAYS -> Res.string.plan_days_title
        WizardStep.TIME -> Res.string.plan_time_title
        WizardStep.LEVEL, WizardStep.PREVIEW -> Res.string.plan_level_title
    },
)

@Composable
private fun help(s: WizardState) = stringResource(
    when (s.step) {
        WizardStep.GOAL -> Res.string.plan_goal_help
        WizardStep.LENGTH -> if (s.goal == PlanGoal.RACE) Res.string.plan_race_help else Res.string.plan_length_help
        WizardStep.TURNS -> Res.string.plan_turns_help
        WizardStep.LONG_DAY -> Res.string.plan_long_day_help
        WizardStep.COUNT -> Res.string.plan_count_help
        WizardStep.DAYS -> if (s.long) Res.string.plan_days_help_long else Res.string.plan_days_help
        WizardStep.TIME -> if (s.long) Res.string.plan_time_help_long else Res.string.plan_time_help
        WizardStep.LEVEL, WizardStep.PREVIEW -> Res.string.plan_level_help
    },
)

/** Portrait: question, options, button below each other. Landscape: question and button left, options right. The options scroll. */
@Composable
private fun Question(
    state: WizardState, landscape: Boolean, title: String, help: String, button: String, enabled: Boolean, actions: WizardActions, options: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Fill.height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundButton(actions.back) { GlyphIcon(Glyph.CHEVRON_LEFT, 22.dp) }
            WeekProgress(state.step.number, 5, Modifier.weight(1f))
            Muted(stringResource(Res.string.plan_step, state.step.number), size = 14)
        }
        val question: @Composable () -> Unit = {
            Title(title, size = if (landscape) 22 else 26)
            Muted(help, Modifier.padding(top = 6.dp), size = if (landscape) 14 else 16)
        }
        val press: @Composable () -> Unit = { PillButton(button, if (state.changing && state.step == WizardStep.TIME) actions.save else actions.next, Fill, ButtonStyle.PRIMARY, enabled = enabled, height = 52.dp) }
        if (landscape) Row(Modifier.fillMaxSize().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { question() }
                press()
            }
            val gap = if (state.step == WizardStep.GOAL) 3.dp else 8.dp
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(gap)) { options() }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.padding(bottom = 8.dp)) { question() }
                options()
            }
            press()
        }
    }
}

@Composable
private fun Goals(s: WizardState, landscape: Boolean, a: WizardActions) {
    val goals = listOf(
        Triple(PlanGoal.FASTER_2K, Glyph.TIMER, Res.string.plan_goal_2000_text), Triple(PlanGoal.FITTER, Glyph.HEART, Res.string.plan_goal_fitter_text),
        Triple(PlanGoal.RAISE_FTP, Glyph.BOLT, Res.string.plan_goal_ftp_text), Triple(PlanGoal.WEIGHT_HEALTH, Glyph.LEAF, Res.string.plan_goal_health_text),
        Triple(PlanGoal.RACE, Glyph.FLAG, Res.string.plan_goal_race_text),
    )
    for ((goal, glyph, text) in goals) {
        OptionRow(stringResource(goal.title()), stringResource(text), s.goal == goal, { a.goal(goal) }, glyph = glyph, minHeight = if (landscape) 48.dp else 72.dp)
    }
}

@Composable
private fun Lengths(s: WizardState, landscape: Boolean, a: WizardActions) {
    val advice = PlanAdvisor.adviceFor(s.goal)
    val reason = stringResource(
        when (s.goal) {
            PlanGoal.FASTER_2K -> Res.string.plan_advice_2000
            PlanGoal.FITTER -> Res.string.plan_advice_fitter
            PlanGoal.RAISE_FTP -> Res.string.plan_advice_ftp
            PlanGoal.WEIGHT_HEALTH -> Res.string.plan_advice_health
            PlanGoal.RACE -> Res.string.plan_advice_race
        },
    )
    val light = listOf(Res.string.plan_light_one, Res.string.plan_light_two, Res.string.plan_light_three)
    PlanRequest.LENGTHS.forEachIndexed { i, weeks ->
        val advised = advice.weeks == weeks
        OptionRow(
            stringResource(Res.string.plan_weeks, weeks), if (advised) "$reason ${stringResource(light[i])}." else stringResource(light[i]),
            s.weeks == weeks, { a.weeks(weeks) }, badge = if (advised) stringResource(Res.string.plan_advised) else null,
            minHeight = if (landscape) 64.dp else 84.dp,
        )
    }
}

@Composable
private fun RaceStep(s: WizardState, today: Long, landscape: Boolean, a: WizardActions) {
    var picking by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(false) }
    Card(radius = 20.dp, onClick = { picking = true }) {
        Cap(stringResource(Res.string.plan_race_date))
        Row(Fill.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(dayText(s.raceDay, withYear = true), 18, Modifier.weight(1f), FontWeight.Bold)
            Box(Modifier.size(48.dp).clip(CircleShape).background(Palette.field), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.CALENDAR, 24.dp) }
        }
        val weeks = ((s.raceDay - s.startDay + 6) / 7).toInt().coerceAtLeast(1)
        Txt(if (weeks == 1) stringResource(Res.string.plan_race_week) else stringResource(Res.string.plan_race_weeks, weeks), 14, weight = FontWeight.Bold, color = PlanColors.goodText)
    }
    Cap(stringResource(Res.string.plan_distance))
    val distances = listOf(500, 2000, 5000, PlanRules.LONG_PLAN_OVER_M, 100_000)
    for (row in listOf(listOf(500, 2000), listOf(5000, PlanRules.LONG_PLAN_OVER_M), listOf(100_000, -1))) {
        Row(Fill, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (d in row) {
                val on = if (d > 0) s.distanceM == d else s.distanceM !in distances
                val label = when {
                    d > 0 -> distanceText(d)
                    on -> distanceText(s.distanceM)
                    else -> stringResource(Res.string.plan_distance_other)
                }
                ChoiceBox(on, { if (d > 0) a.distance(d) else other = true }, Modifier.weight(1f).height(if (landscape) 48.dp else 56.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(label, 18, weight = FontWeight.Bold, maxLines = 1)
                        if (on) GlyphIcon(Glyph.CHECK, 18.dp, PlanColors.goodText)
                    }
                }
            }
        }
    }
    if (picking) DatePickDialog(
        stringResource(Res.string.plan_pick_race), s.raceDay, (s.startDay + 1)..(s.startDay + PlanRequest.MAX_RACE_DAYS), landscape, { picking = false },
    ) { a.raceDay(it); picking = false }
    if (other) {
        val error = stringResource(Res.string.plan_distance_error)
        EditValueDialog(
            stringResource(Res.string.plan_distance_title), s.distanceM.toString(), { other = false }, { a.distance(it.trim().toInt()); other = false },
            unit = "m", validate = { text -> if (text.trim().toIntOrNull() in 100..200_000) null else error },
        )
    }
}

@Composable
private fun ChoiceBox(on: Boolean, onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.clip(shape).background(if (on) Color(0xFFF2FBF6) else Color.White).border(3.dp, if (on) Palette.good else Color.Transparent, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Counts(s: WizardState, a: WizardActions) {
    Card(radius = 20.dp) {
        Row(Fill, horizontalArrangement = Arrangement.SpaceEvenly) {
            for (n in PlanRequest.PER_WEEK) {
                val on = s.perWeek == n
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(if (on) Palette.good else Palette.field)
                        .border(2.dp, if (on) Palette.good else Palette.fieldBorder, CircleShape).clickable { a.count(n) },
                    contentAlignment = Alignment.Center,
                ) { Txt("$n", 24, weight = FontWeight.Bold, color = if (on) Color.White else Palette.ink, maxLines = 1) }
            }
        }
        Txt(stringResource(Res.string.plan_count, s.perWeek), 18, Fill.padding(top = 14.dp), FontWeight.Bold, align = TextAlign.Center)
        if (!s.changing && PlanAdvisor.adviceFor(s.goal).perWeek == s.perWeek) Muted(stringResource(Res.string.plan_count_advice), Fill.padding(top = 4.dp), 14, TextAlign.Center)
    }
}

@Composable
private fun Days(s: WizardState, a: WizardActions) {
    Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Row(Fill, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in 1..7) {
                val on = day in s.fixedDays
                Column(
                    Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Palette.good else Palette.field)
                        .border(2.dp, if (on) Palette.good else Palette.fieldBorder, RoundedCornerShape(14.dp)).clickable { a.day(day) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Txt(weekdayShort(day), 15, weight = FontWeight.Bold, color = if (on) Color.White else Palette.ink, maxLines = 1)
                    if (on) GlyphIcon(Glyph.CHECK, 14.dp, Color.White)
                }
            }
        }
        Txt(stringResource(Res.string.plan_days_chosen, s.fixedDays.size, s.perWeek), 15, Fill.padding(top = 12.dp), FontWeight.Bold, align = TextAlign.Center)
    }
    // a long day is one of the chosen days, so a long race has fixed days
    if (!s.long) {
        PillButton(stringResource(Res.string.plan_no_days), a.noDays, Fill, ButtonStyle.OUTLINE, height = 48.dp)
        Muted(stringResource(Res.string.plan_no_days_note), size = 13)
    }
}

@Composable
private fun TurnsStep(s: WizardState, landscape: Boolean, a: WizardActions) {
    val height = if (landscape) 60.dp else 84.dp
    OptionRow(stringResource(Res.string.plan_turns_alone), stringResource(Res.string.plan_turns_alone_text), !s.inTurns, { a.inTurns(false) }, minHeight = height)
    OptionRow(stringResource(Res.string.plan_turns_together), stringResource(Res.string.plan_turns_together_text), s.inTurns, { a.inTurns(true) }, minHeight = height)
    if (!s.inTurns) return
    var editing by remember { mutableStateOf<Boolean?>(null) } // true: the minutes rowing, false: the minutes off
    Row(Fill, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (on in listOf(true, false)) {
            Card(Modifier.weight(1f), radius = 20.dp, onClick = { editing = on }) {
                Cap(stringResource(if (on) Res.string.plan_turns_on else Res.string.plan_turns_off))
                Txt(stringResource(Res.string.wk_minutes, if (on) s.onMinutes else s.offMinutes), 22, Modifier.padding(top = 4.dp), FontWeight.Bold)
            }
        }
    }
    editing?.let { on ->
        val error = stringResource(Res.string.plan_turns_error)
        EditValueDialog(
            stringResource(if (on) Res.string.plan_turns_on else Res.string.plan_turns_off), (if (on) s.onMinutes else s.offMinutes).toString(),
            { editing = null }, { text -> if (on) a.onMinutes(text.trim().toInt()) else a.offMinutes(text.trim().toInt()); editing = null },
            unit = "min", validate = { text -> if (text.trim().toIntOrNull() in 5..240) null else error },
        )
    }
}

@Composable
private fun LongDayStep(s: WizardState, landscape: Boolean, a: WizardActions) {
    Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Row(Fill, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            for (day in s.fixedDays.sorted()) {
                val on = day == s.effectiveLongDay
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(if (on) Palette.good else Palette.field)
                        .border(2.dp, if (on) Palette.good else Palette.fieldBorder, CircleShape).clickable { a.longDay(day) },
                    contentAlignment = Alignment.Center,
                ) { Txt(weekdayShort(day), 15, weight = FontWeight.Bold, color = if (on) Color.White else Palette.ink, maxLines = 1) }
            }
        }
    }
    Cap(stringResource(Res.string.plan_long_day_length))
    for (minutes in PlanRequest.LONG_DAY_MINUTES.reversed()) {
        OptionRow(
            stringResource(Res.string.plan_long_day_blocks, minutes), "", s.longMinutes == minutes, { a.longMinutes(minutes) },
            badge = if (minutes == PlanRequest.LONG_DAY_MINUTES.last()) stringResource(Res.string.plan_advised) else null,
            minHeight = if (landscape) 48.dp else 60.dp,
        )
    }
}

@Composable
private fun Times(s: WizardState, landscape: Boolean, a: WizardActions) {
    val texts = listOf(Res.string.plan_time_30, Res.string.plan_time_45, Res.string.plan_time_60, Res.string.plan_time_75)
    for (row in PlanRequest.MAX_MINUTES.indices.chunked(2)) {
        Row(Fill, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in row) {
                val minutes = PlanRequest.MAX_MINUTES[i]
                ChoiceBox(s.maxMinutes == minutes, { a.minutes(minutes) }, Modifier.weight(1f).height(if (landscape) 84.dp else 100.dp)) {
                    Column(Fill) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Txt("$minutes", 30, weight = FontWeight.Bold, maxLines = 1)
                            Txt(stringResource(Res.string.plan_min), 15, Modifier.padding(bottom = 5.dp), maxLines = 1)
                        }
                        Muted(stringResource(texts[i]), size = 13)
                    }
                }
            }
        }
    }
}

@Composable
private fun Levels(s: WizardState, landscape: Boolean, a: WizardActions) {
    val levels = listOf(
        Triple(Level.HARDLY, Res.string.plan_level_hardly, Res.string.plan_level_hardly_text),
        Triple(Level.ONCE_OR_TWICE, Res.string.plan_level_some, Res.string.plan_level_some_text),
        Triple(Level.THREE_OR_MORE, Res.string.plan_level_often, Res.string.plan_level_often_text),
    )
    for ((level, title, text) in levels) {
        OptionRow(stringResource(title), stringResource(text), s.level == level, { a.level(level) }, minHeight = if (landscape) 64.dp else 84.dp)
    }
}

// ---------- preview

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Preview(
    s: WizardState, running: RunningPlan, today: Long, profile: UserProfile, currentYear: Int, landscape: Boolean, replaces: Boolean, a: WizardActions,
) {
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val request = running.plan.request
    val weeks = running.plan.weeks
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val chips: @Composable () -> Unit = {
            FlowRow(Fill, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(request.goal.title()))
                if (s.long) Chip(distanceText(s.distanceM))
                if (request.race?.turns != null) Chip(stringResource(Res.string.plan_chip_turns))
                Chip(if (weeks.size == 1) stringResource(Res.string.plan_chip_week) else stringResource(Res.string.plan_chip_weeks, weeks.size))
                Chip(stringResource(Res.string.plan_chip_count, request.perWeek))
                Chip(stringResource(Res.string.plan_chip_max, request.maxMinutes))
            }
        }
        // in landscape the chips sit next to the title, to leave height for the cards
        Row(Fill.height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundButton(a.back) { GlyphIcon(Glyph.CHEVRON_LEFT, 22.dp) }
            Txt(stringResource(Res.string.plan_preview_title), 19, weight = FontWeight.Bold, maxLines = 1)
            if (landscape) Box(Modifier.weight(1f)) { chips() }
        }
        val load: @Composable () -> Unit = {
            Card(radius = 20.dp) {
                Row(Fill, verticalAlignment = Alignment.CenterVertically) {
                    Cap(stringResource(Res.string.plan_load), Modifier.weight(1f))
                    if (weeks.any { it.kind != WeekKind.BUILD }) Chip(stringResource(Res.string.plan_light_legend), Color(0xFFE5F4EC), PlanColors.goodText)
                }
                LoadBars(weeks.map { it.load to it.kind }, Modifier.padding(top = 8.dp), height = if (landscape) 64.dp else 76.dp)
            }
        }
        val warning: @Composable () -> Unit = { if (s.long) Readiness(weeks.size, request.level) }
        val typical: @Composable () -> Unit = if (s.long) ({ AllPlanWeeks(running) }) else ({
            // the first full week that is not a light one
            val week = weeks.drop(1).firstOrNull { it.kind == WeekKind.BUILD && it.workouts.isNotEmpty() } ?: weeks.first { it.workouts.isNotEmpty() }
            Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Cap(stringResource(Res.string.plan_typical))
                week.workouts.forEachIndexed { i, w ->
                    val template = WorkoutLibrary.byId(w.workoutId) ?: return@forEachIndexed
                    val view = workoutView(template, profile, currentYear)
                    Row(Fill.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DayCircle(w.weekday?.let { weekdayShort(it) } ?: "${i + 1}")
                        Column(Modifier.weight(1f)) {
                            Txt(contentNames().workoutName(template.id, template.name), 15, weight = FontWeight.Bold)
                            Muted(metaText(view, template.category.localized()), size = 13)
                        }
                        BlockChart(blockBars(view.workout.blocks, view.ctx.ftp.value), Modifier.width(64.dp), height = 28.dp)
                    }
                }
            }
        })
        val start: @Composable () -> Unit = {
            Card(radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
                Row(Fill, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlyphIcon(Glyph.CALENDAR, 22.dp)
                    Column(Modifier.weight(1f)) {
                        Muted(stringResource(Res.string.plan_start_day), size = 12)
                        Txt(dayText(request.startEpochDay), 15, weight = FontWeight.Bold)
                    }
                    PillButton(stringResource(Res.string.plan_change), { picking = true }, style = ButtonStyle.OUTLINE, height = 40.dp)
                }
            }
        }
        val go: @Composable () -> Unit = { PillButton(stringResource(Res.string.plan_start), { if (s.long || replaces) asking = true else a.startPlan() }, Fill, ButtonStyle.PRIMARY, height = 52.dp) }
        if (landscape) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { warning(); load(); start() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(2.dp)) { typical() }
                go()
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { chips(); warning(); load(); typical(); start() }
            go()
        }
    }
    if (picking) DatePickDialog(
        stringResource(Res.string.plan_pick_start), s.startDay, today..(if (s.goal == PlanGoal.RACE) s.raceDay - 1 else today + 90), landscape, { picking = false },
    ) { a.start(it); picking = false }
    if (asking) StartQuestion(s.long, replaces, { asking = false }) { asking = false; a.startPlan() }
}

/** Too few weeks, or little experience: said plainly, with the plan still possible. */
@Composable
private fun Readiness(weeks: Int, level: Level) {
    val (title, text) = when (LongRaceReadiness.of(weeks, level)) {
        LongRaceReadiness.GOOD -> return
        LongRaceReadiness.SHORTENED -> Res.string.plan_ready_short_title to Res.string.plan_ready_short_text
        LongRaceReadiness.TOO_SHORT -> Res.string.plan_ready_too_short_title to Res.string.plan_ready_too_short_text
        LongRaceReadiness.TOO_SHORT_FOR_A_BEGINNER -> Res.string.plan_ready_beginner_title to Res.string.plan_ready_beginner_text
    }
    Column(Fill.clip(RoundedCornerShape(18.dp)).background(Palette.warn).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Txt(stringResource(title), 15, weight = FontWeight.Bold)
        Txt(stringResource(text, weeks), 14)
    }
}

/** Every week of a long plan, so that nothing comes as a surprise. */
@Composable
private fun AllPlanWeeks(running: RunningPlan) {
    Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Cap(stringResource(Res.string.plan_all_weeks))
        for (week in running.plan.weeks) {
            val light = week.kind != WeekKind.BUILD
            Column(Fill.padding(top = 10.dp)) {
                Txt(
                    stringResource(if (light) Res.string.plan_preview_week_light else Res.string.plan_preview_week, week.number, dayText(week.monday)),
                    14, weight = FontWeight.Bold, color = if (light) PlanColors.goodText else Palette.ink,
                )
                if (week.workouts.isEmpty()) Muted(stringResource(Res.string.plan_no_workouts), size = 13)
                for ((weekday, items) in week.workouts.groupBy { it.weekday }) {
                    val first = WorkoutLibrary.byId(items.first().workoutId) ?: continue
                    val spell = WorkoutLibrary.longSpellMinutesOf(first.id)
                    val name = if (spell != null) stringResource(Res.string.plan_long_day_blocks_of, items.size, spell) else contentNames().workoutName(first.id, first.name)
                    Muted("${weekday?.let { weekdayShort(it) }.orEmpty()} · $name", size = 13)
                }
            }
        }
    }
}

/** Before a long plan: what it cannot do and who should see a doctor first. Before any plan that replaces a running one: that it stops. */
@Composable
internal fun StartQuestion(long: Boolean, replaces: Boolean, onCancel: () -> Unit, onStart: () -> Unit) {
    ModalCard(onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(if (long) Res.string.plan_health_title else Res.string.plan_replace_title), 19, weight = FontWeight.Bold)
            if (replaces) Txt(stringResource(Res.string.plan_replace_text), 15, weight = FontWeight.Bold)
            if (long) {
                Muted(stringResource(Res.string.plan_health_water), size = 14)
                Muted(stringResource(Res.string.plan_health_doctor), size = 14)
                Muted(stringResource(Res.string.plan_health_back), size = 14)
            }
            PillButton(stringResource(if (replaces) Res.string.plan_replace_yes else Res.string.plan_start), onStart, Fill, ButtonStyle.PRIMARY, height = 48.dp)
            PillButton(stringResource(Res.string.cancel), onCancel, Fill, ButtonStyle.OUTLINE, height = 48.dp)
        }
    }
}

@Composable
internal fun DayCircle(text: String, dark: Boolean = false) {
    Box(Modifier.size(34.dp).clip(CircleShape).background(if (dark) Palette.dark else Palette.field), contentAlignment = Alignment.Center) {
        Txt(text, 13, weight = FontWeight.Bold, color = if (dark) Color.White else Palette.ink, maxLines = 1)
    }
}
