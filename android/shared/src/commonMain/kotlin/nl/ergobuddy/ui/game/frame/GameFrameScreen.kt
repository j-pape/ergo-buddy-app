package nl.ergobuddy.ui.game.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameHoldButton
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.GameVoiceButton
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

private val Mute = Color(0xFF5F5A7E)

/** The width of the design, in units, that the scene fills (full bleed) and where the column of the three tiles starts and how wide it is. */
object FrameLayout {
    const val WIDTH = 822f
    const val HEIGHT = 369f
    const val SCENE_W = 590f
    const val COLUMN_X = 598f
    const val COLUMN_W = 216f
}

/**
 * The screen of a game of the frame from the countdown to the end: the scene of the game (full bleed on the left), and on the right what every game shows
 * the same: the voice button and the Stop button held for two seconds, SPM, heart rate with its zones, and the split with the watts.
 */
@Composable
fun GameFrameScreen(
    ui: FrameUi,
    run: GameRun,
    scene: @Composable (SceneInput) -> Unit,
    now: () -> Long?,
    startMs: () -> Long?,
    effort: () -> nl.ergobuddy.core.game.Effort,
    onStop: () -> Unit,
    onUseDemo: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleVoice: () -> Unit = {},
    insets: PaddingValues = PaddingValues(0.dp),
    tile: (@Composable (SceneInput) -> Unit)? = null,
) {
    val reduced = !LocalAnimationsEnabled.current
    // the screen is read at a glance: the size of the text of the system does not change the layout
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        BoxWithConstraints(modifier.fillMaxSize().background(Palette.bg)) {
            val ld = LayoutDirection.Ltr
            val left = insets.calculateLeftPadding(ld); val right = insets.calculateRightPadding(ld)
            val top = insets.calculateTopPadding(); val bottom = insets.calculateBottomPadding()
            val s = min((maxWidth - left - right).value / FrameLayout.WIDTH, (maxHeight - top - bottom).value / FrameLayout.HEIGHT)
            // the stage is centred in the safe area
            val stageW = (FrameLayout.WIDTH * s).dp
            // never below zero: rounding can put it a hair outside, and a negative padding throws
            val stageX = (left + ((maxWidth - left - right) - stageW) / 2).coerceAtLeast(0.dp)
            val input = SceneInput(run, now, startMs, effort, ui, s, PaddingValues(start = stageX, top = top, end = 0.dp, bottom = bottom), reduced)
            Box(Modifier.width(stageX + (FrameLayout.SCENE_W * s).dp).fillMaxHeight().clipToBounds()) {
                scene(input)
                // the time left, the same place and size in every game: top right in the scene
                val timeLeft = if (ui.phase == FramePhase.PLAYING) run.timeLeftMs(ui.elapsedMs) else null
                if (timeLeft != null) FrameTimeLeft(timeLeft, s, Modifier.align(Alignment.TopEnd).padding(end = (12 * s).dp, top = top + (4 * s).dp))
            }
            Box(Modifier.offset(stageX + (FrameLayout.COLUMN_X * s).dp, top + (8 * s).dp).width((FrameLayout.COLUMN_W * s).dp)) {
                Column(verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy((8 * s).dp, Alignment.End)) {
                        GameVoiceButton(ui.voiceOn, s, onToggleVoice)
                        Column(horizontalAlignment = Alignment.End) {
                            GameHoldButton(stringResource(Res.string.slingshot_stop), s, onStop)
                            GameText(stringResource(Res.string.slingshot_stop_hold), 12f, s, color = Mute)
                        }
                    }
                    Tiles(ui, s, tile?.let { { it(input) } })
                }
            }
            if (ui.phase == FramePhase.COUNTDOWN || ui.phase == FramePhase.WAITING) {
                Box(Modifier.width(stageX + (FrameLayout.SCENE_W * s).dp).fillMaxHeight(), contentAlignment = Alignment.Center) { CountdownBadge(ui.countdownSec, s) }
            }
            if (ui.notFound) Box(Modifier.offset(stageX + (24 * s).dp, top + (110 * s).dp)) { NotFoundCard(ui.ergLabel, s, onRetry, onUseDemo) }
        }
    }
}

@Composable
private fun StatCard(h: Float, s: Float, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().height((h * s).dp).shadow((3 * s).dp, RoundedCornerShape((18 * s).dp)).clip(RoundedCornerShape((18 * s).dp)).background(Color.White).padding((14 * s).dp)) { content() }
}

