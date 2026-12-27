package nl.ergobuddy.ui.game.dive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.dive.DiveCourse
import nl.ergobuddy.core.dive.DiveRock
import nl.ergobuddy.core.dive.DiveRoute
import nl.ergobuddy.core.dive.DiveRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.FrameEffortLabel
import nl.ergobuddy.ui.game.frame.SceneInput
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.sin

private val Ink = Color(0xFF1F1B3A)
private const val TOP = 24f
private const val BOT = 330f
private const val SUB_X = 190f

/** The depth (0 to 100) on the design height. */
internal fun yOf(depth: Float) = TOP + depth / 100f * (BOT - TOP)

/** The effort the gauge goes from (bottom) to (top), as share of the FTP: the same limits as the engine. */
private const val GAUGE_LOW = 45.0
private const val GAUGE_HIGH = 105.0

private const val HINT_NONE = 0
private const val HINT_UP = 1
private const val HINT_DOWN = 2
private const val HINT_CHEST = 3
private const val HINT_CAVE = 4

/**
 * The scene of Schatduiken, drawn on 822 x 369 design units (the left 590 of them): the sea scrolls to the left at the speed of the route, the submarine
 * floats up and down with the depth of the engine. Rocks and walls have a dark edge and stand in front; weed, coral, the wreck, the far hills, light and the
 * clownfish (at most five) are soft, without an edge, behind, and cannot be touched. Nothing is allocated per frame: the paths and the bubbles are reused.
 */
