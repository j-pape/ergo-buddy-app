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

/**
 * One boat on the water: [courseMetres] is where its bow is along the course. In the standing of a broken 2k ([behindS] not null) the lane shows how many
 * seconds it is behind the fastest on the hard metres instead (0 = the fastest). [sub] is a second line under the name ("9 m te gaan", "+2 s").
 */
data class RaceLane(
    val key: String,
    val label: String,
    val courseMetres: Double,
    val you: Boolean = false,
    val ghost: Boolean = false,
    val colour: Color = Palette.ink,
    val sub: String? = null,
    val behindS: Double? = null,
)

/** The colours of the other boats in a group. */
val RaceBoatColours = listOf(Color(0xFFFF9A4A), Color(0xFFB58CF0), Color(0xFF6FB7FF), Color(0xFF4FD6A6), Color(0xFFF58FB5), Color(0xFFFFD24D), Color(0xFF9AA5F5), Color(0xFF8FD35C))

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
    /** The safe area of the device: the background runs to the edges of the screen, the texts and tiles stay inside this. */
    insets: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
) {
    val mood = mood(ui)
    BoxWithConstraints(modifier.fillMaxSize().background(Palette.bg)) {
        val ld = androidx.compose.ui.unit.LayoutDirection.Ltr
        val inW = maxWidth - insets.calculateLeftPadding(ld) - insets.calculateRightPadding(ld)
        val inH = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding()
        val s = minOf(inW.value / 822f, inH.value / 369f).coerceIn(0.55f, 1.8f)
        val bg = when (mood) { Mood.SPRINT -> Sprint; Mood.EASY -> EasyBg; Mood.FINISH -> FinishBg; Mood.PLAIN -> Palette.bg }
        Box(Modifier.fillMaxSize().background(bg).padding(insets).padding(horizontal = (14 * s).dp, vertical = (10 * s).dp)) {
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
    val target = ui.opponent.kind == RaceOpponent.TARGET
    if (ui.ghostPresent && gap != null) {
        val ahead = (gap.seconds ?: 0.0) >= 0
        // a broken 2k after the first hard part, and the finish: the standing is the time on the hard metres, in seconds
        val useSeconds = (ui.course.isBroken && r.leg >= 1) || mood == Mood.FINISH
        if (useSeconds && gap.seconds != null) {
            val tenths = (abs(gap.seconds!!) * 10).roundToInt()
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                T("${tenths / 10},${tenths % 10}", 42f, s, weight = FontWeight.Bold)
                T(stringResource(if (ahead) (if (target) Res.string.race_secs_ahead_target else Res.string.race_secs_ahead) else (if (target) Res.string.race_secs_behind_target else Res.string.race_secs_behind)), 18f, s, Modifier.padding(bottom = (6 * s).dp), FontWeight.Bold)
            }
            if (ui.course.isBroken && mood != Mood.FINISH) {
                if (mood == Mood.EASY) Pill(stringResource(Res.string.race_hard_only), s) else T(stringResource(Res.string.race_hard_standing), 12f, s, color = Palette.subtle)
            }
        } else if (gap.metres != null) {
            val m = abs(gap.metres!!).roundToInt()
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                T("$m", 42f, s, weight = FontWeight.Bold)
                T("m", 20f, s, Modifier.padding(bottom = (5 * s).dp), FontWeight.Bold)
                T(stringResource(if (ahead) (if (target) Res.string.race_ahead_target else Res.string.race_ahead_ghost) else (if (target) Res.string.race_behind_target else Res.string.race_behind_ghost)), 18f, s, Modifier.padding(bottom = (6 * s).dp), FontWeight.Bold)
            }
            ui.trendMetresPer10s?.takeIf { abs(it) >= 0.1 }?.let { t ->
                val tenths = (abs(t) * 10).roundToInt()
                val text = stringResource(if (t > 0) Res.string.race_gaining else Res.string.race_losing, "${tenths / 10},${tenths % 10}")
                nl.ergobuddy.ui.game.GameMarked(if (t > 0) nl.ergobuddy.ui.game.GameMark.UP else nl.ergobuddy.ui.game.GameMark.DOWN, text, 13f, s, if (t > 0) Color(0xFF0B7A43) else Color(0xFFB3261E))
            }
        }
    } else if (!ui.ghostPresent && mood != Mood.FINISH) {
        r.projectedScoredMs?.let {
            T(stringResource(if (ui.course.isBroken) Res.string.race_hard_parts else Res.string.race_expected_finish), 13f, s, color = Palette.mute)
            T(RaceTime.format(it).dropLast(2), 38f, s, weight = FontWeight.Bold)
        }
    }
}

