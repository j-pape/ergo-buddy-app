package nl.ergobuddy.ui.bingo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.drawText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.bingo.BingoDrum
import nl.ergobuddy.core.bingo.BingoPhase
import nl.ergobuddy.core.bingo.BingoStroke
import nl.ergobuddy.core.group.BingoDraw
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameHoldButton
import nl.ergobuddy.ui.game.GameMark
import nl.ergobuddy.ui.game.GameMarkIcon
import nl.ergobuddy.ui.game.GameMarked
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private val Paper = Color(0xFFFFF0DC)

/** The paper colour of the Bingo screens: the route paints it to the edges of the screen, behind the safe area. */
internal val BingoPaper = Paper
private val Mute = Color(0xFF5F5A7E)
private val Good = Color(0xFF0E7C45)
private val Warn = Color(0xFFB4561C)
private val Arrow = Color(0xFFFF9A4A)
private val Ink = Color(0xFF1F1B3D)

/** "2:12" for 132 s. */
internal fun splitText(sec: Int): String = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/** The moments of the rest of 30 s, in seconds from its start (designs/bingo/definitief/README.md). */
internal object RestTimes {
    const val STAND_END = 8.0
    const val DRAW1_END = 14.0
    const val DRAW2_END = 20.0
    const val MOVE_S = 0.8
}

@Composable
private fun At(x: Float, y: Float, s: Float, content: @Composable () -> Unit) {
    Box(Modifier.offset((x * s).dp, (y * s).dp)) { content() }
}

@Composable
private fun Card(x: Float, y: Float, w: Float, h: Float, s: Float, content: @Composable () -> Unit) {
    Box(
        Modifier.offset((x * s).dp, (y * s).dp).size((w * s).dp, (h * s).dp).shadow((3 * s).dp, RoundedCornerShape((16 * s).dp)).clip(RoundedCornerShape((16 * s).dp))
            .background(Color.White),
    ) { content() }
}

/**
 * The standing of a group in the rest, in the design size of 700 x 330: large while it is the news (with the own round next to it), [compact] on the
 * left while the tombola draws.
 */
fun interface GroupStanding {
    @Composable
    fun Show(compact: Boolean, round: Int, ownRoundPoints: Int, s: Float)
}

/**
 * The Bingo screen from the countdown to the end: the round (a cross with an arrow, the target and the figures of the moment) and the rest with the tombola.
 * Everything is placed in the design size 700 x 330 and scaled; the text does not follow the size of the system text (the screen is read at a glance).
 */
@Composable
fun BingoScreen(
    ui: BingoUi,
    now: () -> Long?,
    onStop: () -> Unit,
    onToggleVoice: () -> Unit = {},
    onUseDemo: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    standing: GroupStanding? = null,
) {
    val density = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        BoxWithConstraints(modifier.fillMaxSize().background(Paper)) {
            val s = min(maxWidth.value / 700f, maxHeight.value / 330f)
            Box(Modifier.size((700 * s).dp, (330 * s).dp).align(Alignment.Center)) {
                val st = ui.state
                when {
                    ui.phase == BingoUiPhase.COUNTDOWN -> Countdown(ui, s)
                    st.phase == BingoPhase.REST -> Rest(ui, s, now, standing)
                    else -> Round(ui, s, now)
                }
                At(512f, 8f, s) {
                    Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp), verticalAlignment = Alignment.Top) {
                        nl.ergobuddy.ui.game.GameVoiceButton(ui.voiceOn, s, onToggleVoice)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            GameHoldButton(stringResource(Res.string.bingo_stop), s, onStop)
                            GameText(stringResource(Res.string.bingo_stop_hold), 11f, s, color = Mute)
                        }
                    }
                }
                if (ui.notFound) NotFound(ui, s, onRetry, onUseDemo)
            }
        }
    }
}

@Composable
private fun NotFound(ui: BingoUi, s: Float, onRetry: () -> Unit, onDemo: () -> Unit) {
    val what = stringResource(if (ui.ergLabel == nl.ergobuddy.ui.workout.ErgLabel.PM5) Res.string.wk_device_pm5 else Res.string.wk_device_rower)
    Box(Modifier.fillMaxSize().padding(start = (48 * s).dp, top = (100 * s).dp), contentAlignment = Alignment.TopStart) {
        Column(Modifier.clip(RoundedCornerShape((16 * s).dp)).background(Palette.dark).padding((14 * s).dp), verticalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            GameText(stringResource(Res.string.race_not_found, what), 18f, s, weight = FontWeight.Bold, color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_retry), onRetry, style = nl.ergobuddy.ui.components.ButtonStyle.ACCENT, height = 34.dp)
                nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.wk_use_demo), onDemo, style = nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 34.dp)
            }
        }
    }
}

// ---- the countdown before round 1