@Composable
fun DiveScene(input: SceneInput) {
    val run = input.run as DiveRun
    val course = run.course
    val cave = course.route == DiveRoute.CAVE
    var frame by remember { mutableLongStateOf(0L) }
    var points by remember { mutableIntStateOf(0) }
    var leftSec by remember { mutableIntStateOf((run.durationMs / 1000).toInt()) }
    var pct by remember { mutableIntStateOf(0) }
    var hint by remember { mutableIntStateOf(HINT_NONE) }
    var popup by remember { mutableStateOf<String?>(null) }
    val pool = remember { Pool() }
    LaunchedEffect(Unit) {
        var seenTaken = -1L; var seenHit = -1L; var seenStrokes = input.effort().strokes
        var n = 0
        while (true) {
            withFrameNanos { frame = it }
            points = run.points
            val el = input.elapsedMs()
            leftSec = ((run.durationMs - el).coerceAtLeast(0L) / 1000).toInt()
            pct = input.effort().percent?.let { kotlin.math.round(it).toInt() } ?: 0
            if (run.lastTakenMs != seenTaken && run.lastTakenMs >= 0) { seenTaken = run.lastTakenMs; popup = if (run.lastTakenChest) "+50" else "+10"; pool.popupAt = el }
            if (run.lastHitMs != seenHit && run.lastHitMs >= 0) { seenHit = run.lastHitMs; popup = "−20"; pool.popupAt = el }
            if (popup != null && el - pool.popupAt > 900) popup = null
            val strokes = input.effort().strokes
            if (strokes != seenStrokes) { seenStrokes = strokes; pool.stroke(run.depth, input.reduced) }
            if (n++ % 6 == 0) hint = hintOf(run, el, cave)
        }
    }
    val s = input.s
    val ox = input.insets.calculateLeftPadding(LayoutDirection.Ltr)
    val oy = input.insets.calculateTopPadding()
    val density = LocalDensity.current.density
    val label = if (cave) Color.White else Ink
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            frame.hashCode() // read the frame so that the scene is drawn again for every frame
            val u = s * density
            val el = input.elapsedMs()
            val dist = el / 1000f * DiveCourse.SPEED
            val sinceUpdate = ((el - run.updatedMs).coerceIn(0L, 120L)) / 1000f
            val depth = (run.depth + run.depthRate * sinceUpdate).coerceIn(DiveRun.MIN_DEPTH, DiveRun.MAX_DEPTH)
            val originX = ox.toPx(); val originY = oy.toPx()
            clipRect(right = originX + 590f * u) { drawScene(this, run, input, pool, u, originX, originY, dist, depth, el, cave) }
        }
        // the score, the time left and the messages, on top
        Box(Modifier.offset(ox + (92 * s).dp, oy + (28 * s).dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                GameText(points.toString(), 40f, s, weight = FontWeight.Bold, color = Color.White)
                GameText(stringResource(Res.string.dive_points), 15f, s, weight = FontWeight.Bold, color = Color(0xE6FFFFFF), modifier = Modifier.padding(bottom = (7 * s).dp))
            }
        }
        popup?.let {
            Box(Modifier.offset(ox + (232 * s).dp, oy + (38 * s).dp)) {
                GameText(it, 26f, s, weight = FontWeight.Bold, color = if (it.startsWith("−")) Color(0xFFFFB8A8) else Color(0xFFFFF0A0))
            }
        }
        Box(Modifier.offset(ox + (400 * s).dp, oy + (28 * s).dp).width((140 * s).dp)) {
            GameText(timeText(leftSec), 40f, s, weight = FontWeight.Bold, color = Color.White, modifier = Modifier.width((140 * s).dp))
        }
        // the gauge: from calm at the bottom to hard at the top
        Box(Modifier.offset(ox + (6 * s).dp, oy + (4 * s).dp)) { GameText("▲ " + stringResource(Res.string.dive_harder_word), 13f, s, weight = FontWeight.Bold, color = label) }
        Box(Modifier.offset(ox + (6 * s).dp, oy + (338 * s).dp)) { GameText("▼ " + stringResource(Res.string.dive_easier_word), 13f, s, weight = FontWeight.Bold, color = label) }
        if (input.effort().percent != null) {
            val e = ((pct - GAUGE_LOW) / (GAUGE_HIGH - GAUGE_LOW)).coerceIn(0.0, 1.0).toFloat()
            Box(
                Modifier.offset(ox + (52 * s).dp, oy + ((334f - e * 300f - 10f) * s).dp).clip(RoundedCornerShape(50)).background(Color(0xE6FFFFFF)).padding(horizontal = (6 * s).dp, vertical = (1 * s).dp),
            ) { GameText("$pct%", 13f, s, weight = FontWeight.Bold) }
        }
        val effort = input.effort()
        if (effort.estimatedFtp) Box(Modifier.offset(ox + (110 * s).dp, oy + (338 * s).dp)) { FrameEffortLabel(effort.percent, true, 12f, s, color = label) }
        // a hint, only when it helps
        val text = when (hint) {
            HINT_UP -> stringResource(Res.string.dive_hint_up)
            HINT_DOWN -> stringResource(Res.string.dive_hint_down)
            HINT_CHEST -> stringResource(Res.string.dive_hint_chest)
            HINT_CAVE -> stringResource(Res.string.dive_hint_cave)
            else -> null
        }
        if (text != null) Box(Modifier.offset(ox + (90 * s).dp, oy + (298 * s).dp).clip(RoundedCornerShape(50)).background(Color(0xD6FFFFFF)).padding(horizontal = (12 * s).dp, vertical = (2 * s).dp)) {
            GameText(text, 14f, s, weight = FontWeight.Bold)
        }
    }
}

private fun timeText(sec: Int) = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/** What the hint line says now: a rock right in the way (rise or sink a little), a chest right in front, or the first minute of the narrow cave. */
private fun hintOf(run: DiveRun, el: Long, cave: Boolean): Int {
    val course = run.course
    val dist = run.distance(el)
    val depth = run.depth
    if (el < 3_000L) return HINT_NONE
    if (cave) {
        val open = DiveCourse.OPEN_SEA_S * DiveCourse.SPEED
        return if (dist > open && dist < open + 25f * DiveCourse.SPEED) HINT_CAVE else HINT_NONE
    }
    for (r in course.rocks) {
        if (r.x1 < dist - 20f) continue
        if (r.x0 > dist + 260f) break
        if (r.x0 < dist + 40f) continue
        if (r.d0 < depth + 14f && r.d1 > depth - 14f) return if (r.d0 <= 0.1f) HINT_DOWN else HINT_UP
    }
    for (p in course.prizes) {
        if (p.x < dist) continue
        if (p.x > dist + 220f) break
        if (p.chest && abs(p.depth - depth) < 7f) return HINT_CHEST
    }
    return HINT_NONE
}