/** In a group instead of the ghost: the own place, how far to the rower next to this one by name, and whether that is being won or lost. */
@Composable
private fun GroupStatement(line: GroupRaceLine, s: Float) {
    T(stringResource(Res.string.grace_kicker, line.place, line.of), 17f, s, weight = FontWeight.Bold, color = Palette.subtle)
    val rival = line.rival ?: return
    val seconds = line.seconds
    val value = seconds ?: line.metres ?: return
    val shown = if (seconds != null) (abs(seconds) * 10).roundToInt().let { "${it / 10},${it % 10}" } else "${abs(value).roundToInt()}"
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
        T(shown, 42f, s, weight = FontWeight.Bold)
        T(if (seconds != null) "s" else "m", 20f, s, Modifier.padding(bottom = (5 * s).dp), FontWeight.Bold)
        T(stringResource(if (value >= 0) Res.string.grace_ahead else Res.string.grace_behind, rival), 18f, s, Modifier.padding(bottom = (6 * s).dp), FontWeight.Bold)
    }
    if (line.hardOnly) Pill(stringResource(Res.string.race_hard_standing), s)
    else line.trendMetresPer10s?.takeIf { abs(it) >= 0.1 }?.let { t ->
        val tenths = (abs(t) * 10).roundToInt()
        val text = stringResource(if (t > 0) Res.string.race_gaining else Res.string.race_losing, "${tenths / 10},${tenths % 10}")
        nl.ergobuddy.ui.game.GameMarked(if (t > 0) nl.ergobuddy.ui.game.GameMark.UP else nl.ergobuddy.ui.game.GameMark.DOWN, text, 13f, s, if (t > 0) Color(0xFF0B7A43) else Color(0xFFB3261E))
    }
}

@Composable
private fun Pill(text: String, s: Float) {
    Box(Modifier.padding(top = (2 * s).dp).clip(CircleShape).background(Palette.ink).padding(horizontal = (9 * s).dp, vertical = (2 * s).dp)) { T(text, 11f, s, weight = FontWeight.Bold, color = Color.White) }
}

// ---- the water

private const val MAX_LANES = 8

/** What is drawn: a lane, or a row of dots for the boats in between that do not get a lane of their own. */
private sealed interface LaneRow {
    data class OneLane(val lane: RaceLane) : LaneRow
    data class Dots(val lanes: List<RaceLane>) : LaneRow
}

/** With more than [MAX_LANES] boats: the leader (first), you, two neighbours on each side and the last get a lane; the rest are dots in between. */
private fun rowsFor(lanes: List<RaceLane>): List<LaneRow> {
    if (lanes.size <= MAX_LANES) return lanes.map { LaneRow.OneLane(it) }
    val me = lanes.indexOfFirst { it.you }.coerceAtLeast(0)
    val keep = (setOf(0, lanes.lastIndex) + (me - 2..me + 2).filter { it in lanes.indices }).sorted()
    val rows = ArrayList<LaneRow>()
    for ((i, k) in keep.withIndex()) {
        if (i > 0 && k - keep[i - 1] > 1) rows += LaneRow.Dots(lanes.subList(keep[i - 1] + 1, k))
        rows += LaneRow.OneLane(lanes[k])
    }
    return rows
}

/** The boats on their lanes, with the metre marks (or the seconds behind) under them and the finish and start line where they are in view. */
@Composable
private fun Lanes(ui: RaceUiState, lanes: List<RaceLane>, mood: Mood, s: Float, modifier: Modifier) {
    val course = ui.course
    val total = course.totalMetres
    val timeMode = lanes.any { it.behindS != null }
    val own = lanes.firstOrNull { it.you }
    // with other boats the camera follows the own one
    val window = if (timeMode) RaceCamera.timeWindow(lanes.map { it.behindS ?: 0.0 }, own?.behindS ?: 0.0)
    else RaceCamera.window(lanes.map { it.courseMetres }, total, own = own?.courseMetres)
    val rows = rowsFor(lanes)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val axisH = 32f * s
        val dotsRows = rows.count { it is LaneRow.Dots }
        val laneRows = rows.size - dotsRows
        val dotsH = 12f * s
        val gap = 4f * s
        val avail = maxHeight.value - axisH - gap * (rows.size) - dotsRows * dotsH
        val cap = if (laneRows == 1) 150f * s else 104f * s
        val laneH = (avail / laneRows.coerceAtLeast(1)).coerceIn(22f * s, cap)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap.dp)) {
            for (row in rows) when (row) {
                is LaneRow.OneLane -> Lane(row.lane, window, total, laneH, s, timeMode, laneRows == 1, own)
                is LaneRow.Dots -> DotsRow(row.lanes, window, total, dotsH, s, timeMode)
            }
            Axis(window, total, s, timeMode, Modifier.weight(1f))
        }
    }
}

