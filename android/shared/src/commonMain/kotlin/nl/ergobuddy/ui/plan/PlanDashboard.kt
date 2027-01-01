package nl.ergobuddy.ui.plan

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.PowerDisplay
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextAlign
import nl.ergobuddy.ui.components.noIndicationClick
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.plan.PlanRules
import nl.ergobuddy.core.plan.PlanStatus
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.UpcomingWorkout
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.workout.library.PrimaryTarget
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.WorkoutView
import nl.ergobuddy.ui.workouts.workoutView
import org.jetbrains.compose.resources.stringResource

/** What the plan screens can do. */
class PlanActions(
    val startWorkout: (String) -> Unit,
    val openWorkout: (String) -> Unit,
    val chooseGoal: () -> Unit,
    val openPlan: () -> Unit,
    val pause: () -> Unit,
    val resume: () -> Unit,
    val continueWhereLeft: () -> Unit,
    val runOn: () -> Unit,
    val change: () -> Unit,
    val stop: () -> Unit,
    val newPlan: () -> Unit,
    val closeFinished: () -> Unit,
    val planTest: () -> Unit = {},
    val removeTest: () -> Unit = {},
    val otherPlan: () -> Unit = {},
    val moveRace: (Long) -> Unit = {},
    /** Starts a schedule of the account; the flag: begin on the next Monday instead of today. */
    val startSchedule: (String, Boolean) -> Unit = { _, _ -> },
    val takeOver: () -> Unit = {},
    val keepMine: () -> Unit = {},
    val takeAccountVersion: () -> Unit = {},
    val setRaceStart: (Int) -> Unit = {},
    val now: () -> Long = { 0L },
)

/** The time trial that fits a race distance, if the library has one. */
private fun raceWorkout(distanceM: Int): String? = when (distanceM) {
    2000 -> "2000m-op-tijd"
    5000 -> "afstand-5km"
    10000 -> "afstand-10km"
    else -> null
}

/** The dark card of the dashboard: what the plan says about today (screens 10-12 of the design and the other states). */
@Composable
fun PlanHero(plan: ActivePlan, profile: UserProfile, currentYear: Int, actions: PlanActions, plannedTest: String? = null) {
    fun view(id: String) = plan.template(id, profile.effectiveFtp().value)?.let { workoutView(it, profile, currentYear) }
    Card(color = Palette.dark, radius = 24.dp) {
        when (val today = plan.today) {
            is PlanToday.TrainingDay -> {
                HeroLabel(stringResource(Res.string.plan_today), stringResource(Res.string.plan_week_count, today.week, today.done, today.total))
                Workout(view(today.workout.workoutId), today.movedFrom, actions) { if (today.blocks > 1) BlockNote(plan, today.block, actions) }
            }
            is PlanToday.Flexible -> {
                val next = today.next
                if (today.left > 0 && next != null) {
                    HeroLabel(stringResource(Res.string.plan_next_left, today.left), null)
                    Workout(view(next.workoutId), null, actions)
                } else {
                    Rest(stringResource(Res.string.plan_week_done), stringResource(Res.string.plan_done_text), next?.let { UpcomingWorkout(it, null) }, ::view, actions)
                }
            }
            is PlanToday.RestDay -> {
                HeroLabel(stringResource(Res.string.plan_today_plain), stringResource(Res.string.plan_week_count, today.week, today.done, today.total))
                val first = today.next?.day
                when {
                    plan.todayDay < plan.request.startEpochDay -> Rest(
                        stringResource(Res.string.plan_later_title), stringResource(Res.string.plan_later_text, dayText(first ?: plan.request.startEpochDay)),
                        today.next, ::view, actions,
                    )
                    today.doneToday -> Rest(stringResource(Res.string.plan_done_title), stringResource(Res.string.plan_done_text), today.next, ::view, actions)
                    else -> Rest(stringResource(Res.string.plan_rest_title), stringResource(Res.string.plan_rest_text), today.next, ::view, actions)
                }
            }
            is PlanToday.RaceDay -> {
                HeroLabel(stringResource(Res.string.plan_today), null)
                HeroTitle(stringResource(Res.string.plan_race_today), stringResource(Res.string.plan_race_text, distanceText(today.race.distanceM)), PlanGlyph.TROPHY)
                if (plan.request.longDay != null) {
                    PillButton(stringResource(Res.string.plan_race_day_view), actions.openPlan, Fill.padding(top = 12.dp), ButtonStyle.PRIMARY, height = 52.dp)
                } else raceWorkout(today.race.distanceM)?.let { id ->
                    PillButton(stringResource(Res.string.start), { actions.startWorkout(id) }, Fill.padding(top = 12.dp), ButtonStyle.PRIMARY, Glyph.PLAY, height = 52.dp)
                }
            }
            is PlanToday.Paused -> {
                HeroTitle(
                    stringResource(Res.string.plan_paused_title),
                    stringResource(if (plan.request.race == null) Res.string.plan_paused_text else Res.string.plan_paused_race_text, dayText(today.since)),
                    PlanGlyph.PAUSE,
                )
                PillButton(stringResource(Res.string.plan_resume), actions.resume, Fill.padding(top = 12.dp), ButtonStyle.PRIMARY, Glyph.PLAY, height = 52.dp)
            }
            is PlanToday.WeekMissed -> {
                HeroTitle(
                    stringResource(Res.string.plan_missed_title),
                    if (plan.request.race == null) stringResource(Res.string.plan_missed_text, today.week) else stringResource(Res.string.plan_missed_race_text),
                    PlanGlyph.PAUSE,
                )
                PillButton(
                    stringResource(if (plan.request.race == null) Res.string.plan_missed_continue else Res.string.plan_missed_lighter), actions.continueWhereLeft,
                    Fill.padding(top = 12.dp), ButtonStyle.PRIMARY, height = 48.dp,
                )
                PillButton(stringResource(Res.string.plan_missed_run_on), actions.runOn, Fill.padding(top = 8.dp), ButtonStyle.OUTLINE, height = 48.dp)
            }
            is PlanToday.Completed -> {
                HeroTitle(stringResource(Res.string.plan_finished_title), stringResource(Res.string.plan_finished_text, today.summary.done, today.summary.planned), PlanGlyph.TROPHY)
                PillButton(stringResource(Res.string.plan_finished_view), actions.openPlan, Fill.padding(top = 12.dp), ButtonStyle.PRIMARY, height = 52.dp)
            }
        }
        if (plannedTest != null && offersTest(plan)) PlannedTest(plan, plannedTest, actions)
    }
}