/** What is reused between frames: the bubbles, one path, and a few counters. */
private class Pool {
    val path = Path()
    val bx = FloatArray(24); val by = FloatArray(24); val bl = FloatArray(24); val br = FloatArray(24)
    var next = 0
    var popupAt = 0L
    var lurch = 0f

    fun stroke(depth: Float, reduced: Boolean) {
        if (reduced) return
        for (i in 0 until 4) {
            val k = next; next = (next + 1) % bx.size
            bx[k] = SUB_X - 40f - i * 8f; by[k] = yOf(depth) + 4f - i * 2f; bl[k] = 1f; br[k] = 6f - i
        }
        lurch = 7f
    }
}

private val GaugeBrush = listOf(Color(0xFFF2584B), Color(0xFFFF9B3D), Color(0xFFFFCB45), Color(0xFF5DD39E), Color(0xFF7FC4F2))

/** The first rock whose end lies at or after [x]. */
private fun firstAt(rocks: List<DiveRock>, x: Float): Int {
    var lo = 0; var hi = rocks.size
    while (lo < hi) { val m = (lo + hi) ushr 1; if (rocks[m].x1 < x) lo = m + 1 else hi = m }
    return lo
}

private fun drawScene(d: DrawScope, run: DiveRun, input: SceneInput, pool: Pool, u: Float, ox: Float, oy: Float, dist: Float, depth: Float, el: Long, cave: Boolean) {
    with(d) {
        fun px(x: Float) = ox + x * u
        fun py(y: Float) = oy + y * u
        val sceneRight = px(590f)
        val tsec = el / 1000f
        val top = if (cave) Color(0xFF3E3F63) else Color(0xFFBFE8FF)
        val mid = if (cave) Color(0xFF2A3354) else Color(0xFF6FB4EE)
        val bottom = if (cave) Color(0xFF1C2544) else Color(0xFF2F6FC0)
        drawRect(Brush.verticalGradient(0f to top, 0.4f to mid, 1f to bottom, startY = py(0f), endY = py(369f)), Offset(0f, 0f), Size(sceneRight, size.height))
        if (cave) {
            drawCircle(Brush.radialGradient(listOf(Color(0x598FCBFF), Color(0x008FCBFF)), center = Offset(px(260f), py(190f)), radius = 300f * u), 300f * u, Offset(px(260f), py(190f)))
        } else {
            drawRect(Color(0xFFE8F6FF), Offset(0f, 0f), Size(sceneRight, py(TOP - 2f)))
            // the surface: pale squares
            var k = 0
            while (k * 26f < 640f) {
                if (k % 2 == 0) drawRect(Color(0xFFCFE9FF), Offset(px(k * 26f), 0f), Size(26f * u, py(TOP - 2f)))
                k++
            }
            drawRect(Color(0xFFF2D9A8), Offset(0f, py(BOT)), Size(sceneRight, size.height - py(BOT)))
            drawRect(Color(0xFF8A6A3A), Offset(0f, py(BOT)), Size(sceneRight, 4f * u))
        }
        // light rays and far hills: slow, soft
        val shift = dist * 0.3f
        for (k in 0 until 4) {
            val x = ((k * 200f - shift) % 800f + 800f) % 800f - 100f
            pool.path.reset()
            pool.path.moveTo(px(x + 40f), py(TOP)); pool.path.lineTo(px(x + 80f), py(TOP)); pool.path.lineTo(px(x + 20f), py(BOT)); pool.path.lineTo(px(x - 20f), py(BOT)); pool.path.close()
            drawPath(pool.path, Color.White.copy(alpha = if (cave) 0.05f else 0.12f))
        }
        if (!cave) {
            for (k in 0 until 3) {
                val hx = ((k * 330f - dist * 0.15f) % 990f + 990f) % 990f - 200f
                pool.path.reset()
                pool.path.moveTo(px(hx), py(BOT)); pool.path.lineTo(px(hx + 40f), py(BOT - 70f)); pool.path.lineTo(px(hx + 100f), py(BOT - 35f)); pool.path.lineTo(px(hx + 160f), py(BOT - 88f)); pool.path.lineTo(px(hx + 220f), py(BOT)); pool.path.close()
                drawPath(pool.path, Color(0xFF5B97D6).copy(alpha = 0.45f))
            }
            // the wreck
            val wx = ((900f - dist * 0.35f) % 1500f + 1500f) % 1500f - 300f
            if (wx > -150f && wx < 650f) {
                pool.path.reset()
                pool.path.moveTo(px(wx), py(BOT - 18f)); pool.path.lineTo(px(wx + 14f), py(BOT - 52f)); pool.path.lineTo(px(wx + 90f), py(BOT - 52f)); pool.path.lineTo(px(wx + 112f), py(BOT - 38f)); pool.path.lineTo(px(wx + 136f), py(BOT - 22f)); pool.path.lineTo(px(wx + 120f), py(BOT)); pool.path.lineTo(px(wx + 10f), py(BOT)); pool.path.close()
                drawPath(pool.path, Color(0xFF3D6AA8).copy(alpha = 0.5f))
                drawRect(Color(0xFF3D6AA8).copy(alpha = 0.5f), Offset(px(wx + 40f), py(BOT - 86f)), Size(4f * u, 34f * u))
                drawRect(Color(0xFF3D6AA8).copy(alpha = 0.5f), Offset(px(wx + 40f), py(BOT - 84f)), Size(26f * u, 4f * u))
            }
        }
        // weed, coral and crystals in groups: green and soft, behind, never touched
        for (k in 0 until 26) {
            val parallax = if (k % 2 == 0) 0.6f else 0.8f
            val wx = ((k * 61f - dist * parallax) % 1600f + 1600f) % 1600f - 100f
            if (wx > 650f) continue
            if (cave) {
                val c = if (k % 2 == 0) Color(0xFF8FE0FF) else Color(0xFFC9A7F0)
                val h = 22f + (k % 4) * 8f
                pool.path.reset()
                pool.path.moveTo(px(wx), py(BOT - 4f)); pool.path.lineTo(px(wx - 6f), py(BOT - h * 0.5f)); pool.path.lineTo(px(wx), py(BOT - h)); pool.path.lineTo(px(wx + 6f), py(BOT - h * 0.5f)); pool.path.close()
                drawPath(pool.path, c.copy(alpha = 0.5f))
            } else when (k % 4) {
                0, 1 -> tuft(this, pool, px(wx), py(BOT + 2f), u, 46f + (k % 5) * 9f, tsec + k, k)
                2 -> coral(this, px(wx), py(BOT + 2f), u, if (k % 8 == 2) Color(0xFFF08AA8) else Color(0xFFFFA56B))
                else -> tuft(this, pool, px(wx), py(BOT + 2f), u, 34f, tsec + k, k + 1)
            }
        }
        // the clownfish: five at most, soft, behind everything that counts; they keep clear of the coins
        val prizes = run.course.prizes
        for (k in 0 until 5) {
            val speed = if (k % 2 == 0) 14f else -11f
            val fx = ((k * 150f + tsec * speed - dist * 0.5f) % 760f + 760f) % 760f - 80f
            var fy = TOP + 60f + k * 46f + sin(tsec * 1.6f + k) * 5f
            if (fx in -30f..620f) {
                for (p in prizes) {
                    val sx = SUB_X + p.x - dist
                    val dx = abs(sx - fx)
                    if (dx > 80f) continue
                    val py0 = yOf(p.depth)
                    val gap = fy - py0
                    val clear = 34f
                    if (abs(gap) < clear) fy += (if (gap >= 0f) 1f else -1f) * (clear - abs(gap)) * (1f - dx / 80f)
                }
                drawFish(this, pool, px(fx), py(fy), u, if (speed > 0) 1f else -1f)
            }
        }
        // the things that count: rocks and walls, coins, chests
        val rocks = run.course.rocks
        var i = firstAt(rocks, dist - SUB_X - 40f)
        if (cave) drawWalls(this, pool, rocks, i, dist, u, ox, oy) else while (i < rocks.size) {
            val r = rocks[i++]
            val sx0 = SUB_X + r.x0 - dist; val sx1 = SUB_X + r.x1 - dist
            if (sx0 > 640f) break
            drawRock(this, pool, px(sx0), px(sx1), py(yOf(r.d0)), py(yOf(r.d1)), u, r.d0 <= 0.1f)
        }
        for (j in prizes.indices) {
            val p = prizes[j]
            val sx = SUB_X + p.x - dist
            if (sx < -30f) continue
            if (sx > 640f) break
            if (run.isTaken(j)) continue
            if (p.chest) drawChest(this, px(sx), py(yOf(p.depth)), u) else drawCoin(this, px(sx), py(yOf(p.depth)), u)
        }
        // bubbles behind the submarine: a few rings that always rise there, and one burst per stroke
        val sy = yOf(depth)
        for (b in 0 until 4) {
            val ph = ((tsec * 0.5f + b * 0.25f) % 1f)
            drawCircle(Color.White.copy(alpha = (1f - ph) * 0.9f), (4f + b % 2 * 2f) * u, Offset(px(SUB_X - 52f - ph * 46f - b * 4f), py(sy - 6f - ph * 22f - b * 3f)), style = Stroke(2.2f * u))
        }
        val dt = 1f / 60f
        for (b in pool.bx.indices) if (pool.bl[b] > 0f) {
            pool.bx[b] -= 40f * dt; pool.by[b] -= 14f * dt; pool.bl[b] -= dt * 0.8f
            drawCircle(Color.White.copy(alpha = pool.bl[b].coerceIn(0f, 1f)), pool.br[b] * u, Offset(px(pool.bx[b]), py(pool.by[b])), style = Stroke(2.2f * u))
        }
        // the submarine (blinking after a rock)
        pool.lurch *= 0.88f
        val blink = el < run.blinkUntilMs
        val visible = !blink || ((el / 80L) % 2L == 0L)
        if (visible) drawSub(this, px(SUB_X + pool.lurch), py(sy), u, if (blink) Color(0xFFFF9A8A) else Color(0xFFFFC84A))
        // the gauge: red at the top (hard) to blue at the bottom (calm), the white handle shows the effort
        val gx = px(22f); val gw = 12f * u
        drawRoundRect(Brush.verticalGradient(GaugeBrush, startY = py(34f), endY = py(334f)), Offset(gx, py(34f)), Size(gw, 300f * u), CornerRadius(6f * u))
        val g = input.effort().percent
        if (g != null) {
            val e = ((g - GAUGE_LOW) / (GAUGE_HIGH - GAUGE_LOW)).coerceIn(0.0, 1.0).toFloat()
            val hy = py(334f - e * 300f)
            drawRoundRect(Color.White, Offset(px(8f), hy - 5.5f * u), Size(40f * u, 11f * u), CornerRadius(5.5f * u))
            drawRoundRect(Ink, Offset(px(8f), hy - 5.5f * u), Size(40f * u, 11f * u), CornerRadius(5.5f * u), style = Stroke(2f * u))
        }
    }
}

