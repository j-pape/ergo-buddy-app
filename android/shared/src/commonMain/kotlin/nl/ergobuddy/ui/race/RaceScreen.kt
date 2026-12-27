package nl.ergobuddy.ui.race

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.ergobuddy.core.race.RaceCamera
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceState
import nl.ergobuddy.core.race.RaceStatus
import nl.ergobuddy.core.race.RaceTime
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** One boat on the water: [courseMetres] is where its bow is along the course. */
data class RaceLane(
    val key: String,
    val label: String,
    val courseMetres: Double,
    val you: Boolean = false,
    val ghost: Boolean = false,
    val colour: Color = Palette.ink,
)

private val Sprint = Color(0xFFFFF3D3)
private val EasyBg = Color(0xFFE9E5F6)
private val FinishBg = Color(0xFFE2F3E8)
private val Water = Color(0xFFE5EEFB)
private val WaterLine = Color(0xFFB9CCEA)
private val ChevronBlue = Color(0xFFA9C2EA)
private val OarColour = Color(0xFFFF9A4A)

/** What the screen is showing: decides the colours and the words. */
private enum class Mood { PLAIN, SPRINT, EASY, FINISH }

private fun mood(ui: RaceUiState): Mood = when {
    ui.race.status == RaceStatus.FINISHED -> Mood.FINISH
    ui.phase != RacePhase.RACING -> Mood.PLAIN
    ui.race.inEasyLeg -> Mood.EASY
    ui.race.remainingMetres < SPRINT_METRES -> Mood.SPRINT
    else -> Mood.PLAIN
}

private const val SPRINT_METRES = 150.0

/** "3.464" for 3464 (the Dutch thousands point). */
internal fun metresText(m: Double): String {
    val n = ceil(m - 1e-9).toInt().coerceAtLeast(0)
    return if (n >= 1000) "${n / 1000}.${(n % 1000).toString().padStart(3, '0')}" else "$n"
}

/**
 * The race screen of a solo race, landscape, in the layout of designs/race/definitief: the metres to go and what the opponent does, the boats on their
 * lanes seen from above, and the split, stroke rate and heart rate in a column on the right. Without a heart rate the other two tiles get the room.
 */