@Composable
private fun Countdown(ui: BingoUi, s: Float) {
    val target = ui.state.target ?: return
    if (ui.explain) { Explain(ui, target, s); return }
    At(48f, 18f, s) { GameText(stringResource(Res.string.bingo_get_ready), 20f, s, weight = FontWeight.Bold, color = Mute) }
    ui.countdownSec?.let { At(48f, 46f, s) { GameText(it.toString(), 64f, s, weight = FontWeight.Bold, color = Palette.high) } }
    At(150f, 70f, s) { GameText(stringResource(Res.string.bingo_target_for, 1), 18f, s, weight = FontWeight.Bold, color = Mute) }
    TargetBoxes(target, 150f, 100f, 200f, 110f, s, 54f)
    At(150f, 224f, s) { GameText(stringResource(Res.string.bingo_exact_is_bingo), 14f, s, color = Mute) }
    Tiles(ui, s, showStreak = false)
}

@Composable
private fun TargetBoxes(t: BingoTarget, x: Float, y: Float, w: Float, h: Float, s: Float, digits: Float) {
    for ((i, pair) in listOf(
        Triple(stringResource(Res.string.bingo_split_box), splitText(t.splitSec), 0),
        Triple(stringResource(Res.string.bingo_rate_box), t.spm.toString(), 1),
    ).withIndex()) {
        val (head, value, _) = pair
        Box(
            Modifier.offset(((x + i * (w + 16)) * s).dp, (y * s).dp).size((w * s).dp, (h * s).dp).clip(RoundedCornerShape((16 * s).dp)).background(Color.White)
                .border((3 * s).dp, Color(0xFFDDD0B4), RoundedCornerShape((16 * s).dp)),
        ) {
            GameText(head, 14f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding((12 * s).dp))
            GameText(value, digits, s, weight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd).padding((12 * s).dp))
        }
    }
}

@Composable
private fun Explain(ui: BingoUi, target: BingoTarget, s: Float) {
    At(24f, 8f, s) { GameText(stringResource(Res.string.bingo_how_title), 24f, s, weight = FontWeight.Bold) }
    At(250f, 14f, s) { GameText(stringResource(Res.string.bingo_how_begins, ui.countdownSec ?: 0), 14f, s, color = Mute) }
    val titles = listOf(Res.string.bingo_how_1, Res.string.bingo_how_2, Res.string.bingo_how_3)
    val captions = listOf(Res.string.bingo_how_1_note, Res.string.bingo_how_2_note, Res.string.bingo_how_3_note)
    for (i in 0 until 3) {
        val x = 24f + i * 216f
        Card(x, 48f, 204f, 266f, s) {
            Box(Modifier.fillMaxSize().padding((12 * s).dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size((26 * s).dp).clip(CircleShape).background(Ink), contentAlignment = Alignment.Center) { GameText((i + 1).toString(), 14f, s, weight = FontWeight.Bold, color = Color.White) }
                    GameText(stringResource(titles[i]), 16f, s, weight = FontWeight.Bold, maxLines = 2)
                }
                Canvas(Modifier.align(Alignment.Center).size((176 * s).dp, (110 * s).dp)) {
                    val u = s * density
                    when (i) {
                        0 -> {
                            drawCircle(Arrow, 34 * u, Offset(44 * u, 55 * u)); drawCircle(Ink, 34 * u, Offset(44 * u, 55 * u), style = Stroke(3 * u))
                            drawCircle(Color(0xFF8CC8FF), 34 * u, Offset(130 * u, 55 * u)); drawCircle(Ink, 34 * u, Offset(130 * u, 55 * u), style = Stroke(3 * u))
                        }
                        1 -> {
                            drawLine(Ink, Offset(8 * u, 55 * u), Offset(168 * u, 55 * u), strokeWidth = 3 * u); drawLine(Ink, Offset(88 * u, 4 * u), Offset(88 * u, 106 * u), strokeWidth = 3 * u)
                            drawCircle(Color(0xFFBFE8CF), 14 * u, Offset(88 * u, 55 * u)); drawCircle(Good, 14 * u, Offset(88 * u, 55 * u), style = Stroke(3 * u))
                            drawLine(Arrow, Offset(40 * u, 85 * u), Offset(70 * u, 66 * u), strokeWidth = 6 * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                            drawCircle(Arrow, 9 * u, Offset(36 * u, 88 * u)); drawCircle(Ink, 9 * u, Offset(36 * u, 88 * u), style = Stroke(2.5f * u))
                        }
                        else -> for (k in 0 until 3) { drawCircle(Color(0xFFFFC84A), 26 * u, Offset((30 + k * 58) * u, 55 * u)); drawCircle(Ink, 26 * u, Offset((30 + k * 58) * u, 55 * u), style = Stroke(3 * u)) }
                    }
                }
                Box(Modifier.align(Alignment.Center).size((176 * s).dp, (110 * s).dp)) {
                    when (i) {
                        0 -> { Centered(10f, 68f, s) { GameText(splitText(target.splitSec), 17f, s, weight = FontWeight.Bold) }; Centered(96f, 68f, s) { GameText(target.spm.toString(), 20f, s, weight = FontWeight.Bold) } }
                        2 -> for (k in 0 until 3) Centered(4f + k * 58f, 52f, s) { GameText("+" + (k + 1), 20f, s, weight = FontWeight.Bold) }
                        else -> {}
                    }
                }
                GameText(stringResource(captions[i]), 14f, s, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.align(Alignment.BottomStart))
            }
        }
    }
}

