package nl.ergobuddy.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

private val months = listOf(
    Res.string.month_1, Res.string.month_2, Res.string.month_3, Res.string.month_4, Res.string.month_5, Res.string.month_6, Res.string.month_7, Res.string.month_8,
    Res.string.month_9, Res.string.month_10, Res.string.month_11, Res.string.month_12,
)

/** A small month calendar; only days in [range] can be picked. Picking a day closes it. */
@Composable
internal fun DatePickDialog(title: String, selected: Long, range: LongRange, landscape: Boolean, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    var month by remember { mutableStateOf(civil(selected.coerceIn(range.first, range.last)).let { it.year to it.month }) }
    val (year, m) = month
    val first = daysFromCivil(year, m, 1)
    val next = if (m == 12) daysFromCivil(year + 1, 1, 1) else daysFromCivil(year, m + 1, 1)
    val lead = civil(first).weekday - 1
    val cellHeight = if (landscape) 32.dp else 40.dp
    // the card scrolls by itself when the phone is too low for it (landscape)
    ModalCard(onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(if (landscape) 2.dp else 6.dp)) {
            Txt(title, 16, weight = FontWeight.Bold)
            Row(Fill, verticalAlignment = Alignment.CenterVertically) {
                val arrow = Modifier.height(cellHeight)
                Box(arrow.clip(CircleShape).clickable(enabled = first > range.first) { month = if (m == 1) year - 1 to 12 else year to m - 1 }.weight(1f), contentAlignment = Alignment.CenterStart) {
                    GlyphIcon(Glyph.CHEVRON_LEFT, 20.dp, if (first > range.first) Palette.ink else Palette.tlTodo)
                }
                Txt("${stringResource(months[m - 1])} $year", 15, Modifier.weight(4f), FontWeight.Bold, align = TextAlign.Center)
                Box(arrow.clip(CircleShape).clickable(enabled = next <= range.last) { month = if (m == 12) year + 1 to 1 else year to m + 1 }.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    GlyphIcon(Glyph.CHEVRON_RIGHT, 20.dp, if (next <= range.last) Palette.ink else Palette.tlTodo)
                }
            }
            Row(Fill) { for (d in 1..7) Muted(weekdayShort(d), Modifier.weight(1f), 12, TextAlign.Center) }
            val cells = lead + (next - first).toInt()
            for (row in 0 until (cells + 6) / 7) {
                Row(Fill) {
                    for (col in 0 until 7) {
                        val index = row * 7 + col - lead
                        val date = first + index
                        Box(Modifier.weight(1f).height(cellHeight), contentAlignment = Alignment.Center) {
                            if (index >= 0 && date < next) {
                                val on = date == selected
                                val possible = date in range
                                Box(
                                    Modifier.fillMaxWidth().height(cellHeight).clip(RoundedCornerShape(12.dp)).background(if (on) Palette.dark else Color.Transparent)
                                        .clickable(enabled = possible) { onPick(date) },
                                    contentAlignment = Alignment.Center,
                                ) { Txt("${index + 1}", 14, color = if (on) Color.White else if (possible) Palette.ink else Palette.tlDone, maxLines = 1) }
                            }
                        }
                    }
                }
            }
            Row(Fill, horizontalArrangement = Arrangement.End) { PillButton(stringResource(Res.string.cancel), onDismiss, style = ButtonStyle.OUTLINE, height = 40.dp) }
        }
    }
}