/** The cave wall as one flowing shape per stretch, through the inner edge of its slabs (a stretch ends where the gap in the middle begins). */
private fun drawWalls(d: DrawScope, pool: Pool, rocks: List<DiveRock>, from: Int, dist: Float, u: Float, ox: Float, oy: Float) {
    with(d) {
        for (topWall in booleanArrayOf(true, false)) {
            var open = false
            var lastX = 0f
            var lastWorld = 0f
            var i = from
            fun close() {
                if (!open) return
                val edge = if (topWall) 0f else 100f
                pool.path.lineTo(ox + lastX * u, oy + yOf(edge) * u - if (topWall) 40f * u else -40f * u)
                pool.path.close()
                drawPath(pool.path, Color(0xFF5A5470))
                drawPath(pool.path, Ink, style = Stroke(3f * u, cap = StrokeCap.Round))
                open = false
            }
            while (i < rocks.size) {
                val r = rocks[i++]
                if ((r.d0 <= 0.1f) != topWall) continue
                val sx0 = SUB_X + r.x0 - dist; val sx1 = SUB_X + r.x1 - dist
                if (sx0 > 640f) break
                if (open && r.x0 - lastWorld > 1f) close()
                val xc = (sx0 + sx1) / 2
                val edgeDepth = if (topWall) r.d1 else r.d0
                if (!open) {
                    pool.path.reset()
                    val edge = if (topWall) 0f else 100f
                    pool.path.moveTo(ox + sx0 * u, oy + yOf(edge) * u - if (topWall) 40f * u else -40f * u)
                    pool.path.lineTo(ox + sx0 * u, oy + yOf(edgeDepth) * u)
                    open = true
                }
                pool.path.lineTo(ox + xc * u, oy + yOf(edgeDepth) * u)
                lastX = sx1; lastWorld = r.x1
            }
            close()
        }
    }
}

