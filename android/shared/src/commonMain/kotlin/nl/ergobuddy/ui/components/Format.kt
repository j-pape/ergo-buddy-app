package nl.ergobuddy.ui.components

import nl.ergobuddy.core.language.decimalText
import nl.ergobuddy.core.language.Language
import androidx.compose.runtime.Composable
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.profile.CivilDate
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.shared.resources.*
import org.jetbrains.compose.resources.stringResource

private val shortWeekdays = listOf(Res.string.wd_s_1, Res.string.wd_s_2, Res.string.wd_s_3, Res.string.wd_s_4, Res.string.wd_s_5, Res.string.wd_s_6, Res.string.wd_s_7)
private val longWeekdays = listOf(Res.string.wd_l_1, Res.string.wd_l_2, Res.string.wd_l_3, Res.string.wd_l_4, Res.string.wd_l_5, Res.string.wd_l_6, Res.string.wd_l_7)
private val shortMonths = listOf(
    Res.string.ms_1, Res.string.ms_2, Res.string.ms_3, Res.string.ms_4, Res.string.ms_5, Res.string.ms_6, Res.string.ms_7, Res.string.ms_8, Res.string.ms_9, Res.string.ms_10, Res.string.ms_11, Res.string.ms_12,
)
private val longMonths = listOf(
    Res.string.month_1, Res.string.month_2, Res.string.month_3, Res.string.month_4, Res.string.month_5, Res.string.month_6, Res.string.month_7, Res.string.month_8, Res.string.month_9, Res.string.month_10, Res.string.month_11, Res.string.month_12,
)

/** `Zo 20 dec` */
@Composable
fun dateShort(epochMs: Long, utcOffsetMinutes: Int): String = civilDateOf(epochMs, utcOffsetMinutes).let { "${stringResource(shortWeekdays[it.weekday - 1])} ${it.day} ${stringResource(shortMonths[it.month - 1])}" }

/** `Maandag 21 december` */
@Composable
fun dateLong(d: CivilDate, withYear: Boolean = false): String =
    "${stringResource(longWeekdays[d.weekday - 1])} ${d.day} ${stringResource(longMonths[d.month - 1])}" + if (withYear) " ${d.year}" else ""

/** `14 november 2026` */
@Composable
fun dateMedium(d: CivilDate): String = "${d.day} ${stringResource(longMonths[d.month - 1])} ${d.year}"

/** `2:00` for 7200 s: hours and minutes for totals. */
fun formatHoursMinutes(seconds: Int): String = "${seconds / 3600}:${(seconds % 3600 / 60).toString().padStart(2, '0')}"

/** A total time as the dashboard shows it: minutes below one hour ("12" "minuten"), else hours and minutes ("1:05" "uur"); never "0:00 uur" (V5). */
data class TotalDuration(val value: String, val inMinutes: Boolean)

fun formatTotalDuration(seconds: Int): TotalDuration =
    if (seconds < 3600) TotalDuration(if (seconds <= 0) "0" else maxOf(1, (seconds + 30) / 60).toString(), true)
    else TotalDuration(formatHoursMinutes(seconds), false)

fun formatKm(distanceM: Int, language: Language): String = decimalText((distanceM / 100.0 + 0.5).toLong(), language)

@Composable
fun WorkoutCategory.localized(): String = stringResource(
    when (this) {
        WorkoutCategory.DUUR -> Res.string.cat_duur
        WorkoutCategory.DREMPEL -> Res.string.cat_drempel
        WorkoutCategory.INTERVAL -> Res.string.cat_interval
        WorkoutCategory.HIIT -> Res.string.cat_hiit
        WorkoutCategory.AFSTAND -> Res.string.cat_afstand
        WorkoutCategory.SPRINT -> Res.string.cat_sprint
        WorkoutCategory.HERSTEL -> Res.string.cat_herstel
        WorkoutCategory.TEST -> Res.string.cat_test
    },
)

@Composable
fun clock(seconds: Int): String = formatClock(seconds)