private const val LABEL_FRACTION = 0.16f

/** How long a boat is for its width. */
private const val BOAT_LENGTHS = 4.9f

@Composable
private fun Lane(lane: RaceLane, window: RaceCamera.Window, total: Int, height: Float, s: Float, timeMode: Boolean, alone: Boolean, own: RaceLane?) {
    val at = if (timeMode) -(lane.behindS ?: 0.0) else lane.courseMetres
    // out of the picture: pinned at that edge, with how far away
    val pinnedLeft = !lane.you && at < window.lo
    val pinnedRight = !lane.you && at > window.hi
    val shape = RoundedCornerShape((14 * s).dp)
    val label = lane.label
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(height.dp).clip(shape).background(if (lane.you) Color.White else Water)
            .then(if (lane.you) Modifier.border((2.5 * s).dp, Palette.accent, shape) else Modifier).semantics { contentDescription = label },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val left = size.width * LABEL_FRACTION
            val width = size.width - left
            fun x(m: Double): Float = left + ((m - window.lo) / window.width).toFloat() * width
            if (!lane.you) wave(left, size.width, size.height * 0.84f)
            if (!timeMode) {
                val finishX = x(total.toDouble())
                if (finishX in left..size.width) chequered(finishX, size.height)
                val startX = x(0.0)
                if (startX in left..size.width) drawLine(Palette.ink, Offset(startX, 0f), Offset(startX, size.height), strokeWidth = 1.6f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 5f * density)))
            }
            val hull = minOf(size.height * (if (alone) 0.3f else 0.4f), 22f * density * (if (alone) 1.5f else 1f))
            val bow = when {
                pinnedLeft -> left + hull * BOAT_LENGTHS + 4f * density
                pinnedRight -> size.width - 6f * density
                else -> x(at)
            }
            boat(bow, size.height / 2, hull, lane)
        }
        if ((pinnedLeft || pinnedRight) && own != null) {
            val boat = minOf(height * (if (alone) 0.3f else 0.4f), 22f * (if (alone) 1.5f else 1f)) * BOAT_LENGTHS
            val away = abs((if (timeMode) -(own.behindS ?: 0.0) else own.courseMetres) - at).roundToInt()
            val words = stringResource(
                if (pinnedLeft) (if (timeMode) Res.string.grace_pinned_behind_s else Res.string.grace_pinned_behind)
                else if (timeMode) Res.string.grace_pinned_ahead_s else Res.string.grace_pinned_ahead,
                away,
            )
            val where = if (pinnedLeft) Modifier.align(Alignment.CenterStart).padding(start = maxWidth * LABEL_FRACTION + (boat + 12f).dp)
            else Modifier.align(Alignment.CenterEnd).padding(end = (boat + 14f).dp)
            Box(where.clip(CircleShape).background(Palette.ink).padding(horizontal = (8 * s).dp, vertical = (1 * s).dp)) { T(words, 11f, s, weight = FontWeight.Bold, color = Color.White) }
        }
        val tight = height < 58f * s
        if (height < 40f * s) {
            // a very low lane: the name and the second line next to each other
            Row(Modifier.align(Alignment.CenterStart).padding(start = (8 * s).dp), horizontalArrangement = Arrangement.spacedBy((4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                T(label, 11f, s, weight = FontWeight.Bold, color = if (lane.ghost) Palette.subtle else Palette.ink)
            }
        } else Column(Modifier.align(Alignment.CenterStart).padding(start = (10 * s).dp)) {
            T(label, if (tight) 13f else 15f, s, weight = FontWeight.Bold, color = if (lane.ghost) Palette.subtle else Palette.ink)
            lane.sub?.let { T(it, if (tight) 10f else 11f, s, weight = FontWeight.Medium, color = Palette.subtle) }
        }
    }
}