/** [content] centred in a box of [w] design units wide at [x], on the height of the balls of the explanation. */
@Composable
private fun Centered(x: Float, w: Float, s: Float, content: @Composable () -> Unit) {
    Box(Modifier.offset((x * s).dp, (30 * s).dp).size((w * s).dp, (50 * s).dp), contentAlignment = Alignment.Center) { content() }
}

// ---- the round

@Composable
private fun Round(ui: BingoUi, s: Float, now: () -> Long?) {
    val st = ui.state
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(ui.flash?.seq) { while (ui.flash != null) androidx.compose.runtime.withFrameNanos { frame = it } }
    frame.let { }
    val t = now() ?: 0L
    val target = st.target ?: return
    val last = st.lastStroke
    // the words and the arrow change per stroke only: they come from the last judged stroke, not from the value that floats between strokes
    val miss = last?.miss
    At(150f, 8f, s) {
        Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            Row(Modifier.width((100 * s).dp)) {
                GameText(stringResource(Res.string.bingo_split_head), 12f, s, weight = FontWeight.Bold, color = Mute)
                GameText(" " + stringResource(Res.string.bingo_split_unit), 12f, s, color = Mute, maxLines = 1)
            }
            Row {
                GameText(stringResource(Res.string.bingo_rate_head), 13f, s, weight = FontWeight.Bold, color = Mute)
                GameText(" " + stringResource(Res.string.bingo_rate_unit), 13f, s, color = Mute)
            }
        }
    }
    At(48f, 42f, s) { GameText(stringResource(Res.string.bingo_asked), 14f, s, weight = FontWeight.Bold, color = Mute) }
    At(150f, 24f, s) { Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) { Fig(splitText(target.splitSec), 40f, s, Ink, 100f); Fig(target.spm.toString(), 40f, s, Ink, 56f) } }
    Box(Modifier.offset((48 * s).dp, (72 * s).dp).size((230 * s).dp, (2 * s).dp).background(Color(0xFFE5D9C2)))
    At(48f, 92f, s) { GameText(stringResource(Res.string.bingo_you), 15f, s, weight = FontWeight.Bold) }
    val splitOk = last?.let { it.splitSec == target.splitSec }
    val rateOk = last?.let { it.spm == target.spm }
    At(150f, 76f, s) {
        Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            Fig(last?.splitSec?.let(::splitText) ?: "–", 40f, s, if (splitOk == true) Good else Warn, 100f)
            Fig(last?.spm?.toString() ?: "–", 40f, s, if (rateOk == true) Good else Warn, 56f)
        }
    }
    Words(forceWords(miss, last), 48f, 128f, miss?.forceBig == false || miss == null, s, last != null && miss == null && last.hit || (last != null && miss != null && miss.force == 0))
    Words(rateWords(miss, last), 167f, 128f, true, s, last != null && (miss == null && last.hit || miss != null && miss.rate == 0))
    At(48f, 206f, s) { GameText(stringResource(Res.string.bingo_time_caps), 11f, s, weight = FontWeight.Bold, color = Mute) }
    At(48f, 216f, s) { GameText(clock(st.msLeftInPhase), 40f, s, weight = FontWeight.Bold, color = if (st.msLeftInPhase <= 10_000) Palette.high else Ink) }
    At(150f, 232f, s) { GameText(stringResource(Res.string.bingo_round_of, st.round, 5), 15f, s, weight = FontWeight.Bold, color = Mute) }
    At(48f, 270f, s) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFEDE6D8)).padding(horizontal = (12 * s).dp, vertical = (5 * s).dp)) {
            GameText(stringResource(Res.string.bingo_level_now, levelName(ui)), 14f, s, weight = FontWeight.Bold, color = Mute)
        }
    }
    Cross(last, target, miss, s, ui.flash?.takeIf { it.bingo && st.streak == it.streak && t - it.atMs in 0..BURST_MS }?.let { it.streak to (t - it.atMs) / BURST_MS.toFloat() })
    // the stamp of a bingo grows with the row; a broken row says so for a moment
    ui.flash?.let { f ->
        val age = t - f.atMs
        if (f.bingo && st.streak == f.streak && age in 0..BURST_MS) {
            val size = 13f + 1f * min(f.streak, 4)
            val text = if (f.streak <= 1) stringResource(Res.string.bingo_bingo_1, f.points) else stringResource(Res.string.bingo_bingo_n, f.streak)
            Box(Modifier.offset((48 * s).dp, (176 * s).dp).width((232 * s).dp).clip(RoundedCornerShape((10 * s).dp)).background(Color(0xFFD5F2E3)).border((3 * s).dp, Good, RoundedCornerShape((10 * s).dp)).padding(horizontal = (10 * s).dp, vertical = (2 * s).dp)) {
                GameText(text, size, s, weight = FontWeight.Bold, color = Good)
            }
        } else if (!f.bingo && st.streak == 0 && last?.hit == false && age in 0..BROKEN_MS) {
            Box(Modifier.offset((48 * s).dp, (176 * s).dp).clip(RoundedCornerShape((10 * s).dp)).background(Color(0xFFFFE2BD)).padding(horizontal = (12 * s).dp, vertical = (5 * s).dp)) {
                GameText(stringResource(Res.string.bingo_row_broken, f.brokenFrom), 18f, s, weight = FontWeight.Bold, color = Warn)
            }
        }
    }
    if (last == null) At(300f, 284f, s) { GameText(stringResource(Res.string.bingo_wait_stroke), 16f, s, color = Mute) }
    Tiles(ui, s, showStreak = true)
}

