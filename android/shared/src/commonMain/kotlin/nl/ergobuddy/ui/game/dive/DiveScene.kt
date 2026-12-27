package nl.ergobuddy.ui.game.dive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.dive.DiveCourse
import nl.ergobuddy.core.dive.DiveRoute
import nl.ergobuddy.core.dive.DiveRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.FrameEffortLabel
import nl.ergobuddy.ui.game.frame.SceneInput
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val Ink = Color(0xFF1F1B3A)
private const val TOP = 24f
private const val BOT = 330f
private const val SUB_X = 190f

/** The depth (0 to 100) on the design height. */
private fun yOf(depth: Float) = TOP + depth / 100f * (BOT - TOP)

/**
 * The scene of Schatduiken, drawn on 822 x 369 design units (the left 590 of them): the sea scrolls to the left at the speed of the route, the submarine
 * floats up and down with the depth of the engine. Rocks and walls have a dark edge and stand in front; weed, coral, light, far hills and the clownfish
 * (at most five) are soft, without an edge, behind, and cannot be touched. Nothing is allocated per frame: the paths and the bubbles are reused.
 */
@Composable
fun DiveScene(input: SceneInput) {
    val run = input.run as DiveRun
    val course = run.course
    val cave = course.route == DiveRoute.CAVE
    var frame by remember { mutableLongStateOf(0L) }
    var points by remember { mutableIntStateOf(0) }
    var popup by remember { mutableStateOf<String?>(null) }
    val pool = remember { Pool() }
    LaunchedEffect(Unit) {
        var seenTaken = -1L; var seenHit = -1L; var seenStrokes = input.effort().strokes
        while (true) {
            withFrameNanos { frame = it }
            points = run.points
            val el = input.elapsedMs()
            if (run.lastTakenMs != seenTaken && run.lastTakenMs >= 0) { seenTaken = run.lastTakenMs; popup = if (run.lastTakenChest) "+50" else "+10"; pool.popupAt = el }
            if (run.lastHitMs != seenHit && run.lastHitMs >= 0) { seenHit = run.lastHitMs; popup = "−20"; pool.popupAt = el }
            if (popup != null && el - pool.popupAt > 900) popup = null
            val strokes = input.effort().strokes
            if (strokes != seenStrokes) { seenStrokes = strokes; pool.stroke(run.depth, input.reduced) }
        }
    }
    val s = input.s
    val ox = input.insets.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
    val oy = input.insets.calculateTopPadding()
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            frame.hashCode() // read the frame so that the scene is drawn again for every frame
            val u = s * density
            val el = input.elapsedMs()
            val dist = el / 1000f * DiveCourse.SPEED
            val sinceUpdate = ((el - run.updatedMs).coerceIn(0L, 120L)) / 1000f
            val depth = (run.depth + run.depthRate * sinceUpdate).coerceIn(DiveRun.MIN_DEPTH, DiveRun.MAX_DEPTH)
            val originX = ox.toPx(); val originY = oy.toPx()
            clipRect(right = originX + 590f * u) { drawScene(this, run, course.route, input, pool, u, originX, originY, dist, depth, el, cave) }
        }
        // the score and the messages, on top
        Box(Modifier.offset(ox + (62 * s).dp, oy + (30 * s).dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                GameText(points.toString(), 40f, s, weight = FontWeight.Bold, color = Color.White)
                GameText(stringResource(Res.string.dive_points), 14f, s, weight = FontWeight.Bold, color = Color(0xCCFFFFFF), modifier = Modifier.padding(bottom = (6 * s).dp))
                popup?.let { GameText(it, 26f, s, weight = FontWeight.Bold, color = if (it.startsWith("−")) Color(0xFFFFD0C8) else Color(0xFFFFF0A0), modifier = Modifier.padding(start = (8 * s).dp)) }
            }
        }
        Box(Modifier.offset(ox + (36 * s).dp, oy + (338 * s).dp)) {
            val effort = input.effort()
            FrameEffortLabel(effort.percent, effort.estimatedFtp, 12f, s, color = Color.White)
        }
    }
}

