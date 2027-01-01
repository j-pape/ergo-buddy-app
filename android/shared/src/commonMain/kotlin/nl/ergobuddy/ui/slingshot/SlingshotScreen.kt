package nl.ergobuddy.ui.slingshot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.slingshot.SlingshotConfig
import nl.ergobuddy.core.slingshot.SlingshotModel
import nl.ergobuddy.core.slingshot.SlingshotPhase
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameHoldButton
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.ceil
import kotlin.math.min

/** "1.561": whole metres with a point for the thousands, as in the design. */
internal fun metresText(m: Int): String = if (m < 1000) m.toString() else "${m / 1000}.${(m % 1000).toString().padStart(3, '0')}"

private val Ahead = Color(0xFF0E7C45)
private val Behind = Color(0xFFB4561C)
private val Mute = Color(0xFF5F5A7E)

/** The seconds after the release in which the shot flies and lands; then the numbers of the landing stay. */
private const val LANDED_S = 2.45

/** The countdown to the next round takes the screen in the last three seconds of the rest. */
internal const val COUNTDOWN_MS = 3_000L

/** A clock that ticks every frame while [active], for what changes smoothly (the number that runs along with the stone). */
@Composable
private fun frameClock(active: Boolean, now: () -> Long?): Long {
    var t by remember { mutableLongStateOf(now() ?: 0L) }
    LaunchedEffect(active) {
        while (active) androidx.compose.runtime.withFrameNanos { t = now() ?: t }
    }
    return t
}

/**
 * The Slingshot screen from the countdown to the last shot: the scene of the approved design (designs/slingshot/definitief) with the figures of the
 * moment on top. Nothing on it shows the distance while the rower pulls. [now] is the clock of the rowing machine, [startMs] the start of the first round.
 */
@Composable
fun SlingshotScreen(
    ui: SlingshotUi,
    visual: SlingshotVisual,
    now: () -> Long?,
    startMs: () -> Long?,
    onStop: () -> Unit,
    onUseDemo: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleVoice: () -> Unit = {},
    /** In a group: the place of the shot, shown at the landing instead of the own running total. */
    groupPlace: String? = null,
    /** The safe area of the device: the sky and the ground run to the edges of the screen, the texts and tiles stay inside this. */
    insets: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
) {
    val reduced = !LocalAnimationsEnabled.current
    visual.reduced = reduced
    val frame = remember { SlingshotFrameInput() }
    val st = ui.state
    val animating = (st.phase == SlingshotPhase.REST || st.phase == SlingshotPhase.FINISHED) || st.phase == SlingshotPhase.PULLING
    // a tick per frame: reading it in the draw block redraws the canvas, not the screen
    var frameNs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(animating) { while (animating) androidx.compose.runtime.withFrameNanos { frameNs = it } }
    // the screen is read at a glance: the size of the text of the system does not change the layout
    val density = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        // made inside the provider: the labels of the scene are measured with the same density, not with the font size of the system
        val measurer = rememberTextMeasurer()
        val font = nl.ergobuddy.ui.theme.LocalFont.current
        val lastTime = stringResource(Res.string.slingshot_last_time)
        val you = stringResource(Res.string.race_you)
        val painter = remember(measurer, font, lastTime, you) { SlingshotPainter(measurer, font, lastTime, you) }
        BoxWithConstraints(modifier.fillMaxSize()) {
            val ld = androidx.compose.ui.unit.LayoutDirection.Ltr
            val left = insets.calculateLeftPadding(ld); val right = insets.calculateRightPadding(ld)
            val top = insets.calculateTopPadding(); val bottom = insets.calculateBottomPadding()
            val s = min((maxWidth - left - right).value / 822f, (maxHeight - top - bottom).value / 369f)
            Canvas(Modifier.fillMaxSize()) {
                frameNs.let { }
                val nowMs = now() ?: 0L
                fill(frame, ui, visual, nowMs, startMs() ?: Long.MAX_VALUE / 2, reduced)
                // the scene is fitted to the safe area, the sky and the ground go on to the edges of the screen
                inset(left.toPx(), top.toPx(), right.toPx(), bottom.toPx()) { with(painter) { paint(frame) } }
            }
            Box(Modifier.fillMaxSize().padding(insets)) {
                Box(Modifier.size((822 * s).dp, (369 * s).dp).align(Alignment.Center)) { Hud(ui, visual, now, s, onStop, onUseDemo, onRetry, groupPlace, onToggleVoice) }
            }
        }
    }
}