private fun DrawScope.wave(from: Float, to: Float, y: Float) {
    val p = Path()
    var px = from
    p.moveTo(px, y)
    val w = (to - from) * 0.08f
    while (px < to) { p.relativeCubicTo(w * 0.33f, -size.height * 0.07f, w * 0.66f, size.height * 0.07f, w, 0f); px += w }
    drawPath(p, WaterLine, style = Stroke(width = 1.4f * density))
}

@Composable
private fun DotsRow(lanes: List<RaceLane>, window: RaceCamera.Window, total: Int, height: Float, s: Float, timeMode: Boolean) {
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val left = size.width * LABEL_FRACTION
        val width = size.width - left
        for (l in lanes) {
            val pos = if (timeMode) -(l.behindS ?: 0.0) else l.courseMetres
            val x = left + ((pos - window.lo) / window.width).toFloat() * width
            drawCircle(l.colour, 3.2f * density * s.coerceAtLeast(0.8f), Offset(x.coerceIn(left, size.width), size.height / 2))
        }
    }
}

private fun DrawScope.chequered(x: Float, h: Float) {
    val cell = 6f * density
    val rows = (h / cell).toInt() + 1
    for (r in 0 until rows) for (c in 0 until 2) {
        drawRect(if ((r + c) % 2 == 0) Palette.ink else Color.White, Offset(x - cell + c * cell, r * cell), Size(cell, cell))
    }
}

/**
 * A single scull from above with its bow at [bowX]: a long slim hull, the rower, and two oars that start at the boat (an arm to the outrigger, then the
 * blade). The ghost is dashed. [h] is the width of the hull.
 */
private fun DrawScope.boat(bowX: Float, cy: Float, h: Float, lane: RaceLane) {
    val len = h * BOAT_LENGTHS
    val x0 = bowX - len
    val hull = Path().apply {
        moveTo(x0, cy)
        cubicTo(x0 + len * 0.2f, cy - h * 0.5f, x0 + len * 0.78f, cy - h * 0.5f, bowX, cy)
        cubicTo(x0 + len * 0.78f, cy + h * 0.5f, x0 + len * 0.2f, cy + h * 0.5f, x0, cy)
        close()
    }
    val ink = Palette.ink
    val oar = if (lane.ghost) Color(0xFFB9B4CF) else OarColour
    // the oars: an arm from the boat out and back, the blade across its end
    val ox = x0 + len * 0.47f
    for (side in listOf(-1f, 1f)) {
        val from = Offset(ox + h * 0.12f, cy + side * h * 0.4f)
        val to = Offset(ox - h * 0.25f, cy + side * h * 1.05f)
        drawLine(ink, from, to, strokeWidth = 1.6f * density, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(oar, Offset(to.x - h * 0.4f, to.y), Offset(to.x + h * 0.45f, to.y), strokeWidth = 3.8f * density * (h / (22f * density)).coerceIn(0.6f, 1.4f), cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
    if (lane.ghost) {
        drawPath(hull, Color(0xFFCFCADE))
        drawPath(hull, ink, style = Stroke(width = 1.6f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * density, 3f * density))))
    } else {
        // the own boat is always the dark one, as in the design, whatever colour the lane has
        drawPath(hull, if (lane.you) ink else lane.colour)
        drawPath(hull, if (lane.you) Palette.accent else ink, style = Stroke(width = (if (lane.you) 2.4f else 1.6f) * density))
    }
    val rx = x0 + len * 0.52f
    drawCircle(Color(0xFFFFF1DE), h * 0.27f, Offset(rx, cy))
    drawCircle(ink, h * 0.27f, Offset(rx, cy), style = Stroke(width = 1.3f * density))
    if (!lane.ghost) {
        for (i in 0..1) {
            val cx = x0 - h * 0.45f - i * h * 0.5f
            val p = Path().apply { moveTo(cx, cy - h * 0.5f); lineTo(cx + h * 0.45f, cy); lineTo(cx, cy + h * 0.5f) }
            drawPath(p, ChevronBlue, style = Stroke(width = 1.8f * density), alpha = if (i == 0) 0.95f else 0.55f)
        }
    }
}

@Composable
private fun Axis(window: RaceCamera.Window, total: Int, s: Float, timeMode: Boolean, modifier: Modifier) {
    val every = if (timeMode) 5 else RaceCamera.tickEvery(window)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val left = maxWidth * LABEL_FRACTION
        val width = maxWidth - left
        val labelW = 52.dp
        fun at(v: Double): androidx.compose.ui.unit.Dp = left + width * ((v - window.lo) / window.width).toFloat()
        if (timeMode) {
            var behind = 0
            while (-behind >= window.lo) {
                val x = at(-behind.toDouble())
                val text = if (behind == 0) stringResource(Res.string.race_fastest) else "+$behind s"
                Mark(x, text, behind == 0, maxWidth, labelW, s)
                behind += every
            }
        } else {
            var m = (ceil(window.lo / every) * every).toInt()
            while (m <= window.hi) {
                if (m in 0..total) Mark(at(m.toDouble()), if (m == total) stringResource(Res.string.race_finish) else "$m", m == total, maxWidth, labelW, s)
                m += every
            }
        }
    }
}

