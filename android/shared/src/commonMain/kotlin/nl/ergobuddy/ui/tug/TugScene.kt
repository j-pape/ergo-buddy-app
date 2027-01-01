package nl.ergobuddy.ui.tug

import org.jetbrains.compose.resources.stringResource
import nl.ergobuddy.shared.resources.race_you
import nl.ergobuddy.shared.resources.Res
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.tug.TugFooting
import nl.ergobuddy.core.tug.TugMotion
import nl.ergobuddy.core.tug.TugStroke
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One rower on the rope.
 *
 * @property team 0 = the own team, which always stands left; 1 = the right team
 * @property effort percent of the own FTP, smoothed
 * @property strokes a rising counter: a change is a stroke, that is a lean back and a jerk on the rope
 * @property rate strokes a minute, 0 = still
 * @property out gone from the rope: not drawn
 */
data class TugRowerUi(
    val id: String, val name: String, val team: Int, val you: Boolean, val effort: Int, val strokes: Int, val rate: Int, val out: Boolean,
)

/** The state of a round; in the two last ones the other side falls into the mud. */
enum class TugRound { COUNTDOWN, PULLING, WON_LEFT, WON_RIGHT }

/**
 * @property rowers both teams, in the order in which they stand from the pit (the own one first in team 0)
 * @property rope the place of the flag: -1 at the left win line, 0 in the middle, +1 at the right win line
 * @property sinceRoundMs how long [round] lasts already, for the fall
 * @property lead who is ahead, decided by the screen (with its hysteresis): -1 left, 0 level, +1 right
 */
data class TugSceneUi(
    val rowers: List<TugRowerUi>, val rope: Float, val round: TugRound, val sinceRoundMs: Long,
    val leftColour: Color, val rightColour: Color, val lead: Int, val leftWinsLabel: String, val rightWinsLabel: String,
)

/**
 * The scene of the tug of war: sky, grass, the mud pit, the two win lines, the rope with the flag and both teams. It fills [modifier], drawn on a design of
 * 590 x 369 with the ground low; the top 90 are left free of figures for the text of the screen.
 *
 * @param nowMs the clock of the game; the figures move with it
 * @param reducedMotion no jerks, steps, dust or splashes: the figures change place at once
 */
@Composable
fun TugScene(ui: TugSceneUi, nowMs: () -> Long, modifier: Modifier = Modifier, reducedMotion: Boolean = false) {
    val state by rememberUpdatedState(ui)
    val clock by rememberUpdatedState(nowMs)
    // a tick per frame, read in the draw block only: the canvas is redrawn, nothing is composed again
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion) { if (!reducedMotion) while (true) withFrameNanos { frame = it } }
    val density = LocalDensity.current
    // the labels belong to the drawing: the size of the text of the system does not change them
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        val measurer = rememberTextMeasurer()
        val font = LocalFont.current
        val you = stringResource(Res.string.race_you)
        val painter = remember(measurer, font, you) { TugPainter(measurer, font, you) }
        Canvas(modifier.clipToBounds()) {
            frame.let { }
            painter.draw(this, state, clock(), reducedMotion)
        }
    }
}

private const val DESIGN_W = 590f
private const val DESIGN_H = 369f
private const val GROUND = 262f
private const val PIT_LEFT = 232f
private const val PIT_RIGHT = 362f
private const val MIDDLE = 297f
/** From the middle to a win line. */
private const val REACH = 225f
/** The furthest a team walks back with the rope, and is dragged towards the pit. */
private const val MAX_BACK = 70f
private const val MAX_PULLED = 26f
private const val FALL_MS = 700f
private const val EASE_MS = 600f