/** The moment to draw: t seconds to the release (negative) or after it, and the state of the pouch. */
internal fun fill(f: SlingshotFrameInput, ui: SlingshotUi, visual: SlingshotVisual, nowMs: Long, goMs: Long, reduced: Boolean) {
    val st = ui.state
    f.reduced = reduced
    f.flight = visual.flight
    f.others = visual.others
    f.inFlight = visual.inFlight
    val pull = visual.pull
    when (st.phase) {
        SlingshotPhase.PULLING -> {
            val roundEnd = goMs + (st.round - 1) * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS
            f.t = min(-0.001, (nowMs - roundEnd) / 1000.0)
            pull.at(nowMs)
            f.pullPx = pull.px; f.tension = pull.tension; f.tauS = pull.tauS; f.slack = pull.slack; f.strong = pull.strong
            val g = visual.ghost
            f.ghostPx = g?.takeIf { it.rounds.size >= st.round }?.let { SlingshotModel.pxOf(it.totalAtSmooth(st.round, st.msInPhase)) }
        }
        SlingshotPhase.REST, SlingshotPhase.FINISHED -> if (st.phase == SlingshotPhase.REST && st.msLeftInPhase <= COUNTDOWN_MS) {
            // the countdown to the next round: the camera is back at the pulling view and the band hangs slack
            f.t = -8.0; f.flight = null; pull.at(nowMs); f.pullPx = pull.px; f.tension = 0.0; f.tauS = 99.0; f.slack = true; f.ghostPx = null
        } else {
            val release = visual.releaseMs
            f.t = maxOf(0.0, (nowMs - release) / 1000.0)
            f.pullPx = visual.flight?.shot?.px ?: 58.0; f.tension = 1.0; f.tauS = 99.0; f.slack = false; f.ghostPx = null
        }
        SlingshotPhase.WAITING -> {
            f.t = -8.0; pull.at(nowMs); f.pullPx = pull.px; f.tension = 0.0; f.tauS = 99.0; f.slack = true; f.ghostPx = null
        }
    }
}

@Composable
private fun Hud(ui: SlingshotUi, visual: SlingshotVisual, now: () -> Long?, s: Float, onStop: () -> Unit, onUseDemo: () -> Unit, onRetry: () -> Unit, groupPlace: String?, onToggleVoice: () -> Unit) {
    val st = ui.state
    Box(Modifier.fillMaxSize()) {
        when {
            ui.phase == SlingshotUiPhase.COUNTDOWN || ui.phase == SlingshotUiPhase.WAITING -> Countdown(ui, 1, ui.countdownSec, s)
            st.phase == SlingshotPhase.PULLING -> Pulling(ui, s)
            else -> AfterShot(ui, visual, now, s, groupPlace)
        }
        // the Stop button and the connections: top right on every screen
        Row(Modifier.offset((692 * s).dp, (8 * s).dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            nl.ergobuddy.ui.game.GameVoiceButton(ui.voiceOn, s, onToggleVoice)
            Column(horizontalAlignment = Alignment.End) {
                GameHoldButton(stringResource(Res.string.slingshot_stop), s, onStop)
                GameText(stringResource(Res.string.slingshot_stop_hold), 12f, s, color = Mute)
            }
        }
        if (ui.notFound) NotFound(ui, s, onRetry, onUseDemo)
    }
}

@Composable
private fun At(x: Float, y: Float, s: Float, content: @Composable () -> Unit) {
    Box(Modifier.offset((x * s).dp, (y * s).dp)) { content() }
}

@Composable
private fun Card(x: Float, y: Float, w: Float, h: Float, s: Float, content: @Composable () -> Unit) {
    Box(Modifier.offset((x * s).dp, (y * s).dp).size((w * s).dp, (h * s).dp).shadow((3 * s).dp, RoundedCornerShape((18 * s).dp)).clip(RoundedCornerShape((18 * s).dp)).background(Color.White)) { content() }
}

@Composable
private fun Tiles(ui: SlingshotUi, s: Float, alpha: Float) {
    Box(Modifier.alpha(alpha)) {
        Card(604f, 58f, 210f, 140f, s) {
            Box(Modifier.fillMaxSize().padding((18 * s).dp)) {
                GameText(stringResource(Res.string.slingshot_spm), 15f, s, weight = FontWeight.Bold, color = Mute)
                Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                    GameText(ui.state.spm?.toString() ?: "–", 72f, s, weight = FontWeight.Bold)
                    GameText(stringResource(Res.string.slingshot_spm_unit), 24f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (10 * s).dp))
                }
            }
        }
        Card(604f, 206f, 210f, 148f, s) {
            Box(Modifier.fillMaxSize().padding((18 * s).dp)) {
                GameText(stringResource(Res.string.slingshot_hr), 15f, s, weight = FontWeight.Bold, color = Mute)
                val zone = ui.heartRateZone
                if (ui.heartRate != null && zone != null && zone in 1..5) {
                    Box(Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(Palette.zones[zone - 1]).padding(horizontal = (10 * s).dp, vertical = (2 * s).dp)) {
                        GameText("Z$zone", 15f, s, weight = FontWeight.Bold)
                    }
                }
                if (ui.heartRate == null) {
                    GameText(stringResource(Res.string.slingshot_no_band), 15f, s, color = Mute, modifier = Modifier.align(Alignment.BottomStart), maxLines = 2)
                } else Column(Modifier.align(Alignment.BottomStart)) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        GameText(ui.heartRate.toString(), 56f, s, weight = FontWeight.Bold)
                        GameText(stringResource(Res.string.slingshot_hr_unit), 22f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (6 * s).dp))
                    }
                    ZoneBar(ui.heartRateZone, ui.heartRateBar, s)
                }
            }
        }
    }
}

