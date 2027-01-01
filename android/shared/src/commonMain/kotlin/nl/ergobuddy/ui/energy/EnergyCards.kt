package nl.ergobuddy.ui.energy

import nl.ergobuddy.ui.components.LocalLanguage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.energy.EnergyEntry
import nl.ergobuddy.core.energy.EnergyPeriods
import nl.ergobuddy.core.energy.PeriodType
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.SegmentedControl
import nl.ergobuddy.ui.components.Txt
import org.jetbrains.compose.resources.stringResource

/** What the end screen of a workout shows about the energy: [wh], the [comparisonId] (null = only the energy) and whether "Nog een" has another to show. */
data class EnergyUi(val wh: Double, val comparisonId: String?, val canChange: Boolean)

/**
 * "115 Wh opgewekt" with the comparison below it; [onAnother] shows the "Nog een" button (null = none: the result page of a session, or a single suitable
 * comparison). Nothing at all when the energy rounds to nothing.
 */
@Composable
fun EnergyCard(wh: Double, comparisonId: String?, modifier: Modifier = Modifier, onAnother: (() -> Unit)? = null) {
    val text = energyText(wh, LocalLanguage.current) ?: return
    Card(modifier.fillMaxWidth(), radius = 22.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.energy_generated, text), 22, Modifier.weight(1f), FontWeight.Bold)
            if (onAnother != null) PillButton(stringResource(Res.string.energy_another), onAnother, style = ButtonStyle.OUTLINE, height = 40.dp)
        }
        comparisonSentence(comparisonId, wh)?.let { Txt(it, 15, Modifier.padding(top = 6.dp)) }
    }
}

/**
 * The total of the history: the choice of the period and under it "Dit seizoen: 6,9 kWh · 60 workouts" with the comparison of that total. It opens on the
 * season. An empty period shows the latest one with workouts, by its name. Nothing when no workout has energy. The demo rower never counts.
 */
@Composable
fun EnergyTotalCard(entries: List<EnergyEntry>, nowMs: Long, utcOffsetMinutes: Int, modifier: Modifier = Modifier, initial: PeriodType = PeriodType.SEASON) {
    if (entries.none { it.wh != null && !it.demo }) return
    var type by remember { mutableStateOf(initial) }
    val options = listOf(PeriodType.WEEK, PeriodType.MONTH, PeriodType.SEASON, PeriodType.ALL)
    val labels = listOf(Res.string.energy_period_week, Res.string.energy_period_month, Res.string.energy_period_season, Res.string.energy_period_all).map { stringResource(it) }
    val total = remember(entries, type, nowMs, utcOffsetMinutes) { EnergyPeriods.total(entries, type, nowMs, utcOffsetMinutes) }
    Card(modifier.fillMaxWidth(), radius = 22.dp) {
        SegmentedControl(labels, options.indexOf(type), { type = options[it] }, weightByLength = true)
        if (total != null) {
            val amount = energyText(total.totalWh, LocalLanguage.current)
            Column(Modifier.padding(top = 12.dp)) {
                if (amount != null) Txt(stringResource(Res.string.energy_total_line, periodName(total), amount, workoutsText(total.workouts)), 17, weight = FontWeight.Bold)
                val id = remember(total) { EnergyComparisons.forPeriod(total.totalWh, total.id.key)?.id }
                comparisonSentence(id, total.totalWh)?.let { Txt(it, 15, Modifier.padding(top = 6.dp)) }
            }
        }
    }
}

/** The line under a workout in the history: "115 Wh · 4 koppen thee", or only "115 Wh"; null when there is no energy to show. */
@Composable
fun energyLine(wh: Double?, comparisonId: String?): String? {
    val text = energyText(wh, LocalLanguage.current) ?: return null
    val short = comparisonShort(comparisonId, wh ?: return text)
    return if (short == null) text else "$text · $short"
}