@Composable
fun RaceScreen(
    ui: RaceUiState,
    lanes: List<RaceLane>,
    onToggleVoice: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    onUseDemo: () -> Unit = {},
    onRetry: () -> Unit = {},
    group: GroupRaceLine? = null,
) {
    val mood = mood(ui)
    BoxWithConstraints(modifier.fillMaxSize().background(Palette.bg)) {
        val s = minOf(maxWidth.value / 822f, maxHeight.value / 369f).coerceIn(0.55f, 1.8f)
        val bg = when (mood) { Mood.SPRINT -> Sprint; Mood.EASY -> EasyBg; Mood.FINISH -> FinishBg; Mood.PLAIN -> Palette.bg }
        Box(Modifier.fillMaxSize().background(bg).padding(horizontal = (14 * s).dp, vertical = (10 * s).dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                Column(Modifier.weight(0.69f).fillMaxHeight()) {
                    Header(ui, mood, s, group)
                    Spacer(Modifier.height((4 * s).dp))
                    Lanes(ui, lanes, mood, s, Modifier.weight(1f).fillMaxWidth())
                    if (ui.ghostPresent && ui.phase == RacePhase.RACING) WholeRace(ui, s)
                }
                Column(Modifier.weight(0.31f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                    Controls(ui, s, onToggleVoice, onStop)
                    Tiles(ui, mood, s, Modifier.weight(1f))
                    Footer(ui, mood, s)
                }
            }
            if (ui.notFound) NotFound(ui, s, onRetry, onUseDemo, Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun T(text: String, sp: Float, s: Float, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal, color: Color = Palette.ink, maxLines: Int = 1, align: TextAlign = TextAlign.Start) {
    // sized like the workout screen: by the screen, not by the text size setting of the phone (a race is read at a glance, from an arm's length)
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Txt(text, 0, modifier, weight, color, align, maxLines, lineHeight = 1.05f, sizeSp = sp * s / fontScale)
}

@Composable
private fun Header(ui: RaceUiState, mood: Mood, s: Float, group: GroupRaceLine?) {
    val r = ui.race
    Row(Modifier.fillMaxWidth().height((92 * s).dp), horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
        // the big number: metres to go, the countdown, or the finish time
        Column(Modifier.weight(0.42f)) {
            val kicker = when {
                ui.phase == RacePhase.COUNTDOWN -> stringResource(Res.string.race_ready)
                mood == Mood.FINISH -> stringResource(Res.string.race_finish)
                mood == Mood.EASY -> stringResource(Res.string.race_easy_kicker)
                else -> null
            }
            kicker?.let { T(it, 11f, s, weight = FontWeight.Bold, color = if (mood == Mood.FINISH) Color(0xFF0B7A43) else if (ui.phase == RacePhase.COUNTDOWN) Palette.high else Palette.subtle) }
            val big = when {
                ui.phase == RacePhase.COUNTDOWN -> "${ui.countdownSec ?: 0}"
                ui.phase == RacePhase.WAITING -> "–"
                mood == Mood.FINISH -> RaceTime.format(r.finishMs ?: 0)
                mood == Mood.EASY -> metresText(ui.course.legStart(r.leg + 1) - r.courseMetres)
                else -> metresText(r.remainingMetres)
            }
            val bigColour = if (mood == Mood.SPRINT || ui.phase == RacePhase.COUNTDOWN) Color(0xFFC0391B) else Palette.ink
            Row(verticalAlignment = Alignment.Bottom) {
                T(big, if (mood == Mood.FINISH) 40f else 54f, s, weight = FontWeight.Bold, color = bigColour)
                if (mood != Mood.FINISH && ui.phase != RacePhase.COUNTDOWN && ui.phase != RacePhase.WAITING) T("m", 22f, s, Modifier.padding(start = (3 * s).dp, bottom = (5 * s).dp), FontWeight.Bold, bigColour)
            }
            val caption = when {
                ui.phase == RacePhase.COUNTDOWN -> stringResource(Res.string.race_start_in)
                ui.phase == RacePhase.WAITING -> stringResource(Res.string.race_waiting)
                mood == Mood.FINISH -> stringResource(Res.string.race_finish_time)
                mood == Mood.EASY -> stringResource(Res.string.race_easy_sub)
                mood == Mood.SPRINT -> stringResource(Res.string.race_to_go_sprint)
                ui.course.isBroken && r.leg == ui.course.legs.lastIndex -> stringResource(Res.string.race_hard_to_go)
                else -> stringResource(Res.string.race_to_go)
            }
            T(caption, 13f, s, color = Palette.mute, maxLines = 2)
        }
        Column(Modifier.weight(0.58f)) { if (group == null) Statement(ui, mood, s) else GroupStatement(group, s) }
    }
}

@Composable
private fun kickerText(ui: RaceUiState): String = when (ui.opponent.kind) {
    RaceOpponent.GHOST -> stringResource(Res.string.race_kicker_solo_best, ui.course.plainName())
    RaceOpponent.TARGET -> stringResource(Res.string.race_kicker_solo_target, ui.opponent.timeMs?.let { formatShort(it) } ?: "")
    else -> stringResource(Res.string.race_kicker_solo_none)
}

/** The middle of the top: who against and how far ahead or behind, with the trend; without an opponent the expected finish. */
@Composable
private fun Statement(ui: RaceUiState, mood: Mood, s: Float) {
    val r = ui.race
    T(kickerText(ui), 17f, s, weight = FontWeight.Bold, color = Palette.subtle)
    if (ui.phase != RacePhase.RACING && mood != Mood.FINISH) return
    val gap = r.ghostGap
    if (ui.ghostPresent && gap != null) {
        val ahead = (gap.seconds ?: 0.0) >= 0
        val useSeconds = ui.course.isBroken && mood == Mood.EASY || mood == Mood.FINISH
        if (useSeconds && gap.seconds != null) {
            val tenths = (abs(gap.seconds!!) * 10).roundToInt()
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                T("${tenths / 10},${tenths % 10}", 42f, s, weight = FontWeight.Bold)
                T(stringResource(if (ahead) Res.string.race_secs_ahead else Res.string.race_secs_behind), 18f, s, Modifier.padding(bottom = (6 * s).dp), FontWeight.Bold)
            }
        } else if (gap.metres != null) {
            val m = abs(gap.metres!!)
            val shown = if (m < 10) (m * 10).roundToInt().let { "${it / 10},${it % 10}" } else "${m.roundToInt()}"
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                T(shown, 42f, s, weight = FontWeight.Bold)
                T("m", 20f, s, Modifier.padding(bottom = (5 * s).dp), FontWeight.Bold)
                T(stringResource(if (ahead) Res.string.race_ahead_ghost else Res.string.race_behind_ghost), 18f, s, Modifier.padding(bottom = (6 * s).dp), FontWeight.Bold)
            }
        }
        if (mood == Mood.EASY) Pill(stringResource(Res.string.race_hard_only), s)
        else if (mood != Mood.FINISH) ui.trendMetresPer10s?.takeIf { abs(it) >= 0.1 }?.let { t ->
            val tenths = (abs(t) * 10).roundToInt()
            val text = stringResource(if (t > 0) Res.string.race_gaining else Res.string.race_losing, "${tenths / 10},${tenths % 10}")
            T((if (t > 0) "↑ " else "↓ ") + text, 13f, s, weight = FontWeight.Bold, color = if (t > 0) Color(0xFF0B7A43) else Color(0xFFB3261E))
        }
    } else if (!ui.ghostPresent && mood != Mood.FINISH) {
        r.projectedScoredMs?.let {
            T(stringResource(if (ui.course.isBroken) Res.string.race_hard_parts else Res.string.race_expected_finish), 13f, s, color = Palette.mute)
            T(RaceTime.format(it).dropLast(2), 38f, s, weight = FontWeight.Bold)
        }
    }
}

/** In a group instead of the ghost: the own place and the metres to the rower next to this one. */
@Composable
private fun GroupStatement(line: GroupRaceLine, s: Float) {
    T(stringResource(Res.string.grace_kicker, line.place, line.of), 17f, s, weight = FontWeight.Bold, color = Palette.subtle)
    val metres = line.metres ?: return
    val rival = line.rival ?: return
    val m = abs(metres)
    val shown = if (m < 10) (m * 10).roundToInt().let { "${it / 10},${it % 10}" } else "${m.roundToInt()}"
    T(stringResource(if (metres >= 0) Res.string.grace_ahead else Res.string.grace_behind, shown, rival), 30f, s, weight = FontWeight.Bold)
}

@Composable
private fun Pill(text: String, s: Float) {
    Box(Modifier.padding(top = (2 * s).dp).clip(CircleShape).background(Palette.ink).padding(horizontal = (9 * s).dp, vertical = (2 * s).dp)) { T(text, 11f, s, weight = FontWeight.Bold, color = Color.White) }
}

// ---- the water

/** The boats on their lanes, with the metre marks under them and the finish (and start) line where they are in view. */
@Composable
private fun Lanes(ui: RaceUiState, lanes: List<RaceLane>, mood: Mood, s: Float, modifier: Modifier) {
    val course = ui.course
    val total = course.totalMetres
    val window = RaceCamera.window(lanes.map { it.courseMetres }, total)
    Column(modifier, verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
        val tickHeight = 22f * s
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val laneH = ((maxHeight.value - tickHeight - 4 * s * (lanes.size - 1)) / lanes.size.coerceAtLeast(1)).coerceIn(26f * s, 70f * s)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
                for (lane in lanes) Lane(lane, window, total, laneH, s, ui.phase == RacePhase.COUNTDOWN)
                Axis(window, total, s, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Lane(lane: RaceLane, window: RaceCamera.Window, total: Int, height: Float, s: Float, countdown: Boolean) {
    val shape = RoundedCornerShape((14 * s).dp)
    val label = lane.label
    Box(
        Modifier.fillMaxWidth().height(height.dp).clip(shape).background(if (lane.you) Color.White else Water)
            .then(if (lane.you) Modifier.border((2 * s).dp, Palette.accent, shape) else Modifier).semantics { contentDescription = label },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val labelW = size.width * 0.14f
            val left = labelW
            val width = size.width - left
            fun x(m: Double): Float = left + ((m - window.lo) / window.width).toFloat() * width
            // water: a wave line under the boat
            if (!lane.you) {
                val p = Path()
                val y = size.height * 0.82f
                var px = left
                p.moveTo(px, y)
                while (px < size.width) { p.relativeCubicTo(size.width * 0.03f, -size.height * 0.1f, size.width * 0.06f, size.height * 0.1f, size.width * 0.09f, 0f); px += size.width * 0.09f }
                drawPath(p, WaterLine, style = Stroke(width = 1.4f * density))
            }
            // the finish and the start line
            val finishX = x(total.toDouble())
            if (finishX in left..size.width) chequered(finishX, size.height)
            val startX = x(0.0)
            if (startX in left..size.width) drawLine(Palette.ink, Offset(startX, 0f), Offset(startX, size.height), strokeWidth = 1.6f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 5f * density)))
            boat(x(lane.courseMetres), size.height / 2, size.height * 0.62f, lane)
        }
        T(label, 15f, s, Modifier.align(Alignment.CenterStart).padding(start = (10 * s).dp), FontWeight.Bold, if (lane.ghost) Palette.subtle else Palette.ink)
    }
}

private fun DrawScope.chequered(x: Float, h: Float) {
    val cell = 6f * density
    val rows = (h / cell).toInt() + 1
    for (r in 0 until rows) for (c in 0 until 2) {
        drawRect(if ((r + c) % 2 == 0) Palette.ink else Color.White, Offset(x - cell + c * cell, r * cell), Size(cell, cell))
    }
}

/** A boat from above with its bow at [bowX]: hull, rower, oars; the ghost is dashed. */
private fun DrawScope.boat(bowX: Float, cy: Float, h: Float, lane: RaceLane) {
    val len = h * 3.6f
    val x0 = bowX - len
    val hull = Path().apply {
        moveTo(x0, cy)
        cubicTo(x0 + len * 0.25f, cy - h * 0.5f, x0 + len * 0.75f, cy - h * 0.5f, bowX, cy)
        cubicTo(x0 + len * 0.75f, cy + h * 0.5f, x0 + len * 0.25f, cy + h * 0.5f, x0, cy)
        close()
    }
    if (lane.ghost) {
        drawPath(hull, Color(0xFFCFC8E4))
        drawPath(hull, Palette.ink, style = Stroke(width = 1.6f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * density, 3f * density))))
    } else {
        drawPath(hull, lane.colour)
        if (lane.you) drawPath(hull, Palette.accent, style = Stroke(width = 2f * density))
    }
    // oars
    val ox = x0 + len * 0.45f
    for (side in listOf(-1f, 1f)) drawRoundRect(if (lane.ghost) Color(0xFFBDB5D6) else OarColour, Offset(ox - h * 0.2f, cy + side * h * 0.62f - h * 0.07f), Size(h * 0.4f, h * 0.14f), CornerRadius(h * 0.07f))
    // the rower
    drawCircle(Color.White, h * 0.15f, Offset(x0 + len * 0.55f, cy))
    drawCircle(Palette.ink, h * 0.15f, Offset(x0 + len * 0.55f, cy), style = Stroke(width = 1.4f * density))
    // speed chevrons behind the stern
    if (!lane.ghost) {
        val cx = x0 - h * 0.5f
        for (i in 0..1) {
            val p = Path().apply { moveTo(cx - i * h * 0.3f, cy - h * 0.3f); lineTo(cx - i * h * 0.3f + h * 0.25f, cy); lineTo(cx - i * h * 0.3f, cy + h * 0.3f) }
            drawPath(p, ChevronBlue, style = Stroke(width = 1.6f * density))
        }
    }
}

@Composable
private fun Axis(window: RaceCamera.Window, total: Int, s: Float, modifier: Modifier) {
    val every = RaceCamera.tickEvery(window)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val left = maxWidth * 0.14f
        val width = maxWidth - left
        var m = (kotlin.math.ceil(window.lo / every) * every).toInt()
        while (m <= window.hi) {
            if (m in 0..total) {
                val x = left + width * ((m - window.lo) / window.width).toFloat()
                Column(Modifier.padding(start = x - 18.dp).width(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(1.5.dp).height((5 * s).dp).background(Palette.mute))
                    T(if (m == total) stringResource(Res.string.race_finish) else "$m", 11f, s, weight = if (m == total) FontWeight.Bold else FontWeight.Medium, color = Palette.subtle, align = TextAlign.Center)
                }
            }
            m += every
        }
    }
}