/** What is reused between frames: the bubbles, one path, and a few counters. */
private class Pool {
    val path = Path()
    val bx = FloatArray(24); val by = FloatArray(24); val bl = FloatArray(24); val br = FloatArray(24)
    var next = 0
    var popupAt = 0L
    var lurch = 0f
    var lurchAt = 0L

    fun stroke(depth: Float, reduced: Boolean) {
        if (reduced) return
        for (i in 0 until 4) {
            val k = next; next = (next + 1) % bx.size
            bx[k] = SUB_X - 36f - i * 8f; by[k] = yOf(depth) + 4f - i * 2f; bl[k] = 1f; br[k] = 6f - i
        }
        lurch = 7f
    }
}

private fun drawScene(d: DrawScope, run: DiveRun, route: DiveRoute, input: SceneInput, pool: Pool, u: Float, ox: Float, oy: Float, dist: Float, depth: Float, el: Long, cave: Boolean) {
    with(d) {
        fun px(x: Float) = ox + x * u
        fun py(y: Float) = oy + y * u
        val sceneRight = px(590f)
        // the sea (and the cave) fill the whole scene from the left edge of the screen
        val top = if (cave) Color(0xFF26324F) else Color(0xFFBFE8FF)
        val mid = if (cave) Color(0xFF202A47) else Color(0xFF6FB4EE)
        val bottom = if (cave) Color(0xFF1A2340) else Color(0xFF2F6FC0)
        drawRect(Brush.verticalGradient(0f to top, 0.4f to mid, 1f to bottom, startY = py(0f), endY = py(369f)), Offset(0f, 0f), Size(sceneRight, size.height))
        if (!cave) {
            // the surface and the seabed
            drawRect(Color(0xFFE8F6FF), Offset(0f, 0f), Size(sceneRight, py(TOP - 2f)))
            drawRect(Color(0xFFF2D9A8), Offset(0f, py(BOT)), Size(sceneRight, size.height - py(BOT)))
            drawRect(Color(0xFF8A6A3A), Offset(0f, py(BOT)), Size(sceneRight, 4f * u))
        }
        // light rays and far hills: slow, soft
        val shift = dist * 0.3f
        for (k in 0 until 4) {
            val x = ((k * 200f - shift) % 800f + 800f) % 800f - 100f
            pool.path.reset()
            pool.path.moveTo(px(x + 40f), py(TOP)); pool.path.lineTo(px(x + 80f), py(TOP)); pool.path.lineTo(px(x + 20f), py(BOT)); pool.path.lineTo(px(x - 20f), py(BOT)); pool.path.close()
            drawPath(pool.path, Color.White.copy(alpha = if (cave) 0.06f else 0.12f))
        }
        // weed, coral and crystals: green and soft, behind, never touched
        for (k in 0 until 16) {
            val wx = ((k * 97f - dist * 0.6f) % 1600f + 1600f) % 1600f - 100f
            if (wx > 640f) continue
            val sway = sin(el / 1000f * 1.5f + k) * 8f
            val h = 40f + (k % 4) * 14f
            if (cave) {
                val c = if (k % 2 == 0) Color(0xFF8FE0FF) else Color(0xFFC9A7F0)
                pool.path.reset()
                pool.path.moveTo(px(wx), py(BOT - 4f)); pool.path.lineTo(px(wx - 6f), py(BOT - h * 0.5f)); pool.path.lineTo(px(wx), py(BOT - h)); pool.path.lineTo(px(wx + 6f), py(BOT - h * 0.5f)); pool.path.close()
                drawPath(pool.path, c.copy(alpha = 0.55f))
            } else {
                val green = if (k % 3 == 0) Color(0xFF3FA66A) else if (k % 3 == 1) Color(0xFF4FB87A) else Color(0xFF6BC98C)
                pool.path.reset()
                pool.path.moveTo(px(wx), py(BOT + 2f))
                pool.path.quadraticTo(px(wx + sway), py(BOT - h * 0.5f), px(wx + sway * 0.6f), py(BOT - h))
                drawPath(pool.path, green.copy(alpha = 0.75f), style = Stroke(width = 5f * u, cap = StrokeCap.Round))
                if (k % 4 == 1) {
                    drawCircle(Color(0xFFF08AA8).copy(alpha = 0.7f), 7f * u, Offset(px(wx + 14f), py(BOT - 10f)))
                }
            }
        }
        // the clownfish: five at most, soft, behind everything that counts
        for (k in 0 until 5) {
            val speed = if (k % 2 == 0) 14f else -11f
            val fx = ((k * 150f + el / 1000f * speed - dist * 0.5f) % 760f + 760f) % 760f - 80f
            val fy = TOP + 60f + k * 46f + sin(el / 1000f * 1.6f + k) * 5f
            if (fx in -30f..620f) drawFish(this, pool, px(fx), py(fy), u, if (speed > 0) 1f else -1f)
        }
        // the things that count: rocks and walls, coins, chests
        val rocks = run.course.rocks
        for (r in rocks) {
            val sx0 = SUB_X + r.x0 - dist; val sx1 = SUB_X + r.x1 - dist
            if (sx1 < -40f || sx0 > 640f) continue
            drawRock(this, pool, px(sx0), px(sx1), py(yOf(r.d0)), py(yOf(r.d1)), u, cave, r.d0 <= 0.1f)
        }
        val prizes = run.course.prizes
        for (i in prizes.indices) {
            val p = prizes[i]
            val sx = SUB_X + p.x - dist
            if (sx < -30f || sx > 640f || run.isTaken(i)) continue
            if (p.chest) drawChest(this, px(sx), py(yOf(p.depth)), u) else drawCoin(this, px(sx), py(yOf(p.depth)), u)
        }
        // bubbles
        val dt = 1f / 60f
        for (i in pool.bx.indices) if (pool.bl[i] > 0f) {
            pool.bx[i] -= 40f * dt; pool.by[i] -= 14f * dt; pool.bl[i] -= dt * 0.8f
            drawCircle(Color.White.copy(alpha = pool.bl[i].coerceIn(0f, 1f)), pool.br[i] * u, Offset(px(pool.bx[i]), py(pool.by[i])), style = Stroke(2.2f * u))
        }
        // the submarine (blinking after a rock)
        pool.lurch *= 0.88f
        val blink = el < run.blinkUntilMs
        val visible = !blink || ((el / 80L) % 2L == 0L)
        if (visible) drawSub(this, px(SUB_X + pool.lurch), py(yOf(depth)), u, if (blink) Color(0xFFFF9A8A) else Color(0xFFFFC84A))
        // the gauge of the effort: the marker shows where the submarine is going
        val g = input.effort().percent
        drawRect(Color.White, Offset(px(14f), py(40f)), Size(12f * u, 290f * u))
        drawRect(Ink, Offset(px(14f), py(40f)), Size(12f * u, 290f * u), style = Stroke(2f * u))
        if (g != null) {
            val e = ((g - 45.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
            drawRect(Ink, Offset(px(8f), py(330f - e * 290f - 5f)), Size(24f * u, 10f * u))
        }
    }
}

private fun drawFish(d: DrawScope, pool: Pool, x: Float, y: Float, u: Float, dir: Float) {
    with(d) {
        val a = 0.85f
        drawOval(Color(0xFFFF8A3C).copy(alpha = a), Offset(x - 12f * u, y - 7f * u), Size(24f * u, 14f * u))
        pool.path.reset()
        pool.path.moveTo(x - dir * 10f * u, y); pool.path.lineTo(x - dir * 19f * u, y - 6f * u); pool.path.lineTo(x - dir * 19f * u, y + 6f * u); pool.path.close()
        drawPath(pool.path, Color(0xFFFF8A3C).copy(alpha = a))
        drawLine(Color.White.copy(alpha = a), Offset(x + dir * 3f * u, y - 6f * u), Offset(x + dir * 3f * u, y + 6f * u), 3f * u)
        drawLine(Color.White.copy(alpha = a), Offset(x - dir * 5f * u, y - 5f * u), Offset(x - dir * 5f * u, y + 5f * u), 3f * u)
        drawCircle(Ink.copy(alpha = a), 1.6f * u, Offset(x + dir * 8f * u, y - 2f * u))
    }
}

private fun drawRock(d: DrawScope, pool: Pool, x0: Float, x1: Float, y0: Float, y1: Float, u: Float, cave: Boolean, hanging: Boolean) {
    with(d) {
        val w = x1 - x0
        val e = w * 0.12f
        val fill = if (cave) Color(0xFF5A5470) else Color(0xFF8B8AA3)
        pool.path.reset()
        if (hanging) {
            pool.path.moveTo(x0, y0); pool.path.lineTo(x1, y0); pool.path.lineTo(x1 - e, y1 - (y1 - y0) * 0.25f); pool.path.lineTo(x0 + w * 0.5f, y1); pool.path.lineTo(x0 + e, y1 - (y1 - y0) * 0.2f)
        } else {
            pool.path.moveTo(x0, y1); pool.path.lineTo(x0 + e, y0 + (y1 - y0) * 0.2f); pool.path.lineTo(x0 + w * 0.5f, y0); pool.path.lineTo(x1 - e, y0 + (y1 - y0) * 0.25f); pool.path.lineTo(x1, y1)
        }
        pool.path.close()
        drawPath(pool.path, fill)
        drawPath(pool.path, Ink, style = Stroke(3f * u))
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
        drawRect(Color(0xFFA8672A), Offset(x - 22f * u, y - 14f * u), Size(44f * u, 28f * u))
        drawRect(Ink, Offset(x - 22f * u, y - 14f * u), Size(44f * u, 28f * u), style = Stroke(3f * u))
        drawRect(Color(0xFFFFC84A), Offset(x - 4f * u, y - 4f * u), Size(8f * u, 10f * u))
        drawRect(Ink, Offset(x - 22f * u, y - 3f * u), Size(44f * u, 2.5f * u))
    }
}

/** The submarine at ([x], [y]): the propeller and the bubbles are behind it (left), the window in front (right), because it sails to the right. */
private fun drawSub(d: DrawScope, x: Float, y: Float, u: Float, body: Color) {
    with(d) {
        drawRect(Ink, Offset(x - 2f * u, y - 22f * u), Size(4f * u, 8f * u))
        drawRect(Ink, Offset(x - 2f * u, y - 22f * u), Size(14f * u, 3.5f * u))
        drawOval(body, Offset(x - 38f * u, y - 15f * u), Size(76f * u, 30f * u))
        drawOval(Ink, Offset(x - 38f * u, y - 15f * u), Size(76f * u, 30f * u), style = Stroke(3f * u))
        drawCircle(Color(0xFFD9F0FF), 7f * u, Offset(x + 18f * u, y - 1f * u))
        drawCircle(Ink, 7f * u, Offset(x + 18f * u, y - 1f * u), style = Stroke(2.5f * u))
        drawCircle(Color(0xFFD9F0FF), 4f * u, Offset(x - 2f * u, y))
        drawCircle(Ink, 4f * u, Offset(x - 2f * u, y), style = Stroke(2.5f * u))
        drawLine(Ink, Offset(x - 38f * u, y), Offset(x - 48f * u, y - 8f * u), 3f * u)
        drawLine(Ink, Offset(x - 38f * u, y), Offset(x - 48f * u, y + 8f * u), 3f * u)
    }
}