/** A planned test is offered on training, rest and flexible days, and after the plan; not while paused, on a missed week or just before a race. */
internal fun offersTest(plan: ActivePlan): Boolean {
    val race = plan.request.race
    if (race != null && race.epochDay - plan.todayDay in 0..PlanRules.NO_HARD_DAYS_BEFORE_RACE.toLong()) return false
    return when (plan.today) {
        is PlanToday.TrainingDay, is PlanToday.RestDay, is PlanToday.Flexible, is PlanToday.Completed -> true
        else -> false
    }
}

/**
 * The planned FTP test below the plan's workout: the plan stays first, and a rowed test counts as one hard workout of the week, so it takes the place
 * of one instead of coming on top.
 */
@Composable
private fun PlannedTest(plan: ActivePlan, testId: String, actions: PlanActions) {
    val hardToday = when (val today = plan.today) {
        is PlanToday.TrainingDay -> today.workout.stimulus.hard
        is PlanToday.Flexible -> today.next?.stimulus?.hard == true
        else -> false
    }
    Column(Fill.padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(PlanColors.darkBox).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Txt(stringResource(Res.string.plan_test_title), 15, weight = FontWeight.Bold, color = Color.White)
        Txt(stringResource(if (hardToday) Res.string.plan_test_instead else Res.string.plan_test_later), 13, color = Palette.darkMute)
        val name = WorkoutLibrary.byId(testId)?.name.orEmpty()
        PillButton(stringResource(Res.string.plan_test_start, name), { actions.startWorkout(testId) }, Fill.padding(top = 8.dp), ButtonStyle.OUTLINE, height = 48.dp)
        Txt(
            stringResource(Res.string.fit_unplan), 13, Fill.noIndicationClick(actions.removeTest).padding(top = 12.dp, bottom = 2.dp), FontWeight.Bold,
            Palette.darkMute, align = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroLabel(label: String, right: String?) {
    FlowRow(Fill.padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Txt(label, 12, weight = FontWeight.Bold, color = Palette.accent)
        if (right != null) Txt(right, 13, color = Palette.darkMute, maxLines = 1)
    }
}

@Composable
private fun HeroTitle(title: String, text: String, glyph: PlanGlyph) {
    Row(Fill, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(PlanColors.darkBox), contentAlignment = Alignment.Center) { PlanIcon(glyph, 26.dp, Palette.accent) }
        Column(Modifier.weight(1f)) {
            Txt(title, 22, weight = FontWeight.Bold, color = Color.White)
            Txt(text, 14, color = Palette.darkMute)
        }
    }
}

@Composable
private fun Workout(view: WorkoutView?, movedFrom: Int?, actions: PlanActions, note: @Composable () -> Unit = {}) {
    if (view == null) return
    val target = stringResource(
        when (view.template.primaryTarget) {
            PrimaryTarget.POWER -> if (LocalPowerDisplay.current.display == PowerDisplay.SPLIT) Res.string.goal_split else Res.string.goal_watt
            PrimaryTarget.HEART_RATE -> Res.string.goal_hr
            PrimaryTarget.SPLIT -> if (LocalPowerDisplay.current.display == PowerDisplay.WATT) Res.string.goal_watt else Res.string.goal_split
            PrimaryTarget.STROKE_RATE -> Res.string.goal_spm
            PrimaryTarget.OPEN -> Res.string.goal_open
        },
    ).replaceFirstChar { it.lowercase() }
    Txt(contentNames().workoutName(view.template.id, view.template.name), 24, weight = FontWeight.Bold, color = Color.White)
    Txt(metaText(view, target), 14, color = Palette.darkMute)
    if (movedFrom != null) Txt(stringResource(Res.string.plan_moved_from, weekdayLong(movedFrom)), 13, color = Palette.accent)
    if (view.ctx.ftp.estimated && view.template.primaryTarget != PrimaryTarget.HEART_RATE) {
        Badge(stringResource(Res.string.plan_ftp_estimated), Modifier.padding(top = 6.dp), bg = Palette.warn, fg = Palette.ink)
    }
    note()
    BlockChart(blockBars(view.workout.blocks, view.ctx.ftp.value), Modifier.padding(vertical = 10.dp), height = 40.dp, onDark = true)
    PillButton(stringResource(Res.string.start), { actions.startWorkout(view.template.id) }, Fill, ButtonStyle.PRIMARY, Glyph.PLAY, height = 52.dp)
}

/** Which of the two blocks of a long day is next, and how long ago the first one ended. */
@Composable
private fun BlockNote(plan: ActivePlan, block: Int, actions: PlanActions) {
    Txt(stringResource(if (block == 1) Res.string.plan_block_first else Res.string.plan_block_second), 14, Modifier.padding(top = 6.dp), FontWeight.Bold, Palette.accent)
    val ended = plan.blockEndedMs ?: return
    if (block == 1) return
    var now by remember { mutableStateOf(actions.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = actions.now()
        }
    }
    Txt(stringResource(Res.string.plan_block_rested, ((now - ended) / 60_000).toInt().coerceAtLeast(0)), 14, color = Palette.darkMute)
}

@Composable
private fun Rest(title: String, text: String, next: UpcomingWorkout?, view: (String) -> WorkoutView?, actions: PlanActions) {
    HeroTitle(title, text, PlanGlyph.MOON)
    val workout = next?.let { view(it.workout.workoutId) } ?: return
    Column(Fill.padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(PlanColors.darkBox).padding(horizontal = 12.dp, vertical = 10.dp)) {
        val day = next.day
        Txt(
            if (day == null) stringResource(Res.string.plan_next_plain) else stringResource(Res.string.plan_next_on, weekdayLong(civil(day).weekday)),
            13, color = Palette.darkMute,
        )
        Txt("${contentNames().workoutName(workout.template.id, workout.template.name)} · ${stringResource(Res.string.wk_minutes, workout.minutes)}", 15, weight = FontWeight.Bold, color = Color.White)
    }
    PillButton(stringResource(Res.string.plan_train_anyway), { actions.startWorkout(workout.template.id) }, Fill.padding(top = 10.dp), ButtonStyle.OUTLINE, height = 48.dp)
}

/** "Week 2 van 8" with how it stands. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekHeader(plan: ActivePlan) {
    val week = plan.current
    // the chip goes below the title when both do not fit next to each other
    FlowRow(Fill, horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Txt(stringResource(Res.string.plan_week_of, week.week.number, plan.weeks.size), 18, weight = FontWeight.Bold, maxLines = 1)
        when {
            plan.paused -> Chip(stringResource(Res.string.plan_paused_chip), Palette.warn, Palette.ink)
            week.dropped > 0 -> Chip(stringResource(Res.string.plan_dropped, week.dropped), Palette.warn, Palette.ink)
            else -> Chip(stringResource(Res.string.plan_on_track), Palette.softIn, PlanColors.goodText)
        }
    }
}

/** The week card below the hero: the days of the week (or the workouts without fixed days) and how far the plan is. */
@Composable
fun PlanWeekCard(plan: ActivePlan, actions: PlanActions) {
    val week = plan.current
    Card(radius = 24.dp, onClick = actions.openPlan) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WeekHeader(plan)
            if (plan.request.fixedDays.isNotEmpty()) DayStrip(plan) else Tiles(plan)
            WeekProgress(week.week.number, plan.weeks.size)
            val left = plan.weeks.size - week.week.number
            val rest = when (left) {
                0 -> stringResource(Res.string.plan_last_week)
                1 -> stringResource(Res.string.plan_left_week)
                else -> counted(left, Res.string.plan_left_weeks_one, Res.string.plan_left_weeks, left)
            }
            val light = plan.weeks.drop(week.week.number).firstOrNull { it.week.kind == WeekKind.LIGHT }?.week?.number
            val note = when {
                week.week.kind != WeekKind.BUILD -> stringResource(Res.string.plan_this_light)
                light != null -> stringResource(Res.string.plan_light_next, light)
                else -> null
            }
            Muted(if (note == null) rest else "$rest · $note", size = 13)
        }
    }
}