@Composable
private fun Fig(text: String, size: Float, s: Float, color: Color, w: Float) {
    Box(Modifier.width((w * s).dp)) { GameText(text, size, s, weight = FontWeight.Bold, color = color) }
}

@Composable
private fun levelName(ui: BingoUi): String = stringResource(
    when (ui.level) {
        nl.ergobuddy.core.group.BingoLevel.EASY -> Res.string.bingo_level_easy
        nl.ergobuddy.core.group.BingoLevel.MEDIUM -> Res.string.bingo_level_medium
        nl.ergobuddy.core.group.BingoLevel.HARD -> Res.string.bingo_level_hard
    },
)

private fun clock(ms: Long): String { val sec = ((ms + 999) / 1000).toInt(); return "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}" }

/** The words of the force box: null before the first stroke (an empty box). */
@Composable
private fun forceWords(miss: nl.ergobuddy.core.bingo.BingoMiss?, last: BingoStroke?): String? {
    if (last == null) return null
    if (miss == null || miss.force == 0) return stringResource(Res.string.bingo_force_ok)
    return stringResource(
        when {
            miss.force > 0 && !miss.forceBig -> Res.string.bingo_force_more_little
            miss.force > 0 -> Res.string.bingo_force_more_much
            !miss.forceBig -> Res.string.bingo_force_less_little
            else -> Res.string.bingo_force_less_much
        },
    )
}

@Composable
private fun rateWords(miss: nl.ergobuddy.core.bingo.BingoMiss?, last: BingoStroke?): String? {
    if (last == null) return null
    if (miss == null || miss.rate == 0) return stringResource(Res.string.bingo_rate_ok)
    return stringResource(
        when {
            miss.rate > 0 && !miss.rateBig -> Res.string.bingo_rate_faster_little
            miss.rate > 0 -> Res.string.bingo_rate_faster_much
            !miss.rateBig -> Res.string.bingo_rate_calmer_little
            else -> Res.string.bingo_rate_calmer_much
        },
    )
}

@Composable
private fun Words(text: String?, x: Float, y: Float, unused: Boolean, s: Float, ok: Boolean) {
    val border = if (text == null) Color(0xFFDDD0B4) else if (ok) Good else Color(0xFFD08A00)
    val bg = if (text == null) Color.Transparent else if (ok) Color(0xFFD5F2E3) else Color(0xFFFFE2BD)
    Box(
        Modifier.offset((x * s).dp, (y * s).dp).size((112 * s).dp, (44 * s).dp).clip(RoundedCornerShape((14 * s).dp)).background(bg).border((2 * s).dp, border, RoundedCornerShape((14 * s).dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (text != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp), modifier = Modifier.padding(horizontal = (6 * s).dp)) {
                if (ok) GameMarkIcon(GameMark.CHECK, (14 * s).dp, Good)
                Box(Modifier.width(((if (ok) 74 else 94) * s).dp)) {
                    nl.ergobuddy.ui.components.Txt(
                        text, modifier = Modifier.fillMaxWidth(), weight = FontWeight.Bold, color = if (ok) Good else Warn, align = TextAlign.Center, maxLines = 2, lineHeight = 1.05f, sizeSp = 15f * s,
                    )
                }
            }
        }
    }
}