private fun tuft(d: DrawScope, pool: Pool, x: Float, y: Float, u: Float, h: Float, t: Float, k: Int) {
    with(d) {
        for (b in 0 until 3) {
            val sway = sin(t * 1.5f + b * 0.9f) * 8f
            val green = when ((k + b) % 3) { 0 -> Color(0xFF3FA66A); 1 -> Color(0xFF4FB87A); else -> Color(0xFF6BC98C) }
            val hh = h * (if (b == 1) 1f else 0.72f)
            val bx = x + (b - 1) * 11f * u
            pool.path.reset()
            pool.path.moveTo(bx, y)
            pool.path.cubicTo(bx + sway * 0.4f * u, y - hh * 0.35f * u, bx - sway * u, y - hh * 0.65f * u, bx + sway * 0.7f * u, y - hh * u)
            drawPath(pool.path, green.copy(alpha = 0.85f), style = Stroke(width = 6f * u, cap = StrokeCap.Round))
        }
    }
}

private fun coral(d: DrawScope, x: Float, y: Float, u: Float, c: Color) {
    with(d) {
        val st = Stroke(width = 6f * u, cap = StrokeCap.Round)
        val col = c.copy(alpha = 0.85f)
        drawLine(col, Offset(x, y), Offset(x, y - 30f * u), st.width, StrokeCap.Round)
        drawLine(col, Offset(x, y - 12f * u), Offset(x - 11f * u, y - 24f * u), st.width, StrokeCap.Round)
        drawLine(col, Offset(x, y - 20f * u), Offset(x + 11f * u, y - 33f * u), st.width, StrokeCap.Round)
        drawLine(col, Offset(x - 16f * u, y), Offset(x - 16f * u, y - 18f * u), st.width, StrokeCap.Round)
        drawLine(col, Offset(x + 16f * u, y), Offset(x + 16f * u, y - 14f * u), st.width, StrokeCap.Round)
    }
}