private enum class DayState { HALF, EMPTY, DONE, TODAY, PLANNED, REST, RACE }

@Composable
private fun DayStrip(plan: ActivePlan) {
    val week = plan.current
    Row(Fill, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (weekday in 1..7) {
            val date = week.week.monday + weekday - 1
            val here = week.items.filter { it.day == date }
            val spells = week.items.filter { it.workout.weekday == weekday && WorkoutLibrary.longSpellMinutesOf(it.workout.workoutId) != null }
            val half = here.any { it.status == PlanStatus.DONE && it in spells } && spells.any { it.status != PlanStatus.DONE }
            val state = when {
                date == plan.request.race?.epochDay -> DayState.RACE
                half -> DayState.HALF
                here.any { it.status == PlanStatus.DONE } -> DayState.DONE
                here.any { it.status == PlanStatus.OPEN } -> if (date == plan.todayDay) DayState.TODAY else DayState.PLANNED
                date == plan.todayDay -> DayState.REST
                else -> DayState.EMPTY
            }
            val shape = RoundedCornerShape(14.dp)
            var box = Modifier.weight(1f).height(52.dp).clip(shape)
            box = when (state) {
                DayState.DONE -> box.background(Palette.good)
                DayState.HALF -> box.background(Palette.softIn).border(3.dp, Palette.good, shape)
                DayState.TODAY, DayState.REST -> box.border(3.dp, Palette.ink, shape)
                DayState.RACE -> box.background(Palette.accent)
                DayState.PLANNED -> box.background(Palette.field).border(2.dp, Palette.fieldBorder, shape)
                DayState.EMPTY -> box
            }
            val color = when (state) { DayState.DONE -> Color.White; DayState.EMPTY -> Palette.mute; else -> Palette.ink }
            Column(box, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                // an English day ("Wed") is three letters in a narrow cell: a little smaller
                val day = weekdayShort(weekday)
                Txt(day, 13, weight = FontWeight.Bold, color = color, maxLines = 1, sizeSp = if (day.length > 2) 10.5f else null)
                when (state) {
                    DayState.DONE -> GlyphIcon(Glyph.CHECK, 14.dp, Color.White)
                    DayState.HALF -> Txt(stringResource(Res.string.plan_block_half), 12, weight = FontWeight.Bold, maxLines = 1)
                    DayState.TODAY -> GlyphIcon(Glyph.PLAY, 12.dp, Palette.ink)
                    DayState.REST -> PlanIcon(PlanGlyph.MOON, 14.dp)
                    DayState.PLANNED -> Box(Modifier.size(6.dp).clip(CircleShape).background(Palette.mute))
                    DayState.RACE -> GlyphIcon(Glyph.FLAG, 14.dp, Palette.ink)
                    DayState.EMPTY -> Unit
                }
            }
        }
    }
}