private val SkyTop = Color(0xFFCFE6FF)
private val SkyMid = Color(0xFFEAF3FF)
private val Grass = Color(0xFF8FCF6F)
private val GrassEdge = Color(0xFF5AA845)
private val MudTop = Color(0xFFA8703A)
private val MudDeep = Color(0xFF6A4120)
private val MudLight = Color(0xFFC98D54)
private val MudDrop = Color(0xFF8A5A2A)
private val RopeLight = Color(0xFF9A6A34)
private val RopeDark = Color(0xFF7A4A1E)
private val Skin = Color(0xFFFFD9B8)
private val FarSkin = Color(0xFFE5B993)
private val Hair = Color(0xFF4A2A0C)
private val FarInk = Color(0xFF5F5A7E)
private val Dust = Color(0xFFBE9664)

/** What one rower keeps between the frames. */
private class Puller(team: Int) {
    val forward = if (team == 0) 1f else -1f
    val stroke = TugStroke()
    val footing = TugFooting(forward.toDouble())
    val joints = FloatArray(TugMotion.JOINTS)
    var dust = 0f
    var labelled = false
    var name = ""
    var you = false
    lateinit var label: TextLayoutResult

    // where this rower stands this frame, in design units
    var back = false
    var last = false
    var x = 0f
    var ground = 0f
    var unit = 0f
    var shirt = Color.Black
    var effort = 0
    var ring = Stroke(1f)
}

/** Draws the scene and keeps the feet and strokes of everybody. Nothing is made while drawing, except when a rower or a label is new. */
private class TugPainter(private val measurer: TextMeasurer, private val font: FontFamily, private val youText: String) {
    private val pullers = HashMap<String, Puller>()
    private val order = ArrayList<Puller>()
    private var lastMs = 0L
    // strokes are made once: a new one per frame would be garbage
    private val ownRing = Stroke(3f)
    private val outline = Stroke(3f, join = StrokeJoin.Round)
    private val badgeEdge = Stroke(1.5f)
    private val path = Path()
    private var winLeft: TextLayoutResult? = null
    private var winRight: TextLayoutResult? = null
    private var winLeftText = ""
    private var winRightText = ""
    private var skyHeight = 0f
    private var sky: Brush? = null
    private var mudHeight = 0f
    private var mud: Brush? = null

    private fun measure(text: String, size: Float) =
        measurer.measure(text, TextStyle(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = size.sp))

    fun draw(scope: DrawScope, ui: TugSceneUi, nowMs: Long, reduced: Boolean) = with(scope) {
        val k = min(size.width / DESIGN_W, size.height / DESIGN_H)
        val dt = if (lastMs == 0L) 0f else ((nowMs - lastMs) / 1000f).coerceIn(0f, 0.1f)
        lastMs = nowMs
        // the whole canvas: sky and grass go on where the design does not fit its shape
        val left = (size.width - DESIGN_W * k) / 2f
        val top = size.height - DESIGN_H * k
        if (skyHeight != size.height) {
            skyHeight = size.height
            sky = Brush.verticalGradient(0f to SkyTop, 0.6f to SkyMid, 1f to Palette.bg, endY = size.height)
        }
        drawRect(sky!!)
        val extra = left / k + 4f
        translate(left, top) {
            scale(k, k, Offset.Zero) {
                ground(extra)
                winLines(ui)
                place(ui, dt, reduced)
                val jerk = jerk(reduced)
                val flagX = MIDDLE + ui.rope.coerceIn(-1f, 1f) * REACH + jerk
                val ropeY = GROUND - (if (order.any { it.back }) 23f else TugMotion.ROPE_HEIGHT.toFloat())
                strip(ui, flagX)
                for (i in order.indices) if (order[i].back) body(order[i], ropeY, ui, reduced)
                for (i in order.indices) if (!order[i].back) body(order[i], ropeY, ui, reduced)
                rope(ropeY, ui)
                for (i in order.indices) arm(order[i])
                mudSurface(ui, reduced)
                badges(ui)
                flag(ui, flagX, ropeY)
                if (!reduced) {
                    dust(dt)
                    splash(ui)
                }
            }
        }
    }

