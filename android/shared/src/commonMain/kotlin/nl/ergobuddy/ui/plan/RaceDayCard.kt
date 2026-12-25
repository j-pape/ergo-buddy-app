package nl.ergobuddy.ui.plan

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.ShownTarget
import nl.ergobuddy.core.present.PowerDisplay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RaceDaySchedule
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.settings.EditValueDialog
import org.jetbrains.compose.resources.stringResource

/** From this many days before a long race its card stands above the week. */
internal const val RACE_SOON_DAYS = 14L

/** The usual reserve date of a race is two weeks later. */
private const val RESERVE_DAYS = 14L

private fun clock(minute: Int): String = "${(minute / 60) % 24}:${(minute % 60).toString().padStart(2, '0')}"

/** `6:30` or `06.30` as minutes after midnight, or null. */
internal fun parseClock(text: String): Int? {
    val parts = text.trim().split(':', '.')
    if (parts.size != 2 || parts[1].length != 2) return null
    val hours = parts[0].toIntOrNull() ?: return null
    val minutes = parts[1].toIntOrNull() ?: return null
    return if (hours in 0..23 && minutes in 0..59) hours * 60 + minutes else null
}

/** Race day of a long race: no start button, but the effort to row at, the swaps, eating and drinking, and moving to another date. */
@Composable
internal fun RaceDayCard(plan: ActivePlan, race: Race, profile: UserProfile, landscape: Boolean, actions: PlanActions) {
    var editing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    val start = plan.running.raceStartMinute
    Card(radius = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Cap(stringResource(Res.string.plan_race_card))
            Txt("${dayText(race.epochDay, withYear = true)} · ${distanceText(race.distanceM)}", 16, weight = FontWeight.Bold)
            val watts = RaceDaySchedule.watts(race, profile.effectiveFtp().value)
            val display = LocalPowerDisplay.current.display
            val effort = if (display == PowerDisplay.SPLIT) {
                // the fast end of the split goes with the most watts: slow to fast, like everywhere
                val shown = ShownTarget.of(nl.ergobuddy.core.workout.Target.Power(watts.first, watts.last), display)!!
                stringResource(Res.string.plan_race_effort_split, shown.easyText(), shown.hardText(), RaceDaySchedule.STROKE_RATE.first, RaceDaySchedule.STROKE_RATE.last)
            } else stringResource(Res.string.plan_race_effort, watts.first, watts.last, RaceDaySchedule.STROKE_RATE.first, RaceDaySchedule.STROKE_RATE.last)
            Txt(effort, 15)
            Muted(stringResource(Res.string.plan_race_effort_note), size = 13)
            Row(Fill, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Muted(stringResource(Res.string.plan_race_start), size = 12)
                    Txt(start?.let(::clock) ?: "–", 18, weight = FontWeight.Bold, maxLines = 1)
                }
                PillButton(stringResource(if (start == null) Res.string.plan_race_start_set else Res.string.plan_change), { editing = true }, style = ButtonStyle.OUTLINE, height = 40.dp)
            }
            if (start != null && race.turns != null) {
                Cap(stringResource(Res.string.plan_race_swaps), Modifier.padding(top = 4.dp))
                for (turn in RaceDaySchedule.turns(race, start)) {
                    Row(Fill, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Txt("${clock(turn.fromMinute)}–${clock(turn.toMinute)}", 14, maxLines = 1)
                        Txt(
                            stringResource(if (turn.rowing) Res.string.plan_race_row else Res.string.plan_race_rest), 14,
                            weight = if (turn.rowing) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
                Muted(stringResource(Res.string.plan_race_swaps_note), size = 13)
            }
            Muted(stringResource(Res.string.plan_race_food), size = 14)
            PillButton(stringResource(Res.string.plan_race_move), { moving = true }, Fill, ButtonStyle.OUTLINE, height = 48.dp)
        }
    }
    if (editing) {
        val error = stringResource(Res.string.plan_race_start_error)
        EditValueDialog(
            stringResource(Res.string.plan_race_start_title), start?.let(::clock) ?: "7:00", { editing = false },
            { text -> parseClock(text)?.let(actions.setRaceStart); editing = false }, validate = { if (parseClock(it) != null) null else error },
            numeric = false,
        )
    }
    if (moving) DatePickDialog(
        stringResource(Res.string.plan_race_move_title), race.epochDay + RESERVE_DAYS, maxOf(plan.todayDay, race.epochDay - RESERVE_DAYS)..(race.epochDay + 180),
        landscape, { moving = false },
    ) { actions.moveRace(it); moving = false }
}