/** The whole race as a bar with the ghost marked on it. */
@Composable
private fun WholeRace(ui: RaceUiState, s: Float) {
    val total = ui.course.totalMetres.toDouble()
    Column(Modifier.fillMaxWidth().padding(top = (2 * s).dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            T(stringResource(Res.string.race_whole), 10f, s, weight = FontWeight.Bold, color = Palette.subtle)
        }
        val you = (ui.race.courseMetres / total).toFloat().coerceIn(0f, 1f)
        val ghost = ((ui.race.ghostCourseMetres ?: 0.0) / total).toFloat().coerceIn(0f, 1f)
        Canvas(Modifier.fillMaxWidth().height((16 * s).dp)) {
            val h = 9f * density * s
            val y = size.height / 2
            drawRoundRect(Color(0xFFE3D5B8), Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
            drawRoundRect(Palette.ink, Offset(0f, y - h / 2), Size(size.width * you, h), CornerRadius(h / 2))
            drawCircle(Palette.accent, h * 0.9f, Offset(size.width * ghost, y))
            drawCircle(Palette.ink, h * 0.9f, Offset(size.width * ghost, y), style = Stroke(width = 1.4f * density))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            T("0", 10f, s, color = Palette.mute)
            T(metresText(total).let { "$it m" }, 10f, s, color = Palette.mute)
        }
    }
}

// ---- the column on the right

@Composable
private fun Controls(ui: RaceUiState, s: Float, onToggleVoice: () -> Unit, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size((34 * s).dp).clip(CircleShape).background(Color(0xFFD6F3E3)).clickable(onClick = onToggleVoice),
            contentAlignment = Alignment.Center,
        ) {
            // the speaker icon of the workout screen is drawn in design units: 34 of them are 18 dp here
            androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.theme.LocalDesignScale provides 0.53f * s) {
                nl.ergobuddy.ui.workout.PillIcon.Speaker(ui.voiceOn, if (ui.voiceOn) Palette.good else Palette.high)
            }
        }
        Spacer(Modifier.width((8 * s).dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HoldButton(stringResource(Res.string.race_stop), s, onStop)
            T(stringResource(Res.string.race_stop_hold), 9f, s, color = Palette.mute)
        }
    }
}

