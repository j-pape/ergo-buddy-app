package nl.ergobuddy.ui.tug

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.tug.TugRules
import nl.ergobuddy.core.tug.TugView
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

private val Won = Color(0xFF0E7C45)
private val Lost = Color(0xFF8A3B1E)

/** How long "Trek!" stays on the screen once the rope starts. */
private const val TREK_MS = 1_200L

/**
 * What stands between the rounds, large and readable from the seat: the result of the round the moment it is decided (who won, the score, the clock to the next
 * round and "Rust even uit"), the last three seconds as 3, 2, 1, then the eight seconds of "Neem de spanning op" as a step of their own, then "Trek!"; after the
 * last round the end result and no countdown. Drawn over the scene (the figures cheer or stand in the mud behind it).
 */
@Composable
internal fun TugBetween(view: TugView, ownTeam: Int, solo: Boolean, s: Float, modifier: Modifier = Modifier) {
    val state = view.state
    // high in the scene: the figures that cheer or stand in the mud stay in view below it
    Box(modifier.padding(top = (40 * s).dp), contentAlignment = Alignment.TopCenter) {
        when {
            state.pulling && view.warmLeftMs > 0 -> WarmCard(view, s)
            state.pulling && state.sinceMs - TugRules.WARM_MS in 0 until TREK_MS -> BigWord(stringResource(Res.string.tug_pull_now), s)
            !state.pulling -> ResultCard(view, ownTeam, solo, s)
        }
    }
}

private fun teamColour(team: Int) = if (team == 0) TugBlue else TugOrange

@Composable
private fun ResultCard(view: TugView, ownTeam: Int, solo: Boolean, s: Float) {
    val state = view.state
    val winner = if (view.advantage > 0) ownTeam else 1 - ownTeam
    val ownWon = winner == ownTeam
    val round = state.round + 1
    val title = when {
        state.over && solo -> stringResource(if (ownWon) Res.string.tug_final_you_won else Res.string.tug_final_app_won)
        state.over -> if (ownWon) stringResource(Res.string.tug_final_team_won) else stringResource(Res.string.tug_final_other_won, teamShort(winner))
        solo -> stringResource(if (ownWon) Res.string.tug_round_you_won else Res.string.tug_round_you_lost, round)
        ownWon -> stringResource(Res.string.tug_round_team_won, round)
        else -> stringResource(Res.string.tug_round_other_won, teamShort(winner), round)
    }
    val colour = if (solo) (if (ownWon) Won else Lost) else teamColour(winner)
    val left = ((state.leftMs + 999) / 1000).toInt()
    Column(
        Modifier.clip(RoundedCornerShape((24 * s).dp)).background(Color(0xF2FFFFFF)).border((5 * s).dp, colour, RoundedCornerShape((24 * s).dp))
            .padding(horizontal = (22 * s).dp, vertical = (8 * s).dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((2 * s).dp),
    ) {
        GameText(title, 28f, s, weight = FontWeight.Bold, color = colour)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((28 * s).dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GameText(stringResource(Res.string.tug_score, view.ownWins, view.otherWins), 64f, s, weight = FontWeight.Bold)
                if (!state.over) GameText(stringResource(Res.string.tug_rest), 16f, s, weight = FontWeight.Bold, color = Palette.mute)
            }
            if (!state.over) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GameText(stringResource(Res.string.tug_next_begins, round + 1), 14f, s, color = Palette.mute)
                if (left in 1..3) GameText(left.toString(), 64f, s, weight = FontWeight.Bold, color = Palette.high)
                else Ring(left, state.leftMs / TugRules.PAUSE_MS.toFloat(), colour, s)
            }
        }
    }
}

/** The eight seconds in which the rope does not move yet, as a step of their own. */
@Composable
private fun WarmCard(view: TugView, s: Float) {
    val left = ((view.warmLeftMs + 999) / 1000).toInt()
    Row(
        Modifier.clip(RoundedCornerShape((24 * s).dp)).background(Color(0xF2FFFFFF)).border((5 * s).dp, Palette.accent, RoundedCornerShape((24 * s).dp))
            .padding(horizontal = (24 * s).dp, vertical = (8 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((20 * s).dp),
    ) {
        Column {
            GameText(stringResource(Res.string.tug_warm_title), 28f, s, weight = FontWeight.Bold)
            GameText(stringResource(Res.string.tug_warm_note), 15f, s, color = Palette.mute)
        }
        Ring(left, view.warmLeftMs / TugRules.WARM_MS.toFloat(), Palette.accent, s)
    }
}

@Composable
private fun BigWord(text: String, s: Float) {
    Box(Modifier.clip(RoundedCornerShape((30 * s).dp)).background(Color(0xE6FFFFFF)).padding(horizontal = (40 * s).dp, vertical = (6 * s).dp)) {
        GameText(text, 84f, s, weight = FontWeight.Bold, color = Palette.high)
    }
}

/** A ring that runs out: [share] of it is left, with the whole seconds in the middle. */
@Composable
private fun Ring(seconds: Int, share: Float, colour: Color, s: Float) {
    Box(Modifier.size((72 * s).dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((72 * s).dp)) {
            val w = 9 * s * density
            val inset = w / 2
            drawArc(Palette.softIn, 0f, 360f, false, Offset(inset, inset), Size(size.width - w, size.height - w), style = Stroke(w))
            drawArc(colour, -90f, 360f * share.coerceIn(0f, 1f), false, Offset(inset, inset), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
        GameText(seconds.toString(), 36f, s, weight = FontWeight.Bold)
    }
}

@Composable
private fun teamShort(team: Int): String = stringResource(if (team == 0) Res.string.tug_name_blue else Res.string.tug_name_orange)