/** The cross: 84 dp per second or stroke from the middle, the dot of the last stroke (and two fainter ones before), the arrow from the dot to the middle. */
@Composable
private fun Cross(last: BingoStroke?, target: BingoTarget, miss: nl.ergobuddy.core.bingo.BingoMiss?, s: Float, burst: Pair<Int, Float>?) {
    Canvas(Modifier.fillMaxSize()) {
        val u = s * density
        val cx = 390 * u; val cy = 141 * u
        val line = Ink
        drawLine(line, Offset(cx - 103 * u, cy), Offset(cx + 103 * u, cy), strokeWidth = 3 * u)
        drawLine(line, Offset(cx, cy - 86 * u), Offset(cx, cy + 97 * u), strokeWidth = 3 * u)
        val hit = last?.hit == true
        val lastSplit = last?.splitSec
        val lastRate = last?.spm
        if (lastSplit != null && lastRate != null && !hit) {
            val dx = (-(lastSplit - target.splitSec) * 84f).coerceIn(-100f, 100f)
            val dy = ((target.spm - lastRate) * 84f).coerceIn(-76f, 88f)
            val d = sqrt(dx * dx + dy * dy)
            val px = cx + dx * u; val py = cy + dy * u
            val ux = -dx / d; val uy = -dy / d
            val tailX = px + ux * 12 * u; val tailY = py + uy * 12 * u
            val headX = cx - ux * (-27 * u) * -1
            // the arrow runs from the dot to the circle in the middle
            val endX = cx + (-ux) * 0f + dx * u * (27f / d) ; val endY = cy + dy * u * (27f / d)
            drawLine(Arrow, Offset(tailX, tailY), Offset(endX, endY), strokeWidth = 9 * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val ang = atan2(endY - tailY, endX - tailX)
            val a1 = ang + 2.6f; val a2 = ang - 2.6f
            val hl = 16 * u
            drawLine(Arrow, Offset(endX, endY), Offset(endX + kotlin.math.cos(a1) * hl, endY + kotlin.math.sin(a1) * hl), strokeWidth = 9 * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(Arrow, Offset(endX, endY), Offset(endX + kotlin.math.cos(a2) * hl, endY + kotlin.math.sin(a2) * hl), strokeWidth = 9 * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(Arrow, 7.5f * u, Offset(px, py))
            drawCircle(Ink, 7.5f * u, Offset(px, py), style = Stroke(3 * u))
        }
        if (burst != null) {
            // the burst of a bingo: rays that grow with the row and fade out
            val (row, p) = burst
            val rays = 8 + min(row, 6)
            val grow = 1f - (1f - min(1f, p * 2.2f)).let { it * it }
            val len = (22 + 8 * min(row, 6)) * u * grow
            val a = (1f - p).coerceIn(0f, 1f)
            for (k in 0 until rays) {
                val ang = 2 * 3.1415927f * k / rays + 0.2f
                val c = if (k % 2 == 0) Color(0xFFFFC84A) else Arrow
                drawLine(c.copy(alpha = a), Offset(cx + kotlin.math.cos(ang) * 31 * u, cy + kotlin.math.sin(ang) * 31 * u), Offset(cx + kotlin.math.cos(ang) * (31 * u + len), cy + kotlin.math.sin(ang) * (31 * u + len)), strokeWidth = 6 * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        drawCircle(if (hit) Color(0xFFD5F2E3) else Color(0xFFFFF0DC), 27 * u, Offset(cx, cy))
        drawCircle(Good, 27 * u, Offset(cx, cy), style = Stroke(3.5f * u))
    }
    // the target in the circle
    Box(Modifier.offset((363 * s).dp, (114 * s).dp).size((54 * s).dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GameText(splitText(target.splitSec), 14f, s, weight = FontWeight.Bold, color = Good)
            GameText(target.spm.toString(), 14f, s, weight = FontWeight.Bold, color = Good)
        }
    }
    At(338f, 36f, s) { GameMarked(GameMark.UP, stringResource(Res.string.bingo_end_faster), 13f, s) }
    At(262f, 240f, s) { GameMarked(GameMark.LEFT, stringResource(Res.string.bingo_end_less), 13f, s) }
    At(406f, 240f, s) { GameMarked(GameMark.RIGHT, stringResource(Res.string.bingo_end_more), 13f, s, markFirst = false) }
    At(334f, 259f, s) { GameMarked(GameMark.DOWN, stringResource(Res.string.bingo_end_calmer), 13f, s) }
}

@Composable
private fun Tiles(ui: BingoUi, s: Float, showStreak: Boolean) {
    val st = ui.state
    if (showStreak) {
        Card(503f, 50f, 190f, 78f, s) {
            Box(Modifier.fillMaxSize().padding((8 * s).dp)) {
                Column {
                    GameText(stringResource(Res.string.bingo_streak_caps), 11f, s, weight = FontWeight.Bold, color = Mute)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        GameText(st.streak.toString(), 28f, s, weight = FontWeight.Bold)
                        GameText(stringResource(Res.string.bingo_in_a_row), 13f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (4 * s).dp))
                    }
                    if (st.streak == 0) GameText(stringResource(Res.string.bingo_start_again), 11f, s, color = Mute)
                }
            }
        }
        Card(503f, 135f, 190f, 80f, s) {
            Box(Modifier.fillMaxSize().padding((8 * s).dp)) {
                Column {
                    GameText(stringResource(Res.string.bingo_points_caps), 11f, s, weight = FontWeight.Bold, color = Mute)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        GameText(st.points.toString(), 28f, s, weight = FontWeight.Bold)
                        GameText(stringResource(Res.string.bingo_this_round), 13f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (4 * s).dp))
                    }
                    GameText(stringResource(Res.string.bingo_total_line, ui.totalPoints + st.points), 11f, s, color = Mute)
                }
            }
        }
    }
    Card(503f, 221f, 190f, 80f, s) {
        Box(Modifier.fillMaxSize().padding((10 * s).dp)) {
            GameText(stringResource(Res.string.bingo_hr_caps), 12f, s, weight = FontWeight.Bold, color = Mute)
            ui.heartRateZone?.let { z ->
                Box(Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(Palette.zones[(z - 1).coerceIn(0, 4)]).padding(horizontal = (8 * s).dp, vertical = (2 * s).dp)) {
                    GameText("Z$z", 11f, s, weight = FontWeight.Bold)
                }
            }
            if (ui.heartRate == null) GameText(stringResource(Res.string.bingo_no_band), 12f, s, color = Mute, modifier = Modifier.align(Alignment.CenterStart), maxLines = 2)
            else Column(Modifier.align(Alignment.BottomStart)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    GameText(ui.heartRate.toString(), 34f, s, weight = FontWeight.Bold)
                    GameText(stringResource(Res.string.bingo_bpm), 13f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding(bottom = (4 * s).dp))
                }
                ZoneBar(ui.heartRateZone, ui.heartRateBar, s, 160f)
            }
        }
    }
}

@Composable
private fun ZoneBar(zone: Int?, position: Float?, s: Float, w: Float) {
    Box(Modifier.width((w * s).dp).height((10 * s).dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy((3 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            for (z in 1..5) {
                val on = z == zone
                Box(Modifier.weight(1f).height(((if (on) 9 else 5) * s).dp).clip(RoundedCornerShape(50)).background(Palette.zones[z - 1].copy(alpha = if (on) 1f else .45f)))
            }
        }
        if (position != null) Box(Modifier.offset(x = (w * s * position.coerceIn(0f, 1f) - 1 * s).dp).width((2 * s).dp).height((10 * s).dp).background(Ink))
    }
}

// ---- the rest

@Composable
private fun Rest(ui: BingoUi, s: Float, now: () -> Long?, standing: GroupStanding?) {
    val st = ui.state
    val next = st.target
    val into = st.msInPhase / 1000.0
    val seconds = ((st.msLeftInPhase + 999) / 1000).toInt()
    // a frame clock for the drum: the simulation is moved to the time of the screen
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) androidx.compose.runtime.withFrameNanos { frame = it } }
    Ring(seconds, 30, s)
    if (next == null) return
    val drawn1 = into >= RestTimes.STAND_END
    val showStand = into < RestTimes.DRAW2_END
    if (into < RestTimes.STAND_END) {
        At(100f, 14f, s) { GameText(stringResource(Res.string.bingo_rest_title), 26f, s, weight = FontWeight.Bold) }
        At(100f, 48f, s) { GameText(stringResource(Res.string.bingo_round_done, st.round, 5), 15f, s, color = Mute) }
        if (standing != null) {
            standing.Show(compact = false, st.round, ui.lastRoundPoints, s)
            return
        }
        At(48f, 100f, s) { GameText(stringResource(Res.string.bingo_your_round), 20f, s, weight = FontWeight.Bold, color = Mute) }
        At(48f, 130f, s) { GameText("+" + ui.lastRoundPoints, 64f, s, weight = FontWeight.Bold, color = Good) }
        At(48f, 214f, s) { GameText(stringResource(Res.string.bingo_points_in_round, st.round), 15f, s, color = Mute) }
        At(48f, 240f, s) { GameText(stringResource(Res.string.bingo_total_line, ui.totalPoints), 20f, s, weight = FontWeight.Bold) }
        At(330f, 130f, s) { GameText(stringResource(Res.string.bingo_soon_draw), 18f, s, weight = FontWeight.Bold, color = Mute, maxLines = 3, modifier = Modifier.width((220 * s).dp)) }
        return
    }
    if (into < RestTimes.DRAW2_END) {
        At(100f, 14f, s) { GameText(stringResource(Res.string.bingo_tombola), 22f, s, weight = FontWeight.Bold) }
        val first = into < RestTimes.DRAW1_END
        val local = if (first) into - RestTimes.STAND_END else into - RestTimes.DRAW1_END
        standing?.Show(compact = true, st.round, ui.lastRoundPoints, s)
        // the two boxes: bottom left, or under the drum when the standing has the left side
        val boxes = if (standing == null) SOLO_BOXES else GROUP_BOXES
        // the drums are made here: a box shows its value only when the ball has really reached it, never before the drawn ball has left the drum
        val drumSplit = remember(next) { BingoDrum(drumSeed(next, true)) }
        val drumRate = remember(next) { BingoDrum(drumSeed(next, false)) }
        for (i in 0..1) {
            val split = i == 0
            Box(
                Modifier.offset((boxes.x[i] * s).dp, (boxes.y * s).dp).size((boxes.width * s).dp, (boxes.height * s).dp).clip(RoundedCornerShape((14 * s).dp)).background(Color.White)
                    .border((2 * s).dp, Color(0xFFDDD0B4), RoundedCornerShape((14 * s).dp)),
            ) {
                GameText(stringResource(if (split) Res.string.bingo_split_box else Res.string.bingo_rate_box), 12f, s, weight = FontWeight.Bold, color = Mute, modifier = Modifier.padding((8 * s).dp))
                val shown = if (split) !first || drumSplit.landedAt(local) else !first && drumRate.landedAt(local)
                if (shown) GameText(if (split) splitText(next.splitSec) else next.spm.toString(), boxes.digits, s, weight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = (8 * s).dp, vertical = (4 * s).dp))
            }
        }
        // over the boxes: the drawn ball is seen on its way into its box
        TombolaView(next, ui.level, first, if (first) drumSplit else drumRate, local, frame, s, boxes = boxes)
        return
    }
    // the new target, large; the last seconds are the time to find the pace
    At(100f, 14f, s) { GameText(stringResource(Res.string.bingo_new_target, st.round + 1, 5), 24f, s, weight = FontWeight.Bold) }
    At(100f, 44f, s) { GameText(stringResource(Res.string.bingo_round_begins_in, st.round + 1, seconds), 14f, s, color = Mute) }
    At(0f, 76f, s) { Box(Modifier.width((700 * s).dp), contentAlignment = Alignment.Center) { GameText(stringResource(Res.string.bingo_target_for, st.round + 1), 18f, s, weight = FontWeight.Bold, color = Mute) } }
    TargetBoxes(next, 100f, 104f, 230f, 124f, s, 64f)
    At(0f, 246f, s) { Box(Modifier.width((700 * s).dp), contentAlignment = Alignment.Center) { GameText(stringResource(Res.string.bingo_exact_is_bingo), 15f, s, color = Mute) } }
}