/** The five zones as in the design: the zone of the moment in full colour and thicker, the others pale, and a marker where the heart rate lies. */
@Composable
private fun ZoneBar(zone: Int?, position: Float?, s: Float) {
    Box(Modifier.fillMaxWidth().height((14 * s).dp).padding(top = (2 * s).dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy((4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            for (z in 1..5) {
                val on = z == zone
                Box(
                    Modifier.weight(1f).height(((if (on) 12 else 7) * s).dp).clip(RoundedCornerShape(50))
                        .background(Palette.zones[z - 1].copy(alpha = if (on) 1f else .45f)),
                )
            }
        }
        if (position != null) BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(Modifier.offset(x = maxWidth * position.coerceIn(0f, 1f) - (1.5f * s).dp).width((3 * s).dp).height((14 * s).dp).background(Palette.ink, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
private fun Big(value: String, unit: String, y: Float, size: Float, unitSize: Float, s: Float, x: Float = 56f, color: Color = Palette.ink) {
    At(x, y, s) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            GameText(value, size, s, weight = FontWeight.Bold, color = color)
            GameText(unit, unitSize, s, weight = FontWeight.Bold, color = color, modifier = Modifier.padding(bottom = (size * .12f * s).dp))
        }
    }
}

/** The seconds until the round starts: the big number, in red for the last three, and "Maak je klaar". */
@Composable
private fun Countdown(ui: SlingshotUi, round: Int, seconds: Int?, s: Float) {
    val r = if (ui.state.phase == SlingshotPhase.REST) ui.state.round + 1 else maxOf(1, ui.state.round).coerceAtLeast(1)
    At(56f, 8f, s) { GameText(stringResource(Res.string.slingshot_round_of, r, SlingshotConfig.ROUNDS), 13f, s, weight = FontWeight.Bold, color = Mute) }
    Big("30", stringResource(Res.string.slingshot_seconds_unit), 18f, 96f, 40f, s)
    if (seconds != null && seconds in 1..3) At(56f, 112f, s) { GameText(seconds.toString(), 108f, s, weight = FontWeight.Bold, color = Palette.high) }
    At(56f, 270f, s) { GameText(stringResource(Res.string.slingshot_get_ready), 21f, s, weight = FontWeight.Bold, color = Mute) }
    Tiles(ui, s, 1f)
}

@Composable
private fun Pulling(ui: SlingshotUi, s: Float) {
    val st = ui.state
    // the figures fade out in the hold, before the release (-1,7 s to -0,8 s)
    val toRelease = st.msLeftInPhase / 1000.0
    val alpha = (1 - SlingshotModel.smoother((1.7 - toRelease) / .9)).toFloat()
    Box(Modifier.alpha(alpha)) {
        At(56f, 8f, s) { GameText(stringResource(Res.string.slingshot_left_round, st.round, SlingshotConfig.ROUNDS), 13f, s, weight = FontWeight.Bold, color = Mute) }
        Big(ceil(st.msLeftInPhase / 1000.0).toInt().toString(), stringResource(Res.string.slingshot_seconds_unit), 18f, 96f, 40f, s)
        At(318f, 8f, s) { GameText(stringResource(Res.string.slingshot_last_stroke), 13f, s, weight = FontWeight.Bold, color = Mute) }
        Big(st.lastStrokeWatts?.toString() ?: "–", stringResource(Res.string.slingshot_watt_unit), 20f, 78f, 30f, s, x = 318f)
        when (st.ahead) {
            true -> At(56f, 140f, s) { nl.ergobuddy.ui.game.GameMarked(nl.ergobuddy.ui.game.GameMark.UP, stringResource(Res.string.slingshot_ahead), 22f, s, Ahead) }
            false -> At(56f, 140f, s) { GameText(stringResource(Res.string.slingshot_behind), 22f, s, weight = FontWeight.Bold, color = Behind) }
            null -> Unit
        }
        Tiles(ui, s, 1f)
    }
}

@Composable
private fun AfterShot(ui: SlingshotUi, visual: SlingshotVisual, now: () -> Long?, s: Float, groupPlace: String?) {
    val st = ui.state
    val clock = frameClock(true, now)
    val t = ((clock - visual.releaseMs) / 1000.0).coerceAtLeast(0.0)
    val metres = visual.shotMetres
    val flight = visual.flight
    // the countdown to the next round takes the screen in the last three seconds of the rest
    if (st.phase == SlingshotPhase.REST && st.msLeftInPhase <= COUNTDOWN_MS) {
        Countdown(ui, st.round + 1, ceil(st.msLeftInPhase / 1000.0).toInt(), s)
        return
    }
    val na = SlingshotModel.smoother((t - .25) / .25).toFloat()
    val shown = if (flight == null) metres else {
        val stone = remember { SlingshotModel.Stone() }
        SlingshotModel.stoneAt(flight.shot, t, false, stone)
        minOf(metres, maxOf(0, kotlin.math.round(stone.x).toInt()))
    }
    Box(Modifier.alpha(na)) {
        Big(shown.toString(), stringResource(Res.string.slingshot_metre_unit), 8f, 104f, 46f, s)
        if (t < flightEnd(visual)) At(56f, 138f, s) { GameText(stringResource(Res.string.slingshot_your_shot, st.round, SlingshotConfig.ROUNDS), 22f, s, color = Mute) }
    }
    if (flight != null && t >= flight.shot.landingT) {
        val total = st.finished.sumOf { it.total }
        At(56f, 138f, s) {
            Box(Modifier.clip(RoundedCornerShape((14 * s).dp)).background(Color(0x88FFFFFF)).padding(horizontal = (14 * s).dp, vertical = (2 * s).dp)) {
                GameText(groupPlace ?: stringResource(Res.string.slingshot_round_total, st.round, SlingshotConfig.ROUNDS, metresText(SlingshotConfig.metres(total))), 26f, s, weight = FontWeight.Bold, color = Mute)
            }
        }
        val prev = ui.previousRoundMetres
        if (prev != null) At(385f, 12f, s) {
            val diff = metres - prev
            Column {
                nl.ergobuddy.ui.game.GameMarked(if (diff >= 0) nl.ergobuddy.ui.game.GameMark.UP else nl.ergobuddy.ui.game.GameMark.DOWN, (if (diff >= 0) "+" else "−") + kotlin.math.abs(diff) + " " + stringResource(Res.string.slingshot_metre_unit), 52f, s, if (diff >= 0) Ahead else Behind)
                GameText(stringResource(if (diff >= 0) Res.string.slingshot_further_than else Res.string.slingshot_less_far_than, prev.toString()), 26f, s, color = Mute)
            }
        }
        if (st.phase == SlingshotPhase.REST && groupPlace == null) At(385f, 112f, s) {
            GameText(stringResource(Res.string.slingshot_next_in, ceil(st.msLeftInPhase / 1000.0).toInt()), 20f, s, color = Mute)
        }
    }
}

private fun flightEnd(v: SlingshotVisual): Double = v.flight?.shot?.landingT ?: 0.0

@Composable
private fun NotFound(ui: SlingshotUi, s: Float, onRetry: () -> Unit, onDemo: () -> Unit) {
    val what = stringResource(if (ui.ergLabel == nl.ergobuddy.ui.workout.ErgLabel.PM5) Res.string.wk_device_pm5 else Res.string.wk_device_rower)
    Box(Modifier.fillMaxSize().padding(start = (56 * s).dp, top = (118 * s).dp), contentAlignment = Alignment.TopStart) {
        Column(
            Modifier.clip(RoundedCornerShape((18 * s).dp)).background(Palette.dark).padding((14 * s).dp), verticalArrangement = Arrangement.spacedBy((10 * s).dp),
        ) {
            GameText(stringResource(Res.string.race_not_found, what), 20f, s, weight = FontWeight.Bold, color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_retry), onRetry, style = nl.ergobuddy.ui.components.ButtonStyle.ACCENT, height = 36.dp)
                nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_use_demo), onDemo, style = nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 36.dp)
            }
        }
    }
}