private fun drawFish(d: DrawScope, pool: Pool, x: Float, y: Float, u: Float, dir: Float) {
    with(d) {
        val a = 0.9f
        drawOval(Color(0xFFFF8A3C).copy(alpha = a), Offset(x - 12f * u, y - 7f * u), Size(24f * u, 14f * u))
        pool.path.reset()
        pool.path.moveTo(x - dir * 10f * u, y); pool.path.lineTo(x - dir * 19f * u, y - 6f * u); pool.path.lineTo(x - dir * 19f * u, y + 6f * u); pool.path.close()
        drawPath(pool.path, Color(0xFFFF8A3C).copy(alpha = a))
        drawLine(Color.White.copy(alpha = a), Offset(x + dir * 3f * u, y - 6f * u), Offset(x + dir * 3f * u, y + 6f * u), 3f * u)
        drawLine(Color.White.copy(alpha = a), Offset(x - dir * 5f * u, y - 5f * u), Offset(x - dir * 5f * u, y + 5f * u), 3f * u)
        drawCircle(Ink.copy(alpha = a), 1.6f * u, Offset(x + dir * 8f * u, y - 2f * u))
    }
}

/** A rock of the reef with the weed that grows on it (soft, no edge): standing ones carry tufts at their foot, hanging ones a hanging blade at each side. */
private fun drawRock(d: DrawScope, pool: Pool, x0: Float, x1: Float, y0: Float, y1: Float, u: Float, hanging: Boolean) {
    with(d) {
        val w = x1 - x0
        val e = w * 0.12f
        pool.path.reset()
        if (hanging) {
            pool.path.moveTo(x0, y0); pool.path.lineTo(x1, y0); pool.path.lineTo(x1 - e, y1 - (y1 - y0) * 0.3f); pool.path.lineTo(x0 + w * 0.5f, y1); pool.path.lineTo(x0 + e, y1 - (y1 - y0) * 0.25f)
        } else {
            pool.path.moveTo(x0, y1); pool.path.lineTo(x0 + e, y0 + (y1 - y0) * 0.35f); pool.path.lineTo(x0 + w * 0.5f, y0); pool.path.lineTo(x1 - e, y0 + (y1 - y0) * 0.4f); pool.path.lineTo(x1, y1)
        }
        pool.path.close()
        drawPath(pool.path, Color(0xFF8B8AA3))
        drawPath(pool.path, Ink, style = Stroke(3f * u))
        val green = Color(0xFF4FB87A).copy(alpha = 0.9f)
        val st = 5f * u
        if (hanging) {
            for (side in 0..1) {
                val bx = if (side == 0) x0 + w * 0.12f else x1 - w * 0.12f
                drawLine(green, Offset(bx, y0 + 2f * u), Offset(bx + (if (side == 0) -3f else 3f) * u, y0 + 26f * u), st, StrokeCap.Round)
            }
        } else {
            for (side in 0..1) {
                val bx = if (side == 0) x0 + 2f * u else x1 - 2f * u
                val dir = if (side == 0) -1f else 1f
                drawLine(green, Offset(bx, y1), Offset(bx + dir * 4f * u, y1 - 24f * u), st, StrokeCap.Round)
                drawLine(green, Offset(bx + dir * 8f * u, y1), Offset(bx + dir * 6f * u, y1 - 17f * u), st, StrokeCap.Round)
            }
        }
    }
}