/** A word longer than this would break in the middle in a tile. */
private const val LONGEST_TILE_WORD = 10

/** The week without fixed days: a tile per workout, or a row per workout when the names would not fit in tiles. */
@Composable
private fun Tiles(plan: ActivePlan) {
    val items = plan.current.items
    val next = items.firstOrNull { it.status == PlanStatus.OPEN }?.workout?.key
    val names = contentNames()
    BoxWithConstraints(Fill) {
        val longest = items.maxOfOrNull { item ->
            names.workoutName(item.workout.workoutId, plan.nameOf(item.workout.workoutId)).split(' ', '-').maxOf { it.length }
        } ?: 0
        if (maxWidth >= 280.dp && longest <= LONGEST_TILE_WORD) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in items.chunked(3)) {
                    Row(Fill.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (item in row) Tile(plan, item.workout, item.status, item.workout.key == next, Modifier.weight(1f).fillMaxHeight())
                        for (i in row.size until 3) Box(Modifier.weight(1f))
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in items) TileRow(plan, item.workout, item.status, item.workout.key == next)
            }
        }
    }
}

private fun Modifier.tileLook(status: PlanStatus, next: Boolean): Modifier {
    val shape = RoundedCornerShape(14.dp)
    val box = clip(shape)
    return when {
        status == PlanStatus.DONE -> box.background(Palette.softIn)
        next -> box.border(3.dp, Palette.ink, shape)
        else -> box.background(Palette.field).border(2.dp, Palette.fieldBorder, shape)
    }
}

