package nl.ergobuddy.ui.climb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.climb.ClimbModel
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.ui.components.LocalLanguage
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameMark
import nl.ergobuddy.ui.game.GameMarkIcon
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.FrameEffortLabel
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.SceneInput
import nl.ergobuddy.ui.game.frame.thousands
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

private val Mute = Color(0xFF5F5A7E)

/** From this many characters on, an English message of Bergop is set smaller. */
private const val LONG_MESSAGE = 50

/**
 * The scene of Bergop: the climb (canvas, every frame) and the figures on top of it (height, next top, the tops that were climbed, time, effort, the message).
 * [others] are the rocks of the others of a group, filled by the group screen; solo it is null.
 */
@Composable
fun ClimbScene(input: SceneInput, others: ClimbPainter.OtherRocks? = null) {
    val run = input.run as ClimbRun
    val measurer = rememberTextMeasurer()
    val font = LocalFont.current
    val density = LocalDensity.current.density
    val you = stringResource(Res.string.race_you)
    val painter = remember(measurer, font, density, you) { ClimbPainter(measurer, font, density, you) }
    val playing = input.ui.phase == FramePhase.PLAYING
    // a tick per frame: reading it in the draw block redraws the canvas, not the screen
    var frameNs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing) { while (playing) androidx.compose.runtime.withFrameNanos { frameNs = it } }
    val s = input.s
    val ld = LayoutDirection.Ltr
    val left = input.insets.calculateLeftPadding(ld); val top = input.insets.calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            frameNs.let { }
            if (playing) run.advanceTo(input.elapsedMs())
            painter.paint(this, run, s * density, left.toPx(), top.toPx(), others)
        }
        Hud(run, input, s, left, top)
    }
}

@Composable
private fun At(x: Float, y: Float, s: Float, left: androidx.compose.ui.unit.Dp, top: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    Box(Modifier.offset(left + (x * s).dp, top + (y * s).dp)) { content() }
}

@Composable
private fun Hud(run: ClimbRun, input: SceneInput, s: Float, left: androidx.compose.ui.unit.Dp, top: androidx.compose.ui.unit.Dp) {
    val h = run.height.toInt()
    val tops = ClimbModel.shownTops(LocalLanguage.current)
    val next = tops.getOrNull(run.topsReached)
    // the distance to go is to where the top counts, which is not always the height it is shown with
    val nextAt = ClimbModel.TOPS.getOrNull(run.topsReached)?.metres ?: 0
    At(16f, 6f, s, left, top) {
        Column {
            GameText(stringResource(Res.string.climb_height), 12f, s, weight = FontWeight.Bold, color = Mute)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(thousands(h), 52f, s, weight = FontWeight.Bold)
                GameText("m", 22f, s, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = (7 * s).dp))
            }
            GameText(if (next != null) stringResource(Res.string.climb_next, thousands(nextAt - h), next.name) else stringResource(Res.string.climb_summit), 16f, s, weight = FontWeight.Medium, color = Mute)
        }
    }
    // the tops that were climbed, the last three
    val shown = run.topsReached.coerceAtMost(3)
    At(16f, 100f, s, left, top) {
        Column(
            Modifier.shadow((3 * s).dp, RoundedCornerShape((14 * s).dp)).clip(RoundedCornerShape((14 * s).dp)).background(Color.White).padding(horizontal = (10 * s).dp, vertical = (8 * s).dp),
            verticalArrangement = Arrangement.spacedBy((2 * s).dp),
        ) {
            GameText(stringResource(Res.string.climb_climbed), 11f, s, weight = FontWeight.Bold, color = Mute)
            if (shown == 0) GameText(stringResource(Res.string.climb_climbed_none), 14f, s, color = Mute)
            for (i in run.topsReached - shown until run.topsReached) {
                Row(Modifier.size((172 * s).dp, (19 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    GameMarkIcon(GameMark.CHECK, (12 * s).dp, Color(0xFF0E7C45))
                    GameText(tops[i].name, 14f, s, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    GameText(thousands(tops[i].metres), 13f, s, color = Mute)
                }
            }
        }
    }
    // the effort, small under the time left (which the frame draws top right: 52 units of digits and "NOG" above them)
    At(330f, 80f, s, left, top) {
        Box(Modifier.size((250 * s).dp, (20 * s).dp), contentAlignment = Alignment.CenterEnd) { FrameEffortLabel(input.ui.effort.percent, input.ui.effort.estimatedFtp, 14f, s) }
    }
    // the message: a top reached, or too calm
    val msg: Pair<String, Boolean>? = when {
        run.flash > 0 && run.flashTop >= 0 -> stringResource(Res.string.climb_top_reached, tops[run.flashTop].name, thousands(tops[run.flashTop].metres)) to true
        run.rollingBack -> (if (run.topsReached > 0) stringResource(Res.string.climb_too_calm, tops[run.topsReached - 1].name) else stringResource(Res.string.climb_too_calm_none)) to false
        else -> null
    }
    // the English sentences with a long name ("Roseberry Topping") do not fit the bar: a wider one, and smaller letters for the longest
    val english = LocalLanguage.current == Language.ENGLISH
    if (msg != null && input.ui.phase == FramePhase.PLAYING) At(if (english) 12f else 40f, 318f, s, left, top) {
        Box(
            Modifier.size(((if (english) 574 else 520) * s).dp, (34 * s).dp).clip(RoundedCornerShape((17 * s).dp)).background(if (msg.second) Color(0xFFFFF0C7) else Color(0xE6FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            val size = when {
                english && msg.first.length > LONG_MESSAGE -> 15f
                msg.second -> 19f
                else -> 17f
            }
            GameText(msg.first, size, s, weight = FontWeight.Bold, color = if (msg.second) Color(0xFF7A5A00) else Palette.ink)
        }
    }
}
