package nl.ergobuddy.ui.tug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.tug.SoloTugTeams
import nl.ergobuddy.core.tug.TugLead
import nl.ergobuddy.core.tug.TugLevel
import nl.ergobuddy.core.tug.TugRules
import nl.ergobuddy.core.tug.TugRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.SceneInput
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

val TugBlue = Color(0xFF2A6CF0)
val TugOrange = Color(0xFFFF7A29)

/** The level alone against the app, as picked on the start page; it stays for the next match. */
internal object TugChoice {
    var level by mutableStateOf(TugLevel.NORMAL)
}

/** Who stands where: the figures of the scene, own team first. */
internal fun interface TugFigures {
    fun rowers(input: SceneInput, run: TugRun): List<TugRowerUi>
}

/** Alone: one figure for the rower and one for the app. */
private val SoloFigures = TugFigures { input, run ->
    val effort = input.effort()
    listOf(
        TugRowerUi("you", "JIJ", 0, true, run.view.ownEffort, effort.strokes, input.ui.spm ?: 0, false),
        TugRowerUi("app", "APP", 1, false, TugChoice.level.percent, 0, 24, false),
    )
}

val TugBuild = GameBuild(
    create = { TugRun(SoloTugTeams { TugChoice.level }) },
    intro = { TugIntro() },
    scene = { TugScreenScene(it, ownTeam = 0, figures = SoloFigures, solo = true) },
)

@Composable
private fun TugIntro() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt(stringResource(Res.string.tug_intro), 15)
        Muted(stringResource(Res.string.tug_solo), size = 12)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (level in TugLevel.entries) {
                val name = stringResource(when (level) { TugLevel.EASY -> Res.string.tug_easy; TugLevel.NORMAL -> Res.string.tug_normal; TugLevel.HARD -> Res.string.tug_hard })
                PillButton(name, { TugChoice.level = level }, Modifier.weight(1f), if (level == TugChoice.level) ButtonStyle.PRIMARY else ButtonStyle.OUTLINE, height = 40.dp)
            }
        }
        Muted(stringResource(Res.string.tug_level_note, TugChoice.level.percent), size = 13)
    }
}

@Composable
internal fun teamName(team: Int): String = stringResource(if (team == 0) Res.string.tug_team_blue else Res.string.tug_team_orange)

/** The scene of a match with its texts: round and time, who is ahead, the rounds, and between two rounds who won. */
@Composable
internal fun TugScreenScene(input: SceneInput, ownTeam: Int, figures: TugFigures, solo: Boolean) {
    val run = input.run as TugRun
    var frame by remember { mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) androidx.compose.runtime.withFrameNanos { frame = it } }
    frame.let { }
    val view = run.view
    val state = view.state
    val s = input.s
    val leftColour = if (ownTeam == 0) TugBlue else TugOrange
    val rightColour = if (ownTeam == 0) TugOrange else TugBlue
    val lead = when (view.word) {
        TugLead.Word.LEVEL -> 0
        TugLead.Word.AHEAD, TugLead.Word.ALMOST_WIN -> -1
        TugLead.Word.BEHIND, TugLead.Word.ALMOST_LOSE -> 1
    }
    val round = when {
        input.ui.phase != nl.ergobuddy.ui.game.frame.FramePhase.PLAYING -> TugRound.COUNTDOWN
        state.pulling -> TugRound.PULLING
        view.advantage > 0 -> TugRound.WON_LEFT
        else -> TugRound.WON_RIGHT
    }
    Box(Modifier.fillMaxSize()) {
        TugScene(
            TugSceneUi(
                figures.rowers(input, run), -view.advantage.toFloat(), round, state.sinceMs, leftColour, rightColour, lead,
                stringResource(if (ownTeam == 0) Res.string.tug_blue_wins else Res.string.tug_orange_wins),
                stringResource(if (ownTeam == 0) Res.string.tug_orange_wins else Res.string.tug_blue_wins),
            ),
            nowMs = { input.now() ?: 0L }, modifier = Modifier.fillMaxSize(), reducedMotion = input.reduced,
        )
        Box(Modifier.fillMaxSize().padding(input.insets)) {
            if (round != TugRound.COUNTDOWN) {
                Column(Modifier.align(Alignment.TopStart).padding(start = (14 * s).dp, top = (6 * s).dp)) {
                    GameText(stringResource(Res.string.tug_round_of, state.round + 1, TugRules.MAX_ROUNDS), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
                    val left = ((state.leftMs + 999) / 1000).toInt()
                    if (state.pulling) GameText("${left / 60}:${(left % 60).toString().padStart(2, '0')}", 36f, s, weight = FontWeight.Bold)
                }
                Column(Modifier.align(Alignment.TopEnd).padding(end = (14 * s).dp, top = (10 * s).dp), horizontalAlignment = Alignment.End) {
                    GameText(stringResource(Res.string.tug_rounds), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
                    GameText(stringResource(Res.string.tug_score, view.ownWins, view.otherWins), 28f, s, weight = FontWeight.Bold)
                }
                // between the rounds and in the first seconds of one the card takes the middle; the words on the top are for the rope itself
                TugBetween(view, ownTeam, solo, s, Modifier.align(Alignment.TopCenter).fillMaxWidth())
                if (state.pulling && view.warmLeftMs == 0L) Column(Modifier.align(Alignment.TopCenter).padding(top = (8 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val words = when {
                        !state.pulling -> {
                            val winner = if (view.advantage > 0) ownTeam else 1 - ownTeam
                            val name = if (solo && winner != ownTeam) stringResource(Res.string.tug_app_team) else if (solo) "JIJ" else teamName(winner)
                            if (state.over) stringResource(Res.string.tug_match_won, name, maxOf(view.ownWins, view.otherWins), minOf(view.ownWins, view.otherWins))
                            else stringResource(Res.string.tug_round_won, state.round + 1, name)
                        }
                        view.warmLeftMs > 0 -> stringResource(Res.string.tug_warm, ((view.warmLeftMs + 999) / 1000).toInt())
                        view.word == TugLead.Word.ALMOST_WIN || view.word == TugLead.Word.ALMOST_LOSE -> stringResource(Res.string.tug_almost)
                        view.word == TugLead.Word.AHEAD -> "◀ " + stringResource(if (solo) Res.string.tug_you_ahead else Res.string.tug_lead_ahead)
                        view.word == TugLead.Word.BEHIND -> "▶ " + stringResource(if (solo) Res.string.tug_you_behind else Res.string.tug_lead_behind)
                        else -> "= " + stringResource(Res.string.tug_level)
                    }
                    val border = when (lead) { -1 -> leftColour; 1 -> rightColour; else -> Palette.accent }
                    Box(Modifier.clip(CircleShape).background(Color.White).border((3 * s).dp, border, CircleShape).padding(horizontal = (18 * s).dp, vertical = (4 * s).dp)) {
                        GameText(words, 22f, s, weight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
