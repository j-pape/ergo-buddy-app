package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.counted
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.powerLabel
import nl.ergobuddy.core.present.powerRangeLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.PelotonFrame
import nl.ergobuddy.core.group.RestRow
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.LocalDesignScale
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.theme.du
import nl.ergobuddy.ui.workout.Card
import org.jetbrains.compose.resources.stringResource

/** The card's inner width in the design units of the workout screen. */
private const val INNER = 560f
private const val LIST_TOP = 56f
private const val LIST_HEIGHT = 256f

/** A text of the workout screen's design size, whatever the font setting (that screen does not grow with it either). */
@Composable
private fun sized(value: Float): Int = (value * LocalDesignScale.current / LocalDensity.current.fontScale).toInt()

/**
 * The rest: the standing over the whole workout in place of the gauge, with the light rest target as a thin bar underneath.
 * A large group shows the first three, you and your neighbours; a tap shows everybody.
 */
@Composable
fun RestStanding(frame: PelotonFrame, powerW: Double?, target: Target.Power?) {
    var all by remember { mutableStateOf(false) }
    val shortened = frame.restRows.any { it is RestRow.Others }
    val people = frame.restRows.count { it is RestRow.Person }
    Card(24f, 152f, 600f, 376f) {
        Box(Modifier.fillMaxSize().padding(du(20f), du(12f))) {
            Txt(stringResource(Res.string.grp_standing_after, frame.standingAfterBlock ?: 0), sized(22f), weight = FontWeight.Bold, maxLines = 1)
            if (shortened) {
                Box(Modifier.align(Alignment.TopEnd).clip(CircleShape).background(Palette.ink).clickable { all = true }.padding(du(16f), du(7f))) {
                    Txt(stringResource(Res.string.grp_show_all, frame.everyone.size), sized(16f), weight = FontWeight.Bold, color = Color.White, maxLines = 1)
                }
            } else Txt(stringResource(Res.string.grp_standing_unit), sized(14f), Modifier.align(Alignment.TopEnd).padding(top = du(5f)), color = Palette.mute, maxLines = 1)

            // more than six without leaving anyone out: two columns
            val columns = if (!shortened && people > 6) 2 else 1
            val rows = if (columns == 2) frame.restRows.chunked((frame.restRows.size + 1) / 2) else listOf(frame.restRows)
            val height = minOf(42f, LIST_HEIGHT / rows.maxOf { it.size })
            Row(Modifier.offset(y = du(LIST_TOP - 12f)), horizontalArrangement = Arrangement.spacedBy(du(8f))) {
                for (column in rows) {
                    val width = (INNER - 8f * (columns - 1)) / columns
                    Column(Modifier.width(du(width))) {
                        for (row in column) StandingRow(row, height, detail = columns == 1)
                    }
                }
            }
            RestBar(powerW, target, Modifier.align(Alignment.BottomStart))
        }
    }
    if (all) nl.ergobuddy.ui.settings.ModalCard({ all = false }) {
        Column(Modifier.fillMaxWidth()) {
            Txt(stringResource(Res.string.grp_standing_after, frame.standingAfterBlock ?: 0), 20, weight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            for (row in frame.everyone) StandingRow(row, 58f, detail = false)
        }
    }
}

@Composable
private fun StandingRow(row: RestRow, height: Float, detail: Boolean) {
    when (row) {
        is RestRow.Others -> Box(Modifier.fillMaxWidth().height(du(height)), contentAlignment = Alignment.Center) {
            Txt(counted(row.count, Res.string.grp_others_one, Res.string.grp_others, row.count), sized(14f), color = Palette.mute, weight = FontWeight.Bold, maxLines = 1)
        }
        is RestRow.Person -> {
            val shape = RoundedCornerShape(du(14f))
            val ink = if (row.you) Color.White else Palette.ink
            val base = Modifier.fillMaxWidth().height(du(height)).padding(vertical = du(2f)).clip(shape).background(if (row.you) Palette.ink else Palette.bg)
            Row(
                (if (row.you) base.border(du(3f), Palette.accent, shape) else base).padding(horizontal = du(12f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(row.rank?.toString() ?: "–", sized(19f), Modifier.width(du(32f)), weight = FontWeight.Bold, color = ink, maxLines = 1)
                val dot = minOf(30f, height - 8f)
                if (row.you) {
                    Box(Modifier.size(du(dot)).border(du(3f), Palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                        Txt(stringResource(Res.string.grp_dot_you), sized(dot * 0.34f), weight = FontWeight.Bold, color = ink, maxLines = 1)
                    }
                } else MemberDot(row.letters, row.colorIndex.takeIf { it >= 0 }, du(dot), sized(dot * 0.42f))
                Txt(
                    if (row.you) stringResource(Res.string.grp_you_short) else row.name, sized(19f), Modifier.weight(1f).padding(start = du(10f)),
                    weight = FontWeight.Bold, color = ink, maxLines = 1,
                )
                val before = row.previousRank
                val now = row.rank
                if (before != null && now != null) {
                    // an arrow and words or numbers: never a colour alone
                    val markColor = if (row.you) Color.White else if (now < before) Palette.good else Palette.high
                    androidx.compose.foundation.layout.Row(Modifier.padding(end = du(12f)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(du(4f))) {
                        nl.ergobuddy.ui.game.GameMarkIcon(if (now < before) nl.ergobuddy.ui.game.GameMark.UP else nl.ergobuddy.ui.game.GameMark.DOWN, du(14f), markColor)
                        if (detail) Txt(stringResource(Res.string.grp_moved, before, now), sized(16f), weight = FontWeight.Bold, color = markColor, maxLines = 1)
                    }
                }
                Txt("${row.percent}%", sized(19f), weight = FontWeight.Bold, color = ink, maxLines = 1)
            }
        }
    }
}

/** The own effort against the light target of the rest: no words of praise or blame. */
@Composable
private fun RestBar(powerW: Double?, target: Target.Power?, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().height(du(44f)).clip(RoundedCornerShape(du(16f))).background(Palette.neutralArc).padding(horizontal = du(16f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(du(14f)),
    ) {
        val display = LocalPowerDisplay.current.display
        // the bar is drawn in watts either way; only the numbers are read in the chosen unit
        val shown = powerW?.let { powerLabel(it, display) } ?: "–"
        Txt(stringResource(Res.string.grp_rest_power, shown), sized(17f), weight = FontWeight.Bold, color = Palette.mute, maxLines = 1)
        if (target != null) {
            // the bar runs from nothing to twice the middle of the target, which puts the target in the middle
            val full = (target.minW + target.maxW).toFloat()
            androidx.compose.foundation.Canvas(Modifier.weight(1f).height(du(20f))) {
                val y = size.height / 2
                fun x(watts: Float) = (watts / full).coerceIn(0f, 1f) * size.width
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), size.height * .5f)
                drawLine(Palette.fieldBorder, androidx.compose.ui.geometry.Offset(x(target.minW.toFloat()), y), androidx.compose.ui.geometry.Offset(x(target.maxW.toFloat()), y), size.height * .7f)
                powerW?.let { drawCircle(Palette.ink, size.height * .42f, androidx.compose.ui.geometry.Offset(x(it.toFloat()), y)) }
            }
            Txt(stringResource(Res.string.grp_rest_target, powerRangeLabel(target.minW, target.maxW, display)), sized(15f), color = Palette.mute, maxLines = 1)
        }
    }
}
