package nl.ergobuddy.ui.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.fitness.FitnessComparison
import nl.ergobuddy.core.fitness.FitnessVerdict
import nl.ergobuddy.core.fitness.NotComparableReason
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.Badge
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.SegmentedControl
import nl.ergobuddy.ui.components.Title
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.components.dateLong
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Historie with the two tabs of design 19: [workouts] is the existing history, the other tab is the fitness trend. */
@Composable
fun HistoryTabs(tab: Int, onSelect: (Int) -> Unit, landscape: Boolean, workouts: @Composable () -> Unit, fitness: @Composable () -> Unit) {
    val options = listOf(stringResource(Res.string.fit_tab_workouts), stringResource(Res.string.fit_tab_fitness))
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            // in landscape the title sits beside the switch on both tabs; upright each tab has its own below it
            if (landscape) Title(stringResource(Res.string.nav_history), Modifier.weight(1f), 24)
            SegmentedControl(options, tab, onSelect, if (landscape) Modifier.width(240.dp) else Modifier.fillMaxWidth())
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { if (tab == 0) workouts() else fitness() }
    }
}

/** The fitness tab (designs 19-21), with the honest states while there is little or nothing to say. */
@Composable
fun FitnessScreen(state: FitnessUiState, utcOffsetMinutes: Int, landscape: Boolean, onCancelTest: () -> Unit) {
    val trend = state.trend
    val chart: @Composable () -> Unit = {
        if (trend != null && trend.points.isNotEmpty()) Card(
            Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(if (landscape) 12.dp else 18.dp),
        ) {
            Txt(stringResource(Res.string.fit_chart_title), if (landscape) 14 else 16, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.fit_chart_sub, trend.referenceHr ?: 0), Modifier.padding(bottom = if (landscape) 2.dp else 8.dp), size = if (landscape) 11 else 13)
            FitnessChart(trend, state.nowMs, utcOffsetMinutes, if (landscape) 118.dp else 210.dp)
            val base = trend.baselineW
            val recent = trend.recentW
            if (base != null && recent != null) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (landscape) 8.dp else 14.dp)) {
                Legend(stringResource(Res.string.fit_legend_first, roundHalfUpInt(base)), Palette.mute, if (landscape) 11 else 13)
                Legend(stringResource(Res.string.fit_legend_last, roundHalfUpInt(recent)), Palette.good, if (landscape) 11 else 13)
            }
        }
    }
    val info: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.testPlanned) PlannedCard(onCancelTest)
            StatusCard(state, utcOffsetMinutes)
            state.notCounted?.let { SkipCard(it) }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!landscape) PageHeader(stringResource(Res.string.nav_history), null, false)
        if (!state.loaded) return@Column
        if (landscape && trend != null && trend.points.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1.3f)) { chart() }
                Box(Modifier.weight(1f)) { info() }
            }
        } else {
            chart()
            info()
        }
    }
}

@Composable
private fun Legend(text: String, color: androidx.compose.ui.graphics.Color, size: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(16.dp).height(3.dp).clip(CircleShape).background(color))
        Muted(text, size = size)
    }
}

@Composable
private fun PlannedCard(onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth(), radius = 22.dp) {
        Txt(stringResource(Res.string.fit_planned_title), 17, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.fit_planned_text), Modifier.padding(top = 4.dp, bottom = 10.dp), size = 13)
        PillButton(stringResource(Res.string.fit_planned_cancel), onCancel, style = ButtonStyle.OUTLINE, height = 40.dp)
    }
}