/** A mark under the lanes with its label; a label that would run out of the picture is kept inside it, whole (right-aligned near the edge). */
@Composable
private fun Mark(x: androidx.compose.ui.unit.Dp, text: String, bold: Boolean, maxWidth: androidx.compose.ui.unit.Dp, labelW: androidx.compose.ui.unit.Dp, s: Float) {
    val start = (x - labelW / 2).coerceIn(0.dp, (maxWidth - labelW).coerceAtLeast(0.dp))
    Box(Modifier.padding(start = start).width(labelW)) {
        Box(Modifier.padding(start = (x - start).coerceIn(0.dp, labelW)).width(1.5.dp).height((5 * s).dp).background(Palette.mute))
        T(text, 11f, s, Modifier.padding(top = (6 * s).dp).fillMaxWidth(), if (bold) FontWeight.Bold else FontWeight.Medium, Palette.subtle, align = if (x - start > labelW * 0.75f) TextAlign.End else if (x - start < labelW * 0.25f) TextAlign.Start else TextAlign.Center)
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
    // without a heart rate the two tiles that are left get the room and larger numerals
    val big = if (ui.hasHeartRate) 58f else 74f
    Column(modifier, verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
        Tile(stringResource(if (finished) Res.string.race_split_avg else Res.string.race_split), r.splitSec?.roundToInt()?.let { formatSplit(it) } ?: "–", null, big, s, Modifier.weight(1f))
        Tile(stringResource(Res.string.race_spm), r.spm?.roundToInt()?.toString() ?: "–", stringResource(Res.string.race_spm_unit), big, s, Modifier.weight(1f))
        if (ui.hasHeartRate) Tile(stringResource(Res.string.race_hr), ui.heartRate?.toString() ?: "–", stringResource(Res.string.race_hr_unit), big, s, Modifier.weight(1f), zone = ui.heartRateZone)
    }
}

@Composable
private fun Tile(label: String, value: String, unit: String?, numeral: Float, s: Float, modifier: Modifier, zone: Int? = null) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape((16 * s).dp)).background(Color.White).padding(horizontal = (12 * s).dp, vertical = (6 * s).dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            T(label, 11f, s, weight = FontWeight.Bold, color = Palette.subtle)
            zone?.let { z -> Box(Modifier.clip(CircleShape).background(Palette.zones[(z - 1).coerceIn(0, 4)]).padding(horizontal = (8 * s).dp)) { T("Z$z", 11f, s, weight = FontWeight.Bold, color = Palette.ink) } }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            T(value, numeral, s, weight = FontWeight.Bold)
            unit?.let { T(it, 15f, s, Modifier.padding(start = (5 * s).dp, bottom = (8 * s).dp), FontWeight.Medium, Palette.subtle) }
        }
        if (zone != null) ZoneBar(zone, s)
    }
}

/** The five heart rate zones as a bar with a marker in the current one. */
@Composable
private fun ZoneBar(zone: Int, s: Float) {
    Canvas(Modifier.fillMaxWidth().height((20 * s).dp)) {
        val gap = 4f * density
        val seg = (size.width - gap * 4) / 5
        val h = 9f * density * s
        val y = size.height / 2
        for (i in 0 until 5) drawRoundRect(Palette.zones[i].copy(alpha = if (i == zone - 1) 1f else 0.55f), Offset(i * (seg + gap), y - h / 2), Size(seg, h), CornerRadius(h / 2))
        val mx = (zone - 1) * (seg + gap) + seg * 0.6f
        drawLine(Color.White, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 6f * density, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(Palette.ink, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 3.4f * density, cap = androidx.compose.ui.graphics.StrokeCap.Round)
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
