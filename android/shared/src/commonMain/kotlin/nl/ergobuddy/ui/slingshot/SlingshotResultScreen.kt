package nl.ergobuddy.ui.slingshot

import nl.ergobuddy.ui.components.counted
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotConfig
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val Good = Color(0xFF0E7C45)
private val Bar = Color(0xFFFF9A4A)
private val BarBest = Color(0xFFFFC84A)

/** The end of a game, solo: the total, the ten shots, and how it went against the previous attempt and the own best. */
@Composable
fun SlingshotResultScreen(result: SlingshotResultUi, onSave: () -> Unit, onDiscard: () -> Unit, modifier: Modifier = Modifier, onAgain: (() -> Unit)? = null) {
    val a = result.attempt
    BoxWithConstraints(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE5F0FF), Color(0xFFFFF1DE))))) {
        val wide = maxWidth > 560.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(
                if (a.complete) stringResource(Res.string.slingshot_done_solo, a.rounds.size) else counted(a.rounds.size, Res.string.slingshot_stopped_title_one, Res.string.slingshot_stopped_title, a.rounds.size), 24, weight = FontWeight.Bold,
            )
            if (wide) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) { Left(result) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { Right(result) }
            } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { Left(result); Right(result) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onAgain != null) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1.7f), ButtonStyle.PRIMARY, height = 48.dp)
                PillButton(stringResource(Res.string.slingshot_save), onSave, Modifier.weight(1f), if (onAgain != null) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY, height = if (onAgain != null) 48.dp else 40.dp)
                PillButton(stringResource(Res.string.slingshot_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = if (onAgain != null) 48.dp else 40.dp)
            }
        }
    }
}

@Composable
private fun Left(r: SlingshotResultUi) {
    val a = r.attempt
    Muted(stringResource(Res.string.slingshot_total_caps), size = 13)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(metresText(a.metres), 48, weight = FontWeight.Bold)
        Txt(stringResource(Res.string.slingshot_metre_unit), 24, Modifier.padding(bottom = 8.dp), FontWeight.Bold)
    }
    if (r.newRecord) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        nl.ergobuddy.ui.game.GameMarkIcon(nl.ergobuddy.ui.game.GameMark.UP, 18.dp, Good)
        Txt(stringResource(Res.string.slingshot_new_record), 22, weight = FontWeight.Bold, color = Good)
    }
    if (a.interrupted) Muted(stringResource(Res.string.slingshot_interrupted_note), size = 12)
    if (!a.complete) Muted(stringResource(Res.string.slingshot_stopped_note), size = 12)
    if (a.rounds.isNotEmpty()) {
        Muted(stringResource(Res.string.slingshot_your_shots, a.rounds.size), Modifier.padding(top = 2.dp), size = 13)
        val max = a.rounds.maxOf { it.metres }.coerceAtLeast(1)
        val furthest = a.rounds.maxByOrNull { it.metres }!!
        Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            for (round in a.rounds) Box(
                Modifier.weight(1f).height((38 * (round.metres.toFloat() / max)).coerceAtLeast(6f).dp).clip(RoundedCornerShape(6.dp))
                    .background(if (round === furthest) BarBest else Bar).border(2.dp, Palette.ink, RoundedCornerShape(6.dp)),
            )
        }
        Muted(stringResource(Res.string.slingshot_furthest_note, furthest.metres.toString(), furthest.round), size = 12)
    }
}

@Composable
private fun Right(r: SlingshotResultUi) {
    val a = r.attempt
    if (!a.complete) return
    r.previous?.let { Compare(stringResource(Res.string.slingshot_vs_previous), a, it) }
    r.best?.let { Compare(stringResource(Res.string.slingshot_vs_best), a, it) }
}

@Composable
private fun Compare(title: String, a: SlingshotAttempt, other: SlingshotAttempt) {
    Muted(title, size = 13)
    CompareRow(stringResource(Res.string.slingshot_total_row), metresText(a.metres), a.metres - other.metres, "")
    val far = a.rounds.maxOf { it.metres }; val otherFar = other.rounds.maxOf { it.metres }
    CompareRow(stringResource(Res.string.slingshot_furthest_row), "$far ${stringResource(Res.string.slingshot_metre_unit)}", far - otherFar, "")
}

@Composable
private fun CompareRow(label: String, value: String, diff: Int, unitNote: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, 17, Modifier.weight(1f), FontWeight.Bold)
        Txt(value + unitNote, 20, weight = FontWeight.Bold)
        Txt((if (diff >= 0) "+" else "−") + abs(diff) + " " + stringResource(Res.string.slingshot_metre_unit), 15, Modifier.width(76.dp).padding(start = 10.dp), FontWeight.Bold, if (diff >= 0) Good else Palette.high)
    }
}