    private fun DrawScope.ground(extra: Float) {
        val deep = DESIGN_H - GROUND
        // one stretch of grass, the pit dug into it: its round bottom has grass behind it
        drawRect(Grass, Offset(-extra, GROUND), Size(DESIGN_W + 2 * extra, deep))
        drawRect(GrassEdge, Offset(-extra, GROUND), Size(PIT_LEFT + extra, 6f))
        drawRect(GrassEdge, Offset(PIT_RIGHT, GROUND), Size(DESIGN_W - PIT_RIGHT + extra, 6f))
        if (mudHeight != deep) {
            mudHeight = deep
            mud = Brush.verticalGradient(listOf(MudTop, MudDeep), startY = GROUND, endY = DESIGN_H)
        }
        val pit = Size(PIT_RIGHT - PIT_LEFT, deep)
        drawRoundRect(mud!!, Offset(PIT_LEFT, GROUND), pit, CornerRadius(30f, 30f))
        drawRect(mud!!, Offset(PIT_LEFT, GROUND), Size(pit.width, deep - 30f))
        drawRoundRect(MudLight, Offset(PIT_LEFT + 14f, GROUND + 8f), Size(40f, 8f), CornerRadius(4f, 4f))
        drawRoundRect(MudLight, Offset(PIT_LEFT + 70f, GROUND + 22f), Size(36f, 8f), CornerRadius(4f, 4f))
    }

    private fun DrawScope.text(layout: TextLayoutResult, x: Float, y: Float, color: Color) {
        scale(1f / density, 1f / density, Offset(x, y)) { drawText(layout, color = color, topLeft = Offset(x - layout.size.width / 2f, y)) }
    }

    private fun DrawScope.winLines(ui: TugSceneUi) {
        if (winLeft == null || winLeftText != ui.leftWinsLabel) { winLeftText = ui.leftWinsLabel; winLeft = measure(winLeftText, 11f) }
        if (winRight == null || winRightText != ui.rightWinsLabel) { winRightText = ui.rightWinsLabel; winRight = measure(winRightText, 11f) }
        drawRect(ui.leftColour.copy(alpha = 0.7f), Offset(MIDDLE - REACH - 2f, 110f), Size(4f, GROUND - 86f))
        drawRect(ui.rightColour.copy(alpha = 0.7f), Offset(MIDDLE + REACH - 2f, 110f), Size(4f, GROUND - 86f))
        var y = 110f
        while (y < GROUND) {
            drawRect(Palette.ink.copy(alpha = 0.45f), Offset(MIDDLE - 1f, y), Size(2f, 6f))
            y += 12f
        }
        text(winLeft!!, MIDDLE - REACH, GROUND + 52f, ui.leftColour)
        text(winRight!!, MIDDLE + REACH, GROUND + 52f, ui.rightColour)
    }

