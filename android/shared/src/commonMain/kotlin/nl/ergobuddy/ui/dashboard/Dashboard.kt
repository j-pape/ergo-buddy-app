package nl.ergobuddy.ui.dashboard

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.PowerDisplay
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import nl.ergobuddy.core.history.HistoryStats
import nl.ergobuddy.core.history.Last7Days
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.hourOfDay
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.workout.library.PrimaryTarget
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.plan.DashboardPlan
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.WorkoutView
import nl.ergobuddy.ui.workouts.minutesText
import org.jetbrains.compose.resources.stringResource

/** Dashboard (07): greeting, the suggested workout, the schedule invitation, the last 7 days and the most recent sessions. */
@Composable
fun DashboardScreen(
    name: String,
    nowMs: Long,
    utcOffsetMinutes: Int,
    suggestion: WorkoutView,
    ftpEstimated: Boolean,
    last7: Last7Days,
    recent: List<StoredSession>,
    landscape: Boolean,
    onStart: () -> Unit,
    onChooseGoal: () -> Unit,
    onAllHistory: () -> Unit,
    onOpenSession: (Long) -> Unit,
    /** The running training plan: it takes the place of the suggestion and of the invitation to choose a goal. */
    plan: DashboardPlan? = null,
    /** Set when the suggestion is a planned FTP test: it can be removed there. */
    onRemoveTest: (() -> Unit)? = null,
) {
    val date = civilDateOf(nowMs, utcOffsetMinutes)
    val greeting = when (hourOfDay(nowMs, utcOffsetMinutes)) {
        in 5..11 -> Res.string.dash_morning
        in 12..17 -> Res.string.dash_afternoon
        else -> Res.string.dash_evening
    }
    val greetingPlain = when (hourOfDay(nowMs, utcOffsetMinutes)) {
        in 5..11 -> Res.string.dash_morning_plain
        in 12..17 -> Res.string.dash_afternoon_plain
        else -> Res.string.dash_evening_plain
    }
    PageBody {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title(if (name.isBlank()) stringResource(greetingPlain) else stringResource(greeting, name.trim()), size = if (landscape) 28 else 24)
                Muted(dateLong(date), size = 13)
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) { if (name.isBlank()) GlyphIcon(Glyph.USER, 20.dp, Color.White) else Txt(name.trim().take(1).uppercase(), 17, weight = FontWeight.Bold) }
        }
        val suggested: @Composable () -> Unit = plan?.hero ?: { SuggestedCard(suggestion, ftpEstimated, onStart, onRemoveTest) }
        val schedule: @Composable () -> Unit = plan?.week ?: { PlanCard(onChooseGoal, stacked = landscape) }
        val stats: @Composable () -> Unit = { StatsCard(last7) }
        val recentCard: @Composable () -> Unit = { RecentCard(recent, utcOffsetMinutes, onAllHistory, onOpenSession) }
        if (landscape && plan != null) {
            // with a plan: today's card left, the week and the rest right, so the week strip has room
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f)) { suggested() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { schedule(); stats(); recentCard() }
            }
        } else if (landscape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1.9f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    suggested()
                    stats()
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    recentCard()
                    schedule()
                }
            }
        } else {
            suggested(); schedule(); stats(); recentCard()
        }
    }
}