@Composable
private fun StatusCard(state: FitnessUiState, utcOffsetMinutes: Int) {
    val trend = state.trend
    val comparison = state.comparison
    Card(Modifier.fillMaxWidth(), radius = 22.dp) {
        val last = trend?.lastMeasurementMs
        when {
            last == null -> TitleAndText(stringResource(Res.string.fit_none_title), stringResource(Res.string.fit_none_text))
            trend.noRecentMeasurements -> TitleAndText(
                stringResource(Res.string.fit_stale_title),
                stringResource(Res.string.fit_stale_text, dateLong(civilDateOf(last, utcOffsetMinutes)).substringAfter(' ')),
            )
            comparison is FitnessComparison.NotEnoughData && comparison.reason == NotComparableReason.TOO_FEW_MEASUREMENTS -> Progress(comparison, state.restarted)
            comparison is FitnessComparison.NotEnoughData -> TitleAndText(
                stringResource(Res.string.fit_wait_title),
                stringResource(
                    when (comparison.reason) {
                        NotComparableReason.RECENT_TOO_SPREAD_OUT -> Res.string.fit_wait_spread
                        NotComparableReason.INTENSITY_DIFFERS -> Res.string.fit_wait_intensity
                        else -> Res.string.fit_wait_close
                    },
                ),
            )
            comparison is FitnessComparison.Compared -> Verdict(comparison)
        }
        state.lastTest?.let { test ->
            Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(Palette.line))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val date = civilDateOf(test.atMs, utcOffsetMinutes)
                Muted(stringResource(Res.string.fit_last_test, dateLong(date).substringAfter(' ')), Modifier.weight(1f), size = 13)
                Txt(stringResource(Res.string.fit_msg_watts, test.ftpW), 14, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TitleAndText(title: String, text: String) {
    Txt(title, 17, weight = FontWeight.Bold)
    Muted(text, Modifier.padding(top = 6.dp), size = 14)
}

@Composable
private fun Progress(data: FitnessComparison.NotEnoughData, restarted: Boolean) {
    val more = data.stillNeeded
    val title = if (restarted) {
        if (more == 1) stringResource(Res.string.fit_more_new_one) else stringResource(Res.string.fit_more_new, more)
    } else {
        if (more == 1) stringResource(Res.string.fit_more_one) else stringResource(Res.string.fit_more, more)
    }
    TitleAndText(title, stringResource(Res.string.fit_more_text))
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(data.needed) { i ->
            Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(if (i < data.collected) Palette.good else Palette.tlTodo))
        }
    }
    Muted(stringResource(Res.string.fit_collected, data.collected, data.needed), size = 13)
}

@Composable
private fun Verdict(c: FitnessComparison.Compared) {
    val watts = roundHalfUpInt(c.recentW) - roundHalfUpInt(c.baselineW)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt(
                when {
                    // a watt or two is no difference worth a number
                    watts >= SMALL_WATTS -> stringResource(Res.string.fit_more_watts, watts)
                    watts <= -SMALL_WATTS -> stringResource(Res.string.fit_less_watts, -watts)
                    else -> stringResource(Res.string.fit_same_watts)
                },
                20, weight = FontWeight.Bold,
            )
            Muted(stringResource(Res.string.fit_compare_sub), size = 13)
        }
        val chip: Triple<StringResource, androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> = when (c.verdict) {
            FitnessVerdict.BETTER -> Triple(Res.string.fit_chip_better, Palette.softIn, Palette.ink)
            FitnessVerdict.LOWER -> Triple(Res.string.fit_chip_lower, Palette.softLow, Palette.ink)
            FitnessVerdict.NO_CHANGE -> Triple(Res.string.fit_chip_same, Palette.chip, Palette.subtle)
        }
        Badge(stringResource(chip.first), Modifier.padding(start = 8.dp), bg = chip.second, fg = chip.third)
    }
}

private const val SMALL_WATTS = 3

@Composable
private fun SkipCard(reason: NotCounted) {
    Card(Modifier.fillMaxWidth(), radius = 22.dp) {
        TitleAndText(
            stringResource(Res.string.fit_skip_title),
            stringResource(
                when (reason) {
                    NotCounted.NO_HEART_RATE -> Res.string.fit_skip_hr
                    NotCounted.TOO_SHORT -> Res.string.fit_skip_short
                    NotCounted.WARMUP -> Res.string.fit_skip_warmup
                    NotCounted.AFTER_SPRINT -> Res.string.fit_skip_sprint
                    NotCounted.UNEVEN -> Res.string.fit_skip_uneven
                    NotCounted.TOO_EASY -> Res.string.fit_skip_easy
                    NotCounted.TOO_HARD -> Res.string.fit_skip_hard
                    NotCounted.HEART_RATE_LOW -> Res.string.fit_skip_hr_low
                    NotCounted.HEART_RATE_HIGH -> Res.string.fit_skip_hr_high
                    NotCounted.NO_WORK_BLOCK -> Res.string.fit_skip_no_block
                },
            ),
        )
    }
}
