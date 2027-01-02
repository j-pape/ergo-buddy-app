package nl.ergobuddy.ui.bingo

import nl.ergobuddy.ui.components.counted
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.bingo.BingoAttempt
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val Good = Color(0xFF0E7C45)

/** The end of a game of Bingo, solo: the points, the bingos and the longest row, against the previous attempt and the own best. */
@Composable
fun BingoResultScreen(result: BingoResultUi, onSave: () -> Unit, onDiscard: () -> Unit, modifier: Modifier = Modifier, onAgain: (() -> Unit)? = null) {
    val a = result.attempt
    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFFFFF0DC))) {
        val wide = maxWidth > 560.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(if (a.complete) stringResource(Res.string.bingo_done_solo, a.rounds.size) else counted(a.rounds.size, Res.string.bingo_stopped_title_one, Res.string.bingo_stopped_title, a.rounds.size), 24, weight = FontWeight.Bold)
            if (wide) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { Left(result) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { Right(result) }
            } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { Left(result); Right(result) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onAgain != null) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1.7f), ButtonStyle.PRIMARY, height = 48.dp)
                PillButton(stringResource(Res.string.bingo_save), onSave, Modifier.weight(1f), if (onAgain != null) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY, height = if (onAgain != null) 48.dp else 40.dp)
                PillButton(stringResource(Res.string.bingo_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = if (onAgain != null) 48.dp else 40.dp)
            }
        }
    }
}

@Composable
private fun Left(r: BingoResultUi) {
    val a = r.attempt
    Muted(stringResource(Res.string.bingo_points_total_caps), size = 13)
    Txt(a.points.toString(), 56, weight = FontWeight.Bold)
    if (r.newRecord) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        nl.ergobuddy.ui.game.GameMarkIcon(nl.ergobuddy.ui.game.GameMark.UP, 18.dp, Good)
        Txt(stringResource(Res.string.bingo_new_record), 22, weight = FontWeight.Bold, color = Good)
    }
    if (a.interrupted) Muted(stringResource(Res.string.bingo_interrupted_note), size = 12)
    if (!a.complete) Muted(stringResource(Res.string.bingo_stopped_note), size = 12)
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column { Muted(stringResource(Res.string.bingo_hits_caps), size = 12); Txt(a.hits.toString(), 28, weight = FontWeight.Bold) }
        Column { Muted(stringResource(Res.string.bingo_best_streak_caps), size = 12); Txt((a.rounds.maxOfOrNull { it.streakBest } ?: 0).toString(), 28, weight = FontWeight.Bold) }
    }
}

@Composable
private fun Right(r: BingoResultUi) {
    val a = r.attempt
    if (!a.complete) return
    r.previous?.let { Compare(stringResource(Res.string.bingo_vs_previous), a, it) }
    r.best?.let { Compare(stringResource(Res.string.bingo_vs_best), a, it) }
}

@Composable
private fun Compare(title: String, a: BingoAttempt, other: BingoAttempt) {
    Muted(title, size = 13)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(stringResource(Res.string.bingo_points_total_caps).lowercase().replaceFirstChar { it.uppercase() }, 17, Modifier.weight(1f), FontWeight.Bold)
        Txt(a.points.toString(), 20, weight = FontWeight.Bold)
        val diff = a.points - other.points
        Txt((if (diff >= 0) "+" else "−") + abs(diff), 15, Modifier.width(60.dp).padding(start = 10.dp), FontWeight.Bold, if (diff >= 0) Good else Palette.high)
    }
}