/** Held for two seconds: a tap by mistake in the middle of a race stops nothing. */
@Composable
private fun HoldButton(label: String, s: Float, onHold: () -> Unit) {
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
                            progress = ((now - t0) / HOLD_MS.toFloat()).coerceAtMost(1f)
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
            T(label, 15f, s, weight = FontWeight.Bold, color = Palette.high)
        }
    }
}

private const val HOLD_MS = 2000L

@Composable
private fun Tiles(ui: RaceUiState, mood: Mood, s: Float, modifier: Modifier) {
    val r = ui.race
    val finished = mood == Mood.FINISH
    Column(modifier, verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
        Tile(stringResource(if (finished) Res.string.race_split_avg else Res.string.race_split), r.splitSec?.roundToInt()?.let { formatSplit(it) } ?: "–", null, s, Modifier.weight(1f))
        Tile(stringResource(Res.string.race_spm), r.spm?.roundToInt()?.toString() ?: "–", stringResource(Res.string.race_spm_unit), s, Modifier.weight(1f))
        if (ui.hasHeartRate) Tile(stringResource(Res.string.race_hr), ui.heartRate?.toString() ?: "–", stringResource(Res.string.race_hr_unit), s, Modifier.weight(1f), zone = ui.heartRateZone)
    }
}