@Composable
private fun TileIcon(status: PlanStatus, next: Boolean) {
    when {
        status == PlanStatus.DONE -> GlyphIcon(Glyph.CHECK, 18.dp, PlanColors.goodText)
        status == PlanStatus.DROPPED -> GlyphIcon(Glyph.CLOSE, 16.dp, Palette.mute)
        next -> GlyphIcon(Glyph.PLAY, 16.dp, Palette.ink)
        else -> GlyphIcon(Glyph.TIMER, 18.dp, Palette.mute)
    }
}

@Composable
private fun TileRow(plan: ActivePlan, workout: PlannedWorkout, status: PlanStatus, next: Boolean) {
    Row(Fill.tileLook(status, next).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TileIcon(status, next)
        Txt(contentNames().workoutName(workout.workoutId, plan.nameOf(workout.workoutId)), 13, Modifier.weight(1f), FontWeight.Bold)
    }
}

@Composable
private fun Tile(plan: ActivePlan, workout: PlannedWorkout, status: PlanStatus, next: Boolean, modifier: Modifier) {
    Column(modifier.tileLook(status, next).padding(PaddingValues(8.dp)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TileIcon(status, next)
        Txt(contentNames().workoutName(workout.workoutId, plan.nameOf(workout.workoutId)), 13, weight = FontWeight.Bold)
    }
}

/** The question after a missed week (screen 16); closing it leaves the question on the dashboard card. */
@Composable
fun MissedWeekDialog(plan: ActivePlan, week: Int, actions: PlanActions, onDismiss: () -> Unit) {
    val race = plan.request.race != null
    ModalCard(onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Palette.warn), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.CALENDAR, 26.dp) }
                Txt(stringResource(Res.string.plan_missed_title), 20, Modifier.weight(1f), FontWeight.Bold)
            }
            Muted(if (race) stringResource(Res.string.plan_missed_race_text) else stringResource(Res.string.plan_missed_text, week), size = 15)
            PillButton(stringResource(if (race) Res.string.plan_missed_lighter else Res.string.plan_missed_continue), actions.continueWhereLeft, Fill, ButtonStyle.PRIMARY, height = 52.dp)
            PillButton(stringResource(Res.string.plan_missed_run_on), actions.runOn, Fill, ButtonStyle.OUTLINE, height = 52.dp)
        }
    }
}
