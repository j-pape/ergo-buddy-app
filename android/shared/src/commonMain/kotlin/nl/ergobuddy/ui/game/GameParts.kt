package nl.ergobuddy.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.wk_btn_voice_off
import nl.ergobuddy.shared.resources.wk_btn_voice_on
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import nl.ergobuddy.ui.theme.Palette

/** A text of a game screen: [size] in design units times [s], never scaled by the font size of the system (the screen is read at a glance). */
@Composable
fun GameText(text: String, size: Float, s: Float, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal, color: Color = Palette.ink, maxLines: Int = 1) {
    nl.ergobuddy.ui.components.Txt(text, modifier = modifier, weight = weight, color = color, maxLines = maxLines, lineHeight = 1.05f, sizeSp = size * s)
}

/**
 * The round speaker button of a game, as on the workout screen and in Race: green with the sound waves while the coach speaks, red and crossed out when it is
 * silenced. The owner of the game switches the voice and silences the speaker at once; the label is the one of the workout screen.
 */
@Composable
fun GameVoiceButton(on: Boolean, s: Float, onToggle: () -> Unit) {
    val label = stringResource(if (on) Res.string.wk_btn_voice_on else Res.string.wk_btn_voice_off)
    Box(
        Modifier.size((34 * s).dp).clip(CircleShape).background(if (on) Palette.softIn else Palette.softHigh).clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // the speaker icon of the workout screen is drawn in design units: 34 of them are 18 dp here
        androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.theme.LocalDesignScale provides 0.53f * s) {
            nl.ergobuddy.ui.workout.PillIcon.Speaker(on, if (on) Palette.good else Palette.high)
        }
    }
}

/** The Stop button of a game: it only stops when it is held for two seconds, so that a rower with sweaty hands does not end the game by accident. */
@Composable
fun GameHoldButton(label: String, s: Float, onHold: () -> Unit, holdMs: Long = 2000L) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf(0f) }
    val shape = RoundedCornerShape((14 * s).dp)
    Box(
        Modifier.height((32 * s).dp).clip(shape).background(Palette.softHigh)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        val t0 = androidx.compose.runtime.withFrameMillis { it }
                        while (true) {
                            val now = androidx.compose.runtime.withFrameMillis { it }
                            progress = ((now - t0) / holdMs.toFloat()).coerceAtMost(1f)
                            if (progress >= 1f) { onHold(); break }
                        }
                    }
                    tryAwaitRelease()
                    job.cancel()
                    progress = 0f
                })
            }
            .semantics { contentDescription = label; onLongClick(label) { onHold(); true } }.padding(horizontal = (14 * s).dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color(0x44E8472B)))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            Box(Modifier.size((11 * s).dp).clip(RoundedCornerShape(2.dp)).background(Palette.high))
            GameText(label, 15f, s, weight = FontWeight.Bold, color = Palette.high)
        }
    }
}

/** The little signs of the game screens, drawn as shapes: a text character such as a triangle or a check mark can come out as a coloured emoji on a phone. */
enum class GameMark { UP, DOWN, LEFT, RIGHT, CHECK, HEART }

@Composable
fun GameMarkIcon(mark: GameMark, size: androidx.compose.ui.unit.Dp, color: Color = Palette.ink, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val p = androidx.compose.ui.graphics.Path()
        when (mark) {
            GameMark.UP -> { p.moveTo(w / 2, h * .12f); p.lineTo(w * .92f, h * .88f); p.lineTo(w * .08f, h * .88f); p.close(); drawPath(p, color) }
            GameMark.DOWN -> { p.moveTo(w / 2, h * .88f); p.lineTo(w * .92f, h * .12f); p.lineTo(w * .08f, h * .12f); p.close(); drawPath(p, color) }
            GameMark.LEFT -> { p.moveTo(w * .12f, h / 2); p.lineTo(w * .88f, h * .08f); p.lineTo(w * .88f, h * .92f); p.close(); drawPath(p, color) }
            GameMark.RIGHT -> { p.moveTo(w * .88f, h / 2); p.lineTo(w * .12f, h * .08f); p.lineTo(w * .12f, h * .92f); p.close(); drawPath(p, color) }
            GameMark.CHECK -> {
                val sw = w * .16f
                drawLine(color, androidx.compose.ui.geometry.Offset(w * .14f, h * .54f), androidx.compose.ui.geometry.Offset(w * .4f, h * .8f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(color, androidx.compose.ui.geometry.Offset(w * .4f, h * .8f), androidx.compose.ui.geometry.Offset(w * .88f, h * .2f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
            }
            GameMark.HEART -> {
                p.moveTo(w / 2, h * .9f)
                p.cubicTo(w * -.15f, h * .5f, w * .12f, h * .02f, w / 2, h * .3f)
                p.cubicTo(w * .88f, h * .02f, w * 1.15f, h * .5f, w / 2, h * .9f)
                p.close(); drawPath(p, color)
            }
        }
    }
}

/** A sign and a text next to each other; [markFirst] false puts the sign after the text. */
@Composable
fun GameMarked(mark: GameMark, text: String, size: Float, s: Float, color: Color = Palette.ink, markFirst: Boolean = true, weight: FontWeight = FontWeight.Bold) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((size * .3f * s).dp)) {
        if (markFirst) GameMarkIcon(mark, (size * .8f * s).dp, color)
        GameText(text, size, s, weight = weight, color = color)
        if (!markFirst) GameMarkIcon(mark, (size * .8f * s).dp, color)
    }
}

/**
 * The orientation of a game screen: landscape from the moment it opens, also on the result, and free again only when the screen is left (save, discard, back,
 * the group ended, the app closed). Playing is the only thing that keeps the screen on and immersive; on the result it is released but the phone stays turned.
 * A game that follows a game ("Nog een keer!") stays inside the same screen, so the phone does not turn in between.
 */
@Composable
fun GameOrientation(host: nl.ergobuddy.AppHost, playing: Boolean) {
    androidx.compose.runtime.LaunchedEffect(playing) {
        host.onWorkoutActive(playing)
        host.lockLandscape(true)
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { host.onWorkoutActive(false); host.lockLandscape(false) } }
}