@Composable
private fun Tile(label: String, value: String, unit: String?, s: Float, modifier: Modifier, zone: Int? = null) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape((16 * s).dp)).background(Color.White).padding(horizontal = (12 * s).dp, vertical = (6 * s).dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            T(label, 10f, s, weight = FontWeight.Bold, color = Palette.subtle)
            zone?.let { z -> Box(Modifier.clip(CircleShape).background(Palette.zones[(z - 1).coerceIn(0, 4)]).padding(horizontal = (7 * s).dp)) { T("Z$z", 10f, s, weight = FontWeight.Bold, color = Palette.ink) } }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            T(value, 36f, s, weight = FontWeight.Bold)
            unit?.let { T(it, 12f, s, Modifier.padding(start = (4 * s).dp, bottom = (5 * s).dp), FontWeight.Medium, Palette.subtle) }
        }
    }
}

@Composable
private fun Footer(ui: RaceUiState, mood: Mood, s: Float) {
    val r = ui.race
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((10 * s).dp), verticalAlignment = Alignment.Bottom) {
        val label = stringResource(if (ui.course.isBroken) Res.string.race_hard_parts else Res.string.race_end_time)
        val end = when {
            mood == Mood.FINISH -> r.scoredMs?.let { RaceTime.format(it) }
            else -> r.projectedScoredMs?.let { RaceTime.format(it).dropLast(2) }
        }
        T(label, 12f, s, color = Palette.subtle)
        T(end ?: "–", 15f, s, weight = FontWeight.Bold)
        T(stringResource(Res.string.race_time), 12f, s, color = Palette.subtle)
        T(RaceTime.format(r.elapsedMs).let { if (mood == Mood.FINISH) it.dropLast(2) else it.dropLast(2) }, 15f, s, weight = FontWeight.Bold)
    }
}

@Composable
private fun NotFound(ui: RaceUiState, s: Float, onRetry: () -> Unit, onDemo: () -> Unit, modifier: Modifier) {
    Card(modifier, color = Palette.dark, radius = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(stringResource(Res.string.race_not_found, stringResource(if (ui.ergLabel == nl.ergobuddy.ui.workout.ErgLabel.PM5) Res.string.wk_device_pm5 else Res.string.wk_device_rower)), 15, weight = FontWeight.Bold, color = Color.White)
            PillButton(stringResource(Res.string.wk_retry), onRetry, style = ButtonStyle.ACCENT, height = 36.dp)
            PillButton(stringResource(Res.string.wk_use_demo), onDemo, style = ButtonStyle.OUTLINE, height = 36.dp)
        }
    }
}