@Composable
private fun SuggestedCard(v: WorkoutView, ftpEstimated: Boolean, onStart: () -> Unit, onRemoveTest: (() -> Unit)?) {
    Card(color = Palette.dark, radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(Res.string.dash_suggested), 12, Modifier.weight(1f), FontWeight.Bold, Palette.accent)
            Txt(
                stringResource(when (v.template.primaryTarget) { PrimaryTarget.POWER -> if (LocalPowerDisplay.current.display == PowerDisplay.SPLIT) Res.string.goal_split else Res.string.goal_watt; PrimaryTarget.HEART_RATE -> Res.string.goal_hr; PrimaryTarget.SPLIT -> if (LocalPowerDisplay.current.display == PowerDisplay.WATT) Res.string.goal_watt else Res.string.goal_split; PrimaryTarget.STROKE_RATE -> Res.string.goal_spm; PrimaryTarget.OPEN -> Res.string.goal_open }),
                12, color = Palette.darkMute,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(contentNames().workoutName(v.template.id, v.template.name), 26, weight = FontWeight.Bold, color = Color.White)
                val target = v.mainTargetText(LocalPowerDisplay.current.display) ?: stringResource(Res.string.target_open)
                Txt("${minutesText(v)} · ${v.template.category.localized()} · ${stringResource(Res.string.dash_goal)} ${target.replace(' ', '\u00A0').replace("–", "\u2060–\u2060")}", 13, color = Palette.darkMute)
                if (ftpEstimated && v.template.primaryTarget != PrimaryTarget.HEART_RATE) Badge(stringResource(Res.string.ftp_estimated_badge), Modifier.padding(top = 6.dp), bg = Palette.warn, fg = Palette.ink)
            }
            PillButton(stringResource(Res.string.start), onStart, style = ButtonStyle.PRIMARY, icon = Glyph.PLAY, height = 48.dp)
        }
        BlockChart(blockBars(v.workout.blocks, v.ctx.ftp.value), Modifier.padding(top = 14.dp), height = 46.dp, onDark = true)
        if (onRemoveTest != null) Txt(
            stringResource(Res.string.fit_unplan), 13, Modifier.noIndicationClick(onRemoveTest).padding(top = 14.dp, bottom = 2.dp), FontWeight.Bold, Palette.darkMute,
        )
    }
}

/** [stacked]: the icon above the title (in the narrow column of the landscape dashboard the title needs the whole width, or a long word breaks in the middle). */
@Composable
private fun PlanCard(onChooseGoal: () -> Unit, stacked: Boolean = false) {
    val dash = Palette.tlDone
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).drawBehind {
            drawRoundRect(dash, cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
        }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (stacked) {
            GlyphIcon(Glyph.CALENDAR, 24.dp)
            Txt(stringResource(Res.string.dash_plan_title), 16, weight = FontWeight.Bold)
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlyphIcon(Glyph.CALENDAR, 24.dp)
            Txt(stringResource(Res.string.dash_plan_title), 18, weight = FontWeight.Bold)
        }
        Muted(stringResource(Res.string.dash_plan_text), size = 13)
        PillButton(stringResource(Res.string.dash_choose_goal), onChooseGoal, Modifier.padding(top = 6.dp), ButtonStyle.OUTLINE, trailingIcon = Glyph.CHEVRON_RIGHT, height = 40.dp)
    }
}

@Composable
private fun StatsCard(l: Last7Days) {
    Card(radius = 24.dp) {
        Muted(stringResource(Res.string.dash_last7), size = 11)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column { Txt("${l.workouts}", 34, weight = FontWeight.Bold); Muted(stringResource(Res.string.dash_workouts), size = 12) }
            val total = formatTotalDuration(l.seconds)
            Column { Txt(total.value, 34, weight = FontWeight.Bold); Muted(stringResource(if (total.inMinutes) Res.string.dash_minutes else Res.string.dash_hours), size = 12) }
        }
    }
}

@Composable
private fun RecentCard(recent: List<StoredSession>, offset: Int, onAll: () -> Unit, onOpen: (Long) -> Unit) {
    Card(radius = 24.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Muted(stringResource(Res.string.dash_recent), Modifier.weight(1f), size = 11)
            if (recent.isNotEmpty()) Txt(stringResource(Res.string.dash_all), 12, Modifier.noIndicationClick(onAll), FontWeight.Bold)
        }
        if (recent.isEmpty()) {
            Muted(stringResource(Res.string.dash_recent_empty), Modifier.padding(vertical = 16.dp), size = 13)
        } else for (s in recent.take(3)) {
            Column(Modifier.fillMaxWidth().noIndicationClick { onOpen(s.id) }.padding(vertical = 12.dp)) {
                // the name may use two lines; the figures stay together on their own line, so a value never breaks into single characters
                Txt(contentNames().workoutName(s.record.workoutId, s.record.workoutName), 15, weight = FontWeight.Bold, maxLines = 3)
                Muted(dateShort(s.record.startedAtMs, offset), size = 12)
                Muted(listOfNotNull(formatClock(s.record.durationSec), s.record.avgPowerW?.let { "$it\u00A0W" }).joinToString("  ·  "), size = 12)
            }
        }
    }
}