private fun drawCoin(d: DrawScope, x: Float, y: Float, u: Float) {
    with(d) {
        drawCircle(Color(0xFFFFC84A), 10f * u, Offset(x, y))
        drawCircle(Ink, 10f * u, Offset(x, y), style = Stroke(3f * u))
    }
}

private fun drawChest(d: DrawScope, x: Float, y: Float, u: Float) {
    with(d) {
        drawRoundRect(Color(0xFFA8672A), Offset(x - 22f * u, y - 16f * u), Size(44f * u, 32f * u), CornerRadius(6f * u))
        drawRoundRect(Ink, Offset(x - 22f * u, y - 16f * u), Size(44f * u, 32f * u), CornerRadius(6f * u), style = Stroke(3f * u))
        drawRect(Color(0xFFE0A24E), Offset(x - 19f * u, y - 13f * u), Size(38f * u, 8f * u))
        drawRect(Color(0xFFFFC84A), Offset(x - 4f * u, y - 4f * u), Size(8f * u, 10f * u))
        drawRect(Ink, Offset(x - 4f * u, y - 4f * u), Size(8f * u, 10f * u), style = Stroke(2f * u))
    }
}

/** The submarine at ([x], [y]): the propeller is behind it (left), the window in front (right), because it sails to the right. */
internal fun drawSub(d: DrawScope, x: Float, y: Float, u: Float, body: Color, alpha: Float = 1f) {
    with(d) {
        val Ink = Ink.copy(alpha = alpha)
        drawRect(Ink, Offset(x - 12f * u, y - 22f * u), Size(4f * u, 8f * u))
        drawRect(Ink, Offset(x - 12f * u, y - 22f * u), Size(14f * u, 3.5f * u))
        drawOval(body.copy(alpha = alpha), Offset(x - 38f * u, y - 15f * u), Size(76f * u, 30f * u))
        drawOval(Ink, Offset(x - 38f * u, y - 15f * u), Size(76f * u, 30f * u), style = Stroke(3f * u))
        drawCircle(Color(0xFFD9F0FF).copy(alpha = alpha), 7f * u, Offset(x + 18f * u, y - 1f * u))
        drawCircle(Ink, 7f * u, Offset(x + 18f * u, y - 1f * u), style = Stroke(2.5f * u))
        drawCircle(Color(0xFFD9F0FF).copy(alpha = alpha), 4f * u, Offset(x - 2f * u, y))
        drawCircle(Ink, 4f * u, Offset(x - 2f * u, y), style = Stroke(2.5f * u))
        drawLine(Ink, Offset(x - 38f * u, y), Offset(x - 48f * u, y - 8f * u), 3f * u)
        drawLine(Ink, Offset(x - 38f * u, y), Offset(x - 48f * u, y + 8f * u), 3f * u)
    }
}