/** SPM, heart rate and split, as on the designs: three white tiles under each other. */
@Composable
private fun Tiles(ui: FrameUi, s: Float, third: (@Composable () -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
        StatCard(94f, s) {
            GameText(stringResource(Res.string.slingshot_spm), 13f, s, weight = FontWeight.Bold, color = Mute)
            Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(ui.spm?.toString() ?: "–", 50f, s, weight = FontWeight.Bold)
                GameText(stringResource(Res.string.slingshot_spm_unit), 18f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (6 * s).dp))
            }
        }
        StatCard(100f, s) {
            GameText(stringResource(Res.string.slingshot_hr), 13f, s, weight = FontWeight.Bold, color = Mute)
            val zone = ui.heartRateZone
            if (ui.heartRate != null && zone != null && zone in 1..5) {
                Box(Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(Palette.zones[zone - 1]).padding(horizontal = (8 * s).dp, vertical = (1 * s).dp)) {
                    GameText("Z$zone", 13f, s, weight = FontWeight.Bold)
                }
            }
            if (ui.heartRate == null) {
                GameText(stringResource(Res.string.slingshot_no_band), 13f, s, color = Mute, modifier = Modifier.align(Alignment.BottomStart), maxLines = 2)
            } else Column(Modifier.align(Alignment.BottomStart)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    GameText(ui.heartRate.toString(), 42f, s, weight = FontWeight.Bold)
                    GameText(stringResource(Res.string.slingshot_hr_unit), 16f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (4 * s).dp))
                }
                ZoneBar(ui.heartRateZone, ui.heartRateBar, s)
            }
        }
        StatCard(94f, s) {
            if (third != null) {
                third()
                return@StatCard
            }
            GameText(stringResource(Res.string.gframe_split), 13f, s, weight = FontWeight.Bold, color = Mute)
            Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                GameText(ui.splitSec?.let(::splitText) ?: "–", 44f, s, weight = FontWeight.Bold)
                if (ui.watts != null) GameText("${ui.watts} ${stringResource(Res.string.gframe_split_unit)}", 16f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (5 * s).dp))
            }
        }
    }
}

/** "2:04": the split without decimals. */
internal fun splitText(sec: Int): String = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/** The five zones as in the design: the zone of the moment in full colour and thicker, the others pale, and a marker where the heart rate lies. */
@Composable
private fun ZoneBar(zone: Int?, position: Float?, s: Float) {
    Box(Modifier.fillMaxWidth().height((12 * s).dp).padding(top = (2 * s).dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy((4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            for (z in 1..5) {
                val on = z == zone
                Box(Modifier.weight(1f).height(((if (on) 10 else 6) * s).dp).clip(RoundedCornerShape(50)).background(Palette.zones[z - 1].copy(alpha = if (on) 1f else .45f)))
            }
        }
        if (position != null) BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(Modifier.offset(x = maxWidth * position.coerceIn(0f, 1f) - (1.5f * s).dp).width((3 * s).dp).height((12 * s).dp).background(Palette.ink, RoundedCornerShape(2.dp)))
        }
    }
}

/** "Maak je klaar" and the seconds to the start; the last three are red. */
@Composable
private fun CountdownBadge(seconds: Int?, s: Float) {
    Column(
        Modifier.clip(RoundedCornerShape((22 * s).dp)).background(Color(0xCCFFFFFF)).padding(horizontal = (26 * s).dp, vertical = (10 * s).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GameText(stringResource(Res.string.gframe_get_ready), 20f, s, weight = FontWeight.Bold, color = Mute)
        if (seconds != null) GameText(seconds.toString(), 84f, s, weight = FontWeight.Bold, color = if (seconds <= 3) Palette.high else Palette.ink)
    }
}

@Composable
private fun NotFoundCard(label: ErgLabel, s: Float, onRetry: () -> Unit, onDemo: () -> Unit) {
    val what = stringResource(if (label == ErgLabel.PM5) Res.string.wk_device_pm5 else Res.string.wk_device_rower)
    Column(Modifier.clip(RoundedCornerShape((18 * s).dp)).background(Palette.dark).padding((14 * s).dp), verticalArrangement = Arrangement.spacedBy((10 * s).dp)) {
        GameText(stringResource(Res.string.race_not_found, what), 20f, s, weight = FontWeight.Bold, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_retry), onRetry, style = nl.ergobuddy.ui.components.ButtonStyle.ACCENT, height = 36.dp)
            nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_use_demo), onDemo, style = nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 36.dp)
        }
    }
}

/** "inzet 47 % FTP" and, when the FTP is a guess, "geschat" after it: the line every game that steers by effort shows. */
@Composable
fun FrameEffortLabel(effortPercent: Double?, estimated: Boolean, size: Float, s: Float, color: Color = Mute) {
    val base = if (effortPercent == null) stringResource(Res.string.gframe_effort_none) else stringResource(Res.string.gframe_effort, kotlin.math.round(effortPercent).toInt().toString())
    GameText(if (estimated) base + " · " + stringResource(Res.string.gframe_estimated) else base, size, s, weight = FontWeight.Medium, color = color)
}