/** The ball takes this long from the gate into its box. */
private const val LAND_TWEEN_S = 0.9

private fun drumSeed(target: BingoTarget, split: Boolean): Long = (target.splitSec * 1000L + target.spm) * 2 + if (split) 0 else 1

/** True when the drawn ball has left the drum and has reached its box at [local] seconds into the draw. */
private fun BingoDrum.landedAt(local: Double): Boolean = exitedAtS?.let { local >= it + LAND_TWEEN_S } == true

/** How long the burst and the stamp of a bingo stay, and the note of a broken row. */
private const val BURST_MS = 1800L
private const val BROKEN_MS = 2500L

@Composable
private fun Ring(seconds: Int, total: Int, s: Float) {
    Box(Modifier.offset((24 * s).dp, (10 * s).dp).size((60 * s).dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 6 * s * density
            drawCircle(Color(0xFFEDE6D8), size.minDimension / 2 - w / 2, style = Stroke(w))
            drawArc(Color(0xFFFFC84A), -90f, 360f * seconds / total, false, topLeft = Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w))
        }
        GameText(seconds.toString(), 20f, s, weight = FontWeight.Bold)
    }
}

/** The drum with the balls and the drawn ball rolling out of it into the box. One simulation per draw, moved to the time of the screen each frame. */
@Composable
private fun TombolaView(target: BingoTarget, level: nl.ergobuddy.core.group.BingoLevel, split: Boolean, drum: BingoDrum, local: Double, frame: Long, s: Float, boxes: DrawBoxes) {
    val seed = remember(target, split) { drumSeed(target, split) }
    val measurer = rememberTextMeasurer()
    val font = nl.ergobuddy.ui.theme.LocalFont.current
    val cache = remember(measurer, font, split) { HashMap<Int, TextLayoutResult>() }
    val values: List<Int> = remember(split, level) { if (split) BingoDraw.splits(level).toList() else (BingoDraw.MIN_SPM..BingoDraw.MAX_SPM).toList() }
    val value = if (split) target.splitSec else target.spm
    Canvas(Modifier.fillMaxSize()) {
        frame.let { }
        val u = s * density
        drum.advanceTo(local.coerceAtLeast(0.0))
        val cx = 500 * u; val cy = 150 * u
        val ink = Ink
        drawCircle(Color.White, BingoDrum.R.toFloat() * u, Offset(cx, cy))
        drawCircle(ink, BingoDrum.R.toFloat() * u, Offset(cx, cy), style = Stroke(4 * u))
        for (p in 0 until 3) {
            val a = drum.angle + p * 2 * Math2.PI / 3
            drawLine(ink, Offset(cx + kotlin.math.cos(a).toFloat() * (BingoDrum.R - BingoDrum.PADDLE).toFloat() * u, cy + kotlin.math.sin(a).toFloat() * (BingoDrum.R - BingoDrum.PADDLE).toFloat() * u), Offset(cx + kotlin.math.cos(a).toFloat() * BingoDrum.R.toFloat() * u, cy + kotlin.math.sin(a).toFloat() * BingoDrum.R.toFloat() * u), strokeWidth = 5 * u)
        }
        val exited = drum.exitedAtS
        // every ball of the drum is drawn the same way, the drawn one included: back balls first, then the front ones; no border, no emphasis, no number
        // on a back ball. Only the ball that has left the drum is bigger and gets its border.
        val base = if (split) Color(0xFFFFC84A) else Color(0xFF7DB8FF)
        for (pass in 0..1) for (i in 0 until drum.n) {
            if (i == drum.target && exited != null) continue
            val front = drum.z[i] > BingoDrum.FRONT
            if ((pass == 1) != front) continue
            val bx = cx + drum.x[i].toFloat() * u; val by = cy + drum.y[i].toFloat() * u
            drawCircle(if (front) base else base.copy(alpha = .45f), (drum.r[i] * (if (front) 1.0 else .8)).toFloat() * u, Offset(bx, by))
            if (front) {
                val v = if (i == drum.target) value else values[((((i + 1) * 2654435761L + seed * 40503L) ushr 7).toInt() and 0x7fffffff) % values.size]
                val lay = cache.getOrPut(v) { measurer.measure(if (split) splitText(v) else v.toString(), TextStyle(fontFamily = font, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = ink)) }
                drawText(textLayoutResult = lay, topLeft = Offset(bx - lay.size.width / 2f, by - lay.size.height / 2f))
            }
        }
        val t = drum.target
        if (exited == null) return@Canvas
        // out of the gate and into its box, in 0.9 s, growing, from the look it had in the drum: only now it gets the border and the large number
        val k = ((local - exited) / LAND_TWEEN_S).coerceIn(0.0, 1.0).toFloat()
        val e = k * k * (3 - 2 * k)
        val sx = cx + drum.exitX.toFloat() * u; val sy = cy + drum.exitY.toFloat() * u
        val box = if (split) 0 else 1
        val tx = (boxes.x[box] + boxes.width / 2) * u; val ty = (boxes.y + boxes.height / 2) * u
        val fromX = sx + (tx - sx) * e; val fromY = sy + (ty - sy) * e + kotlin.math.sin(k * 3.1416f) * -18f * u
        val front = drum.z[t] > BingoDrum.FRONT
        val own = (drum.r[t] * (if (front) 1.0 else .8)).toFloat()
        val rad = (own + (34f - own) * e) * u
        if (k >= 1f) return@Canvas
        drawCircle(base.copy(alpha = if (front) 1f else .45f + .55f * e), rad, Offset(fromX, fromY))
        drawCircle(ink.copy(alpha = e), rad, Offset(fromX, fromY), style = Stroke(2 * u))
        // the number of the ball as it was in the drum (the same text style), growing with the ball; a back ball only shows it while it comes out
        val lay = cache.getOrPut(value) { measurer.measure(if (split) splitText(value) else value.toString(), TextStyle(fontFamily = font, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = ink)) }
        scale(rad / (own * u), Offset(fromX, fromY)) { drawText(textLayoutResult = lay, topLeft = Offset(fromX - lay.size.width / 2f, fromY - lay.size.height / 2f), alpha = if (front) 1f else e) }
    }
}

/** The two boxes of the draw, in the design size. */
private class DrawBoxes(val x: FloatArray, val y: Float, val width: Float, val height: Float, val digits: Float)

private val SOLO_BOXES = DrawBoxes(floatArrayOf(48f, 178f), 190f, 120f, 92f, 36f)
private val GROUP_BOXES = DrawBoxes(floatArrayOf(290f, 475f), 266f, 170f, 60f, 30f)

private object Math2 { const val PI = 3.141592653589793 }