    /** Where everybody stands this frame: the order from the pit, the rows, the walking of the feet. */
    private fun place(ui: TugSceneUi, dt: Float, reduced: Boolean) {
        order.clear()
        var left = 0
        var right = 0
        for (i in ui.rowers.indices) {
            val r = ui.rowers[i]
            if (!r.out) if (r.team == 0) left++ else right++
        }
        var nextLeft = 0
        var nextRight = 0
        for (i in ui.rowers.indices) {
            val r = ui.rowers[i]
            if (r.out) continue
            var p = pullers[r.id]
            if (p == null || (p.forward > 0) != (r.team == 0)) {
                p = Puller(r.team)
                pullers[r.id] = p
            }
            if (!p.labelled || p.name != r.name || p.you != r.you) {
                p.labelled = true
                p.name = r.name
                p.you = r.you
                p.label = measure(if (r.you) youText else r.name.take(2).uppercase(), 11f)
            }
            p.effort = r.effort
            val n = if (r.team == 0) left else right
            val at = if (r.team == 0) nextLeft++ else nextRight++
            val rows = n > 5
            p.back = rows && at % 2 == 1
            val unit = when {
                rows -> if (p.back) 0.54f else 0.6f
                n > 3 -> 0.8f
                else -> 1f
            }
            val gap = when {
                rows -> 17f
                n > 3 -> 40f
                else -> 58f
            }
            val first = PIT_LEFT - 22f * unit - 2f
            val slot = first - at * gap
            // the last one has to stay in the picture when the team walks back
            val lastSlot = first - (n - 1) * gap
            val room = (lastSlot - 42f * unit).coerceIn(0f, MAX_BACK)
            // the flag to the left: the left team walks back and the right team is dragged along, and the other way round
            val rope = ui.rope.coerceIn(-1f, 1f)
            val own = if (r.team == 0) rope else -rope
            val shift = if (own < 0) own * room else own * MAX_PULLED
            val toPit = slot + shift
            var x = if (r.team == 0) toPit else 2 * MIDDLE - toPit
            var y = GROUND + if (rows) (if (p.back) -4f else 5f) else 0f
            val lost = (ui.round == TugRound.WON_LEFT && r.team == 1) || (ui.round == TugRound.WON_RIGHT && r.team == 0)
            if (lost) {
                // the losers go head first into the pit, one after the other
                val t = smooth(if (reduced) 1f else (ui.sinceRoundMs - at * 60) / FALL_MS)
                val landing = if (r.team == 0) PIT_LEFT + 66f - (at % 3) * 24f else PIT_RIGHT - 66f + (at % 3) * 24f
                x += (landing - x) * t
                y += 28f * t
            }
            p.x = x
            p.ground = y
            if (p.unit != unit) p.ring = Stroke(4.5f * unit)
            p.unit = unit
            p.shirt = if (r.team == 0) ui.leftColour else ui.rightColour
            p.last = at == n - 1
            if (!reduced) p.stroke.advance(dt.toDouble(), r.strokes, if (ui.round == TugRound.PULLING) r.rate else 0)
            p.footing.advance(dt.toDouble(), x.toDouble(), unit.toDouble())
            if (reduced || ui.round == TugRound.COUNTDOWN || lost) p.footing.place(x.toDouble())
            if (p.footing.slipping && ui.round == TugRound.PULLING && !p.back) p.dust = 0.45f
            order.add(p)
        }
    }

