package nl.ergobuddy.ui.game.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.StartButtons
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.GameMark
import nl.ergobuddy.ui.game.GameMarkIcon
import nl.ergobuddy.ui.game.GameTile
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val Good = Color(0xFF0E7C45)

/**
 * The start page of a game of the frame (solo): the name and the picture, the rules of the game ([build] brings them), the own best and the buttons
 * "Start solo" and "Start groep". [extra] is for a choice that belongs to the game (a route).
 */
@Composable
fun SoloGamePage(
    def: SoloGameDef,
    build: GameBuild,
    best: GameOutcome?,
    landscape: Boolean,
    /** Starts the game; gets the selected choice of [GameBuild.options] (null for a game without). */
    onStart: (String?) -> Unit,
    onBack: () -> Unit,
    onGroup: (() -> Unit)? = null,
    groupLinked: Boolean = true,
    extra: (@Composable () -> Unit)? = null,
    /** The best game per choice; a game with choices shows the best of the selected one. */
    bestFor: ((String?) -> GameOutcome?)? = null,
) {
    var selected by remember { mutableStateOf(build.options.firstOrNull()?.id) }
    val shownBest = if (bestFor != null && selected != null) bestFor(selected) else best
    PageBody(bottom = { StartButtons({ onStart(selected) }, onGroup, groupLinked = groupLinked, landscape = landscape) }) {
        PageHeader(stringResource(def.title), stringResource(def.cardText), landscape, stringResource(Res.string.slingshot_back), onBack)
        extra?.invoke()
        if (build.options.isNotEmpty()) OptionChoice(build.options, selected, { selected = it })
        TwoPane(landscape, 1.2f, 1f, left = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GameTile(def.picture, 44.dp)
                        Txt(stringResource(Res.string.gframe_how_title), 17, weight = FontWeight.Bold)
                    }
                    build.intro()
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted(if (shownBest != null) stringResource(Res.string.gframe_best_line, def.formatScore(shownBest.score)) else stringResource(Res.string.gframe_best_none), size = 14)
                    build.side?.invoke(shownBest)
                }
            }
        })
        nl.ergobuddy.ui.components.GroupLockHint(onGroup, groupLinked, landscape)
    }
}

/** The end of a game of the frame, solo: the score, how it went against the previous game and the own best, what the game itself shows, and the buttons. */
@Composable
fun SoloGameResultScreen(
    def: SoloGameDef,
    result: FrameResult,
    build: GameBuild,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    onAgain: (() -> Unit)? = null,
    /** What a group adds to the right column under what the game shows (the standing). */
    after: (@Composable () -> Unit)? = null,
) {
    val o = result.outcome
    BoxWithConstraints(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(def.tint, Color(0xFFFFF1DE))))) {
        val wide = maxWidth > 560.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(stringResource(if (o.complete) Res.string.gframe_done_title else Res.string.gframe_stopped_title), 24, weight = FontWeight.Bold)
            val left: @Composable () -> Unit = {
                ScoreBlock(def, result)
                if (o.complete) {
                    result.previous?.let { Compare(stringResource(Res.string.gframe_vs_previous), def, o, it) }
                    result.best?.let { Compare(stringResource(Res.string.gframe_vs_best), def, o, it) }
                }
            }
            val right: @Composable () -> Unit = { build.resultExtra(ResultInfo(o, result)); after?.invoke() }
            if (wide) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) { left() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { right() }
            } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { left(); right() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onAgain != null) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1.7f), ButtonStyle.PRIMARY, height = 48.dp)
                PillButton(stringResource(Res.string.gframe_save), onSave, Modifier.weight(1f), if (onAgain != null) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY, height = if (onAgain != null) 48.dp else 40.dp)
                PillButton(stringResource(Res.string.gframe_discard), onDiscard, Modifier.weight(1f), ButtonStyle.OUTLINE, height = if (onAgain != null) 48.dp else 40.dp)
            }
        }
    }
}

@Composable
private fun ScoreBlock(def: SoloGameDef, r: FrameResult) {
    Muted(stringResource(Res.string.gframe_score), size = 13)
    Txt(def.formatScore(r.outcome.score), 44, weight = FontWeight.Bold)
    if (r.newRecord) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GameMarkIcon(GameMark.UP, 18.dp, Good)
        Txt(stringResource(Res.string.gframe_new_record), 20, weight = FontWeight.Bold, color = Good)
    }
    if (!r.outcome.complete) Muted(stringResource(Res.string.gframe_stopped_note), size = 12)
}

@Composable
private fun Compare(title: String, def: SoloGameDef, now: GameOutcome, other: GameOutcome) {
    Muted(title, size = 13)
    val diff = now.score - other.score
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(def.formatScore(other.score), 20, Modifier.weight(1f), FontWeight.Bold)
        Txt(
            stringResource(if (diff >= 0) Res.string.gframe_diff_up else Res.string.gframe_diff_down, thousands(abs(diff))), 15,
            Modifier.width(92.dp).padding(start = 10.dp), FontWeight.Bold, if (diff >= 0) Good else Palette.high,
        )
    }
}

/** The choices of a game (for Schatduiken the route): cards side by side, the selected one framed. */
@Composable
private fun OptionChoice(options: List<GameOption>, selected: String?, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Muted(stringResource(Res.string.gframe_choose_option), size = 12)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (o in options) {
                val on = o.id == selected
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier.weight(1f).clip(shape).background(Color.White).border(if (on) 3.dp else 1.dp, if (on) Palette.accent else Color(0x33000000), shape)
                        .clickable { onSelect(o.id) }.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Txt(stringResource(o.title), 16, weight = FontWeight.Bold)
                    Muted(stringResource(o.subtitle), size = 12)
                }
            }
        }
    }
}