    /** The rope jerks towards a team with every pull of one of its rowers, as much as one rower of that team counts. */
    private fun jerk(reduced: Boolean): Float {
        if (reduced) return 0f
        var left = 0f
        var right = 0f
        var nLeft = 0
        var nRight = 0
        for (i in order.indices) {
            val p = order[i]
            val pull = TugMotion.pull(p.stroke.phase.coerceAtMost(0.999)).toFloat()
            if (p.forward > 0) { left += pull; nLeft++ } else { right += pull; nRight++ }
        }
        return 7f * ((if (nRight > 0) right / nRight else 0f) - (if (nLeft > 0) left / nLeft else 0f))
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun DrawScope.limb(color: Color, x0: Float, y0: Float, x1: Float, y1: Float, width: Float) =
        drawLine(color, Offset(x0, y0), Offset(x1, y1), width, StrokeCap.Round)

    /** Everything of a rower behind the rope: the ring under the own one, the legs, the back and the head. */
    private fun DrawScope.body(p: Puller, ropeY: Float, ui: TugSceneUi, reduced: Boolean) {
        val winner = (ui.round == TugRound.WON_LEFT && p.forward > 0) || (ui.round == TugRound.WON_RIGHT && p.forward < 0)
        val loser = (ui.round == TugRound.WON_LEFT && p.forward < 0) || (ui.round == TugRound.WON_RIGHT && p.forward > 0)
        val since = if (reduced) 10_000L else ui.sinceRoundMs
        val pulling = ui.round == TugRound.PULLING
        val pull = if (pulling && !reduced) TugMotion.pull(p.stroke.phase.coerceAtMost(0.999)) else 0.0
        val strain = if (pulling) ((p.effort - 60) / 60.0).coerceIn(0.0, 1.0) else 0.0
        val x = p.x
        val body = x.toDouble()
        val j = p.joints
        TugMotion.pose(
            pull, strain, if (winner) smooth(since / EASE_MS).toDouble() else 0.0, if (loser) smooth(since / FALL_MS).toDouble() else 0.0,
            p.footing.footAt(0, body), p.footing.lift(0), p.footing.footAt(1, body), p.footing.lift(1), ((p.ground - ropeY) / p.unit).toDouble(), j,
        )
        val s = p.unit
        val f = p.forward
        if (p.you) drawOval(Palette.accent, Offset(x - 24f * s, p.ground - 7f * s), Size(48f * s, 14f * s), style = ownRing)
        // the far leg lighter, then the back, then the near leg
        leg(p, TugMotion.KNEE_FAR, TugMotion.FOOT_FAR, FarInk)
        limb(Palette.ink, x + f * j[TugMotion.HIP] * s, p.ground + j[TugMotion.HIP + 1] * s, x + f * j[TugMotion.SHOULDER] * s, p.ground + j[TugMotion.SHOULDER + 1] * s, 19f * s)
        limb(p.shirt, x + f * j[TugMotion.HIP] * s, p.ground + j[TugMotion.HIP + 1] * s, x + f * j[TugMotion.SHOULDER] * s, p.ground + j[TugMotion.SHOULDER + 1] * s, 14f * s)
        leg(p, TugMotion.KNEE_NEAR, TugMotion.FOOT_NEAR, Palette.ink)
        val hx = x + f * j[TugMotion.HEAD] * s
        val hy = p.ground + j[TugMotion.HEAD + 1] * s
        val radius = TugMotion.HEAD_R.toFloat() * s
        drawCircle(Palette.ink, radius + 1.5f * s, Offset(hx, hy))
        drawCircle(Skin, radius - 1.2f * s, Offset(hx, hy))
        drawArc(Hair, 195f, 150f, false, Offset(hx - radius, hy - radius), Size(2 * radius, 2 * radius))
        drawCircle(Palette.ink, 1.6f * s, Offset(hx + f * 4.5f * s, hy - s))
    }

    private fun DrawScope.leg(p: Puller, knee: Int, foot: Int, color: Color) {
        val j = p.joints
        val s = p.unit
        val f = p.forward
        val kx = p.x + f * j[knee] * s
        val ky = p.ground + j[knee + 1] * s
        val fx = p.x + f * j[foot] * s
        val fy = p.ground + j[foot + 1] * s - 2f * s
        limb(color, p.x + f * j[TugMotion.HIP] * s, p.ground + j[TugMotion.HIP + 1] * s, kx, ky, 7.5f * s)
        limb(color, kx, ky, fx, fy, 7.5f * s)
        // the foot on its heel, the toes up
        limb(color, fx, fy, fx + f * 6f * s, fy - 6f * s, 6f * s)
    }

    /** From the last one of the left team (round the waist) over all hands to the last one of the right team. */
    private fun DrawScope.rope(ropeY: Float, ui: TugSceneUi) {
        var from = MIDDLE + ui.rope.coerceIn(-1f, 1f) * REACH
        var to = from
        for (i in order.indices) {
            val p = order[i]
            if (losing(ui, p)) continue
            val at = p.x + p.forward * p.joints[if (p.last) TugMotion.HIP else TugMotion.HAND] * p.unit
            from = min(from, at)
            to = max(to, at)
        }
        drawLine(RopeDark, Offset(from, ropeY), Offset(to, ropeY), 7f, StrokeCap.Round)
        var x = from + 2f
        while (x < to - 6f) {
            drawLine(RopeLight, Offset(x, ropeY + 2.2f), Offset(x + 5f, ropeY - 2.2f), 3f)
            x += 11f
        }
    }

    private fun losing(ui: TugSceneUi, p: Puller) = (ui.round == TugRound.WON_LEFT && p.forward < 0) || (ui.round == TugRound.WON_RIGHT && p.forward > 0)

    private fun DrawScope.arm(p: Puller) {
        val j = p.joints
        val s = p.unit
        val f = p.forward
        val sx = p.x + f * j[TugMotion.SHOULDER] * s
        val sy = p.ground + j[TugMotion.SHOULDER + 1] * s
        val ex = p.x + f * j[TugMotion.ELBOW] * s
        val ey = p.ground + j[TugMotion.ELBOW + 1] * s
        val hx = p.x + f * j[TugMotion.HAND] * s
        val hy = p.ground + j[TugMotion.HAND + 1] * s
        // the last one has the rope round the waist
        if (p.last) {
            val wx = p.x + f * j[TugMotion.HIP] * s
            val wy = p.ground + j[TugMotion.HIP + 1] * s
            drawOval(RopeDark, Offset(wx - 9f * s, wy - 12f * s), Size(18f * s, 11f * s), style = p.ring)
        }
        limb(Palette.ink, sx, sy, ex, ey, 8.5f * s)
        limb(Palette.ink, ex, ey, hx, hy, 8.5f * s)
        limb(Skin, sx, sy, ex, ey, 4.5f * s)
        limb(Skin, ex, ey, hx, hy, 4.5f * s)
        drawCircle(Palette.ink, 5f * s, Offset(hx, hy))
        drawCircle(if (p.back) FarSkin else Skin, 3.4f * s, Offset(hx, hy))
    }

    /** The mud closes over the legs of those who fell in. */
    private fun DrawScope.mudSurface(ui: TugSceneUi, reduced: Boolean) {
        if (ui.round != TugRound.WON_LEFT && ui.round != TugRound.WON_RIGHT) return
        val rise = if (reduced) 1f else smooth((ui.sinceRoundMs - 300) / FALL_MS)
        if (rise <= 0f) return
        val top = GROUND + 30f
        drawRect(MudTop.copy(alpha = rise), Offset(PIT_LEFT, top), Size(PIT_RIGHT - PIT_LEFT, DESIGN_H - top - 30f))
        drawRoundRect(MudTop.copy(alpha = rise), Offset(PIT_LEFT, top), Size(PIT_RIGHT - PIT_LEFT, DESIGN_H - top), CornerRadius(30f, 30f))
        for (n in 0 until 4) drawOval(MudLight.copy(alpha = rise), Offset(PIT_LEFT + 10f + n * 31f, top - 4f + (n % 2) * 6f), Size(24f, 7f))
    }

    private fun DrawScope.badges(ui: TugSceneUi) {
        for (i in order.indices) {
            val p = order[i]
            // the names of those in the mud would lie on top of each other
            if (losing(ui, p) && ui.sinceRoundMs > 300) continue
            val w = max(20f, 34f * p.unit)
            val h = max(12f, 16f * p.unit)
            val y = p.ground + if (p.back) 24f else 8f
            val x = p.x - p.forward * 6f * p.unit
            val corner = CornerRadius(h / 2, h / 2)
            val at = Offset(x - w / 2, y)
            if (p.you) drawRoundRect(Palette.accent, Offset(at.x - 2f, at.y - 2f), Size(w + 4f, h + 4f), CornerRadius(h / 2 + 2f, h / 2 + 2f))
            drawRoundRect(if (p.you) Palette.ink else Color.White, at, Size(w, h), corner)
            if (!p.you) drawRoundRect(Palette.ink, at, Size(w, h), corner, style = badgeEdge)
            val size = h / 16f
            val label = p.label
            scale(size, size, Offset(x, y + h / 2)) {
                text(label, x, y + h / 2 - label.size.height / density / 2f, if (p.you) Color.White else Palette.ink)
            }
        }
    }

    private fun DrawScope.strip(ui: TugSceneUi, flagX: Float) {
        if (ui.lead == 0 || (flagX - MIDDLE) * ui.lead <= 0f) return
        val colour = if (ui.lead < 0) ui.leftColour else ui.rightColour
        drawRoundRect(colour.copy(alpha = 0.9f), Offset(min(MIDDLE, flagX), GROUND - 6f), Size(abs(flagX - MIDDLE), 14f), CornerRadius(7f, 7f))
    }

    /** The one measure of who is ahead: a large flag in the colour of the leader with an arrow to the side that leads, or the sign for level. */
    private fun DrawScope.flag(ui: TugSceneUi, x: Float, ropeY: Float) {
        // high above the heads: the flag never hides a rower
        val top = min(ropeY - 108f, 120f)
        drawRect(Palette.ink, Offset(x - 2f, top), Size(4f, ropeY - top + 6f))
        val colour = when {
            ui.lead < 0 -> ui.leftColour
            ui.lead > 0 -> ui.rightColour
            else -> Palette.accent
        }
        path.reset()
        path.moveTo(x, top + 2f)
        path.lineTo(x + 66f, top + 2f)
        path.lineTo(x + 54f, top + 23f)
        path.lineTo(x + 66f, top + 44f)
        path.lineTo(x, top + 44f)
        path.close()
        drawPath(path, colour)
        drawPath(path, Palette.ink, style = outline)
        val cx = x + 28f
        val cy = top + 23f
        if (ui.lead == 0) {
            drawRect(Palette.ink, Offset(cx - 9f, cy - 7f), Size(18f, 4f))
            drawRect(Palette.ink, Offset(cx - 9f, cy + 3f), Size(18f, 4f))
        } else {
            val d = ui.lead.toFloat()
            path.reset()
            path.moveTo(cx + d * 11f, cy)
            path.lineTo(cx - d * 8f, cy - 11f)
            path.lineTo(cx - d * 8f, cy + 11f)
            path.close()
            drawPath(path, Color.White)
        }
    }

    private fun DrawScope.dust(dt: Float) {
        for (i in order.indices) {
            val p = order[i]
            if (p.dust <= 0f) continue
            p.dust -= dt
            val age = 0.45f - p.dust
            val alpha = (p.dust / 0.45f).coerceIn(0f, 1f) * 0.75f
            val back = p.x + p.forward * (TugMotion.STANCE_FAR.toFloat() * p.unit - 6f)
            for (n in 0 until 3) {
                val away = -p.forward * (n * 8f + age * 30f)
                drawCircle(Dust.copy(alpha = alpha * p.unit), (5f + n * 1.5f) * p.unit, Offset(back + away, p.ground - 3f - n * 3f - age * 12f))
            }
        }
    }

    /** Mud flying up where the losers land. */
    private fun DrawScope.splash(ui: TugSceneUi) {
        if (ui.round != TugRound.WON_LEFT && ui.round != TugRound.WON_RIGHT) return
        val t = (ui.sinceRoundMs - 450) / 1000f
        if (t <= 0f || t > 0.9f) return
        val centre = if (ui.round == TugRound.WON_LEFT) PIT_RIGHT - 40f else PIT_LEFT + 40f
        for (i in 0 until 14) {
            val vx = ((i * 37) % 17 - 8) * 11f
            val vy = -90f - (i * 53) % 13 * 11f
            val x = centre + (i % 5 - 2) * 8f + vx * t
            val y = GROUND + 8f + vy * t + 260f * t * t
            if (y < GROUND + 14f) drawCircle(lerp(MudDrop, MudDeep, (i % 3) / 2f), 3f + i % 3, Offset(x, y))
        }
    }
}
