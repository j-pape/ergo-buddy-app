package nl.ergobuddy.ui.celebration

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.delay
import nl.ergobuddy.core.celebration.CELEBRATION_DURATION_MS
import nl.ergobuddy.core.celebration.CELEBRATION_STILL_MS
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import nl.ergobuddy.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The celebrations of a completed workout: drawn with Compose canvas primitives in the colours of the app (no assets, no libraries).
 * Every celebration is a pure function of time `t` in 0..1 (the whole animation), drawn from precomputed arrays: a frame allocates nothing of its own.
 */
@Composable
fun CelebrationOverlay(kind: CelebrationKind, onFinished: () -> Unit, modifier: Modifier = Modifier, freezeAt: Float? = null) {
    val animated = LocalAnimationsEnabled.current
    val fx = remember(kind) { Fx(kind) }
    val progress = remember(kind) { Animatable(0f) }
    LaunchedEffect(kind, animated, freezeAt) {
        if (freezeAt != null) return@LaunchedEffect // screenshots show one fixed moment and never finish
        if (animated) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(CELEBRATION_DURATION_MS.toInt(), easing = LinearEasing))
        } else {
            progress.snapTo(stillMoment(kind)) // system animations are off: one still picture for a moment
            delay(CELEBRATION_STILL_MS)
        }
        onFinished()
    }
    Canvas(modifier.fillMaxSize()) { fx.draw(this, freezeAt ?: progress.value) }
}

/** The moment of each celebration that shows best as a still picture. */
fun stillMoment(kind: CelebrationKind): Float = when (kind) {
    CelebrationKind.PARTY_POPPERS -> 0.30f
    CelebrationKind.UNICORN -> 0.50f
    CelebrationKind.FIREWORKS -> 0.45f
    CelebrationKind.ROWING_BOAT -> 0.50f
    CelebrationKind.BALLOONS -> 0.45f
    CelebrationKind.TROPHY -> 0.55f
}

/**
 * The party popper of the "Klaar!" tile, its mouth up and to the left, into the screen. It stands still; what it shoots at the very end flies over
 * the whole screen and is drawn there.
 */
@Composable
fun PopperIcon(modifier: Modifier = Modifier) {
    val path = remember { Path() }
    Canvas(modifier) {
        val h = size.height
        val mouth = Offset(size.width - h * TILE_MOUTH_FROM_RIGHT, h * TILE_MOUTH_FROM_TOP)
        partyPopper(path, mouth, h * 0.66f, TILE_ANGLE)
        // a few bits just out of the mouth and a curl of streamer: this is what tells a popper from a cone
        drawCircle(Palette.high, h * 0.05f, mouth + Offset(-h * 0.2f, -h * 0.24f))
        drawCircle(Palette.low, h * 0.045f, mouth + Offset(-h * 0.33f, h * 0.04f))
        drawCircle(Palette.good, h * 0.045f, mouth + Offset(h * 0.06f, -h * 0.34f))
        path.rewind()
        path.moveTo(mouth.x - h * 0.06f, mouth.y - h * 0.1f)
        path.quadraticTo(mouth.x - h * 0.32f, mouth.y - h * 0.1f, mouth.x - h * 0.24f, mouth.y - h * 0.26f)
        path.quadraticTo(mouth.x - h * 0.18f, mouth.y - h * 0.4f, mouth.x - h * 0.34f, mouth.y - h * 0.4f)
        drawPath(path, Palette.zone6, style = Stroke(h * 0.045f, cap = StrokeCap.Round))
    }
}

/** Where the mouth of [PopperIcon] is, as parts of its height, and which way it points (0 = right, -90 = up). */
const val TILE_MOUTH_FROM_RIGHT = 0.62f
const val TILE_MOUTH_FROM_TOP = 0.5f
private const val TILE_ANGLE = -142f

/** A party popper: a striped cone of [length] with its round opening at [mouth], pointing [angleDeg]. [path] is reused. */
internal fun DrawScope.partyPopper(path: Path, mouth: Offset, length: Float, angleDeg: Float, recoil: Float = 0f) {
    val half = length * 0.34f
    rotate(angleDeg, mouth) {
        // drawn lying down, the mouth to the right, then turned
        val tip = mouth.x - length - length * 0.12f * recoil
        val end = mouth.x - length * 0.12f * recoil
        fun cone() {
            path.rewind()
            path.moveTo(tip, mouth.y); path.lineTo(end, mouth.y - half); path.lineTo(end, mouth.y + half); path.close()
        }
        cone()
        drawPath(path, Palette.accent)
        clipPath(path) {
            for ((i, at) in floatArrayOf(0.34f, 0.6f, 0.86f).withIndex()) {
                val x = tip + length * at
                drawLine(if (i == 1) Palette.good else Palette.high, Offset(x + half * 0.5f, mouth.y - half), Offset(x - half * 0.5f, mouth.y + half), length * 0.11f)
            }
        }
        cone()
        drawPath(path, Palette.ink, style = Stroke(length * 0.045f, join = StrokeJoin.Round))
        val rim = length * 0.13f
        drawOval(Palette.dark, Offset(end - rim, mouth.y - half), Size(rim * 2f, half * 2f))
        drawOval(Palette.ink, Offset(end - rim, mouth.y - half), Size(rim * 2f, half * 2f), style = Stroke(length * 0.06f))
    }
}

/** One piece of confetti: a small rectangle that tumbles (its width follows a cosine like a flipping paper). */
internal fun DrawScope.confettiPiece(color: Color, x: Float, y: Float, size: Float, spin: Float, flip: Float) {
    rotate(spin, Offset(x, y)) {
        val w = size * (0.25f + 0.75f * abs(cos(flip)))
        drawRect(color, Offset(x - w / 2f, y - size / 2f), Size(w, size * 1.6f))
    }
}

internal val confettiColors get() = palette

private val palette = arrayOf(Palette.accent, Palette.high, Palette.low, Palette.good, Palette.zone6, Color(0xFFFF7AB6), Color(0xFFFF9A4A))
private val fireColors = arrayOf(Color(0xFFFFC84A), Color(0xFFFF5A7A), Color(0xFF5CC8FF), Color(0xFF7CFF9B), Color(0xFFD08CFF), Color(0xFFFF9A4A), Color(0xFFFFE86B))
private val rainbow = arrayOf(Color(0xFFE8472B), Color(0xFFFF9A4A), Color(0xFFFFC84A), Color(0xFF11A05A), Color(0xFF2B6EF2), Color(0xFFA24BD6))
private const val TWO_PI = (2 * PI).toFloat()
private const val TOTAL_S = CELEBRATION_DURATION_MS / 1000f

private fun clamp01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun fadeOut(t: Float) = clamp01((1f - t) / 0.12f)
private fun easeOutBack(x: Float): Float { val c = 1.70158f; val y = x - 1f; return 1f + (c + 1f) * y * y * y + c * y * y }

/** Precomputed random numbers and the reusable path of one celebration. Created once per celebration. */
private class Fx(val kind: CelebrationKind) {
    private val n = 320
    private val r1 = FloatArray(n); private val r2 = FloatArray(n); private val r3 = FloatArray(n); private val r4 = FloatArray(n); private val r5 = FloatArray(n)
    private val path = Path()

    init {
        val rnd = Random(kind.ordinal * 7919 + 13)
        for (i in 0 until n) { r1[i] = rnd.nextFloat(); r2[i] = rnd.nextFloat(); r3[i] = rnd.nextFloat(); r4[i] = rnd.nextFloat(); r5[i] = rnd.nextFloat() }
    }

    fun draw(s: DrawScope, t: Float) {
        when (kind) {
            CelebrationKind.PARTY_POPPERS -> poppers(s, t)
            CelebrationKind.UNICORN -> unicorn(s, t)
            CelebrationKind.FIREWORKS -> fireworks(s, t)
            CelebrationKind.ROWING_BOAT -> boat(s, t)
            CelebrationKind.BALLOONS -> balloons(s, t)
            CelebrationKind.TROPHY -> trophy(s, t)
        }
    }

    // ---- shared pieces

    // ---- 1. two party poppers

    private fun poppers(s: DrawScope, t: Float) {
        val w = s.size.width; val h = s.size.height
        val unit = min(h, w * 1.3f)
        val csize = unit * 0.13f
        val bursts = floatArrayOf(0.04f, 0.30f, 0.56f)
        val perBurst = 40
        val fade = fadeOut(t)
        for (side in 0..1) {
            val dir = if (side == 0) 1f else -1f
            val angle = if (side == 0) -58f else -122f
            val bx = if (side == 0) csize * 1.1f else w - csize * 1.1f
            val by = h - csize * 1.4f
            var recoil = 0f
            for (b in bursts) { val d = t - b; if (d in 0f..0.05f) recoil = max(recoil, 1f - d / 0.05f) }
            with(s) { partyPopper(path, Offset(bx, by), csize * 1.3f, angle, recoil) }
            for (bi in 0 until bursts.size) {
                val tau = (t - bursts[bi]) * TOTAL_S
                if (tau < 0f) continue
                for (k in 0 until perBurst) {
                    val i = (side * bursts.size + bi) * perBurst + k
                    val ang = (-58f + (r1[i] - 0.5f) * 50f) * (PI.toFloat() / 180f)
                    val sp = unit * (0.9f + r2[i] * 1.1f)
                    val kd = 1.6f
                    val d = (1f - exp(-kd * tau)) / kd
                    val vt = unit * (0.10f + r3[i] * 0.08f)
                    val x = bx + dir * cos(ang) * sp * d + sin(tau * (3f + r4[i] * 3f) + r5[i] * TWO_PI) * w * 0.012f
                    val y = by + sin(ang) * sp * d + vt * (tau - d)
                    if (y > h + 20f) continue
                    with(s) { confettiPiece(palette[i % palette.size].copy(alpha = fade), x, y, unit * (0.012f + r3[i] * 0.012f), tau * (120f + r4[i] * 300f) * dir, tau * (4f + r2[i] * 5f)) }
                }
            }
        }
    }

    // ---- 2. unicorn with a rainbow trail

    private fun unicorn(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        val u = min(h * 0.17f, w * 0.26f)
        val ux = lerp(-1.3f * u, w + 1.5f * u, clamp01((t - 0.02f) / 0.96f))
        fun laneY(x: Float) = h * 0.5f + sin(x / w * 7f) * h * 0.06f
        val gallop = t * TOTAL_S * 9f
        val uy = laneY(ux) + sin(gallop) * u * 0.08f
        // trail: six bands that follow the lane the unicorn rode
        val seg = 34
        val step = u * 0.17f
        for (b in 0 until rainbow.size) {
            val off = (b - 2.5f) * u * 0.13f
            for (k in 0 until seg) {
                val x0 = ux - u * 0.9f - k * step
                val x1 = x0 - step
                if (x0 < 0f) break
                val a = (1f - k / seg.toFloat()) * 0.85f * fadeOut(t)
                drawLine(rainbow[b].copy(alpha = a), Offset(x0, laneY(x0) + off), Offset(x1, laneY(x1) + off), u * 0.14f, StrokeCap.Round)
            }
        }
        for (i in 0 until 16) { // glitter in the trail
            val x = ux - u * (1.2f + r1[i] * 5.5f)
            if (x < 0f) continue
            val tw = 0.5f + 0.5f * sin(t * TOTAL_S * 6f + r2[i] * TWO_PI)
            drawCircle(Color.White.copy(alpha = 0.9f * tw * fadeOut(t)), u * (0.025f + 0.03f * r3[i]), Offset(x, laneY(x) + (r4[i] - 0.5f) * u * 1.1f))
        }
        translate(ux, uy) {
            val body = Color(0xFFFFFFFF); val shade = Color(0xFFD3C8EE); val line = Palette.ink
            // far legs, body, near legs
            for (leg in 0 until 4) {
                val front = leg >= 2
                val hx = if (front) 0.55f else -0.55f
                val a = sin(gallop + leg * 1.6f) * 0.75f
                val far = leg % 2 == 0
                val from = Offset(hx * u, 0.22f * u)
                val to = Offset(from.x + sin(a) * 0.75f * u, from.y + cos(a) * 0.75f * u)
                drawLine(if (far) shade else body, from, to, u * 0.17f, StrokeCap.Round)
                drawCircle(line, u * 0.085f, to)
            }
            drawOval(body, Offset(-0.85f * u, -0.38f * u), Size(1.7f * u, 0.82f * u))
            drawLine(body, Offset(0.55f * u, -0.1f * u), Offset(0.95f * u, -0.62f * u), u * 0.42f, StrokeCap.Round)
            drawOval(body, Offset(0.82f * u, -0.95f * u), Size(0.72f * u, 0.46f * u))
            drawCircle(Color(0xFFFFB3C9), u * 0.07f, Offset(1.45f * u, -0.69f * u))
            drawCircle(line, u * 0.055f, Offset(1.18f * u, -0.78f * u))
            // ear and horn
            drawLine(body, Offset(0.98f * u, -0.9f * u), Offset(0.93f * u, -1.12f * u), u * 0.1f, StrokeCap.Round)
            path.rewind()
            path.moveTo(1.08f * u, -0.93f * u); path.lineTo(1.28f * u, -0.88f * u); path.lineTo(1.5f * u, -1.5f * u); path.close()
            drawPath(path, Palette.accent)
            // rainbow mane and tail
            for (b in 0 until rainbow.size) {
                val o = (b - 2.5f) * 0.075f * u
                val wave = sin(gallop * 0.9f + b * 0.6f) * 0.12f * u
                drawLine(rainbow[b], Offset(0.78f * u, -0.78f * u + o), Offset(0.35f * u, -0.78f * u + o + wave), u * 0.1f, StrokeCap.Round)
                drawLine(rainbow[b], Offset(0.35f * u, -0.78f * u + o + wave), Offset(0.02f * u, -0.45f * u + o - wave), u * 0.1f, StrokeCap.Round)
                drawLine(rainbow[b], Offset(-0.8f * u, -0.2f * u + o), Offset(-1.15f * u, 0f + o + wave), u * 0.1f, StrokeCap.Round)
                drawLine(rainbow[b], Offset(-1.15f * u, 0f + o + wave), Offset(-1.45f * u, 0.38f * u + o - wave), u * 0.1f, StrokeCap.Round)
            }
        }
    }

    // ---- 3. fireworks

    private fun fireworks(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        val u = min(h, w * 1.2f)
        // a soft dark sky for the duration, so the sparks show on the light background
        drawRect(Color(0xFF14102B).copy(alpha = 0.96f * clamp01(t / 0.06f) * fadeOut(t)))
        val count = 7
        for (b in 0 until count) {
            val t0 = 0.08f + b * 0.12f
            val cx = w * (0.15f + r1[b] * 0.7f)
            val cy = h * (0.18f + r2[b] * 0.32f)
            val color = fireColors[b % fireColors.size]
            val rise = (t0 - t) / 0.10f
            if (rise in 0f..1f) { // the rocket
                val y = lerp(cy, h, rise * rise)
                drawLine(Palette.accent, Offset(cx, y), Offset(cx, y + u * 0.05f), u * 0.012f, StrokeCap.Round)
            }
            val tau = (t - t0) * TOTAL_S
            if (tau < 0f || tau > 2.2f) continue
            val a = kotlin.math.sqrt(clamp01(1f - tau / 2.2f)) * fadeOut(t)
            val sparks = 36
            for (k in 0 until sparks) {
                val i = b * sparks + k
                val ang = TWO_PI * k / sparks + r3[i] * 0.2f
                val reach = u * (0.2f + 0.16f * r4[i])
                val d = (1f - exp(-3.2f * tau)) * reach
                val dTail = (1f - exp(-3.2f * (tau - 0.09f).coerceAtLeast(0f))) * reach
                val sag = u * 0.09f * tau * tau
                val c = (if (k % 4 == 0) Color.White else color).copy(alpha = a)
                val head = Offset(cx + cos(ang) * d, cy + sin(ang) * d + sag)
                val tail = Offset(cx + cos(ang) * dTail, cy + sin(ang) * dTail + u * 0.09f * (tau - 0.09f).coerceAtLeast(0f).let { it * it })
                drawLine(c.copy(alpha = a * 0.55f), tail, head, u * 0.011f, StrokeCap.Round) // a short streak behind each spark
                drawCircle(c, u * (0.011f + 0.007f * (1f - tau / 2.2f)), head)
            }
            drawCircle(Color.White.copy(alpha = clamp01(1f - tau * 5f) * 0.9f), u * 0.05f * (1f - tau * 4f).coerceAtLeast(0f), Offset(cx, cy))
        }
    }

    // ---- 4. rowing boat

    private fun boat(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        val fade = fadeOut(t)
        val waterY = h * 0.66f
        // sun
        val sun = Offset(w * 0.84f, h * 0.2f)
        for (k in 0 until 12) {
            val a = TWO_PI * k / 12f + t * 1.2f
            drawLine(Palette.accent.copy(alpha = 0.7f * fade), sun + Offset(cos(a), sin(a)) * (h * 0.1f), sun + Offset(cos(a), sin(a)) * (h * 0.15f), h * 0.01f, StrokeCap.Round)
        }
        drawCircle(Palette.accent.copy(alpha = fade), h * 0.075f, sun)
        // water
        drawRect(Color(0xFFA9D4FF).copy(alpha = fade), Offset(0f, waterY), Size(w, h - waterY))
        val phase = t * TOTAL_S
        for (row in 0 until 4) {
            val y0 = waterY + (row + 1) * (h - waterY) / 5f
            val segs = 36
            for (k in 0 until segs) {
                val x0 = w * k / segs; val x1 = w * (k + 1) / segs
                val a0 = sin(x0 / w * 18f - phase * 2f * (1f + row * 0.2f) + row) * h * 0.012f
                val a1 = sin(x1 / w * 18f - phase * 2f * (1f + row * 0.2f) + row) * h * 0.012f
                drawLine(Color(0xFF5B9BF0).copy(alpha = 0.8f * fade), Offset(x0, y0 + a0), Offset(x1, y0 + a1), h * 0.006f, StrokeCap.Round)
            }
        }
        // the boat: length follows the screen
        val len = min(w * 0.62f, h * 0.95f)
        val bx = lerp(-len * 1.05f, w + len * 0.1f, clamp01((t - 0.02f) / 0.96f))
        val by = waterY - len * 0.035f + sin(phase * 3f) * h * 0.004f
        // wake
        for (side in 0..1) {
            val dir = if (side == 0) -1f else 1f
            drawLine(Color.White.copy(alpha = 0.75f * fade), Offset(bx, by + len * 0.05f), Offset(bx - len * 0.5f, by + len * 0.05f + dir * len * 0.06f + len * 0.04f), h * 0.008f, StrokeCap.Round)
        }
        drawRoundRect(Palette.dark, Offset(bx, by), Size(len, len * 0.075f), CornerRadius(len * 0.04f))
        drawRect(Palette.accent, Offset(bx + len * 0.05f, by + len * 0.012f), Size(len * 0.9f, len * 0.012f))
        val stroke = phase / 1.15f * TWO_PI
        val rowers = 4
        for (r in 0 until rowers) {
            val sx = bx + len * (0.2f + 0.19f * r)
            val sy = by
            val lean = sin(stroke) // -1 = catch (forward), +1 = finish (back)
            val hip = Offset(sx, sy - len * 0.012f)
            val shoulder = Offset(sx - lean * len * 0.035f, sy - len * 0.095f)
            drawLine(palette[(r + 1) % palette.size], hip, shoulder, len * 0.028f, StrokeCap.Round)
            drawCircle(Color(0xFFF2C9A0), len * 0.022f, Offset(shoulder.x - lean * len * 0.005f, shoulder.y - len * 0.03f))
            // oar: handle in the boat, blade in the water, pivoting on the rigger
            val pivot = Offset(sx + len * 0.02f, sy - len * 0.008f)
            val a = -lean * 0.55f
            val blade = Offset(pivot.x + sin(a) * len * 0.27f, pivot.y + cos(a) * len * 0.25f)
            val handle = Offset(pivot.x - sin(a) * len * 0.05f, pivot.y - cos(a) * len * 0.05f)
            drawLine(Palette.mute, handle, blade, len * 0.009f, StrokeCap.Round)
            drawLine(Palette.good, blade, Offset(blade.x + sin(a) * len * 0.035f, blade.y + cos(a) * len * 0.035f), len * 0.03f, StrokeCap.Round)
            drawLine(Color(0xFFF2C9A0), shoulder, handle, len * 0.014f, StrokeCap.Round) // arm to the oar handle
        }
        for (k in 0 until 18) { // spray
            val tt = (phase * 0.9f + r1[k]) % 1f
            val x = bx + len * (0.2f + 0.19f * (k % rowers)) + sin(stroke) * 0
            drawCircle(Color.White.copy(alpha = (1f - tt) * 0.8f * fade), h * 0.006f, Offset(x + (r2[k] - 0.3f) * len * 0.25f, waterY - tt * (1f - tt) * h * 0.2f + 0.002f * h))
        }
    }

    // ---- 5. balloons

    private fun balloons(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        val count = 18
        val rBase = min(h * 0.06f, w * 0.085f)
        for (i in 0 until count) {
            val delay = r1[i] * 0.3f
            val dur = 0.55f + r2[i] * 0.12f
            val p = (t - delay) / dur
            if (p < 0f || p > 1f) continue
            val r = rBase * (0.8f + r3[i] * 0.5f)
            val y = lerp(h + r * 3.4f, -r * 1.6f, p)
            val x = w * (0.06f + 0.88f * r4[i]) + sin(p * 9f + r5[i] * TWO_PI) * w * 0.018f
            val c = palette[i % palette.size]
            val bottom = Offset(x, y + r * 1.2f)
            var prev = bottom
            for (k in 1..4) { // wavy string
                val next = Offset(x + sin(p * 12f + k * 1.3f + i) * r * 0.25f, bottom.y + k * r * 0.55f)
                drawLine(Palette.mute.copy(alpha = 0.7f), prev, next, r * 0.05f, StrokeCap.Round)
                prev = next
            }
            drawOval(c, Offset(x - r, y - r * 1.2f), Size(r * 2f, r * 2.4f))
            path.rewind()
            path.moveTo(x, y + r * 1.15f); path.lineTo(x - r * 0.16f, y + r * 1.4f); path.lineTo(x + r * 0.16f, y + r * 1.4f); path.close()
            drawPath(path, c)
            drawOval(Color.White.copy(alpha = 0.5f), Offset(x - r * 0.55f, y - r * 0.8f), Size(r * 0.38f, r * 0.62f))
        }
    }

    // ---- 6. trophy

    private fun trophy(s: DrawScope, t: Float) = with(s) {
        val w = size.width; val h = size.height
        val fade = fadeOut(t)
        val c = Offset(w / 2f, h * 0.5f)
        val big = min(w, h) * 0.3f
        val appear = easeOutBack(clamp01((t - 0.04f) / 0.2f))
        val k = big * appear
        val gold = Color(0xFFFFC84A); val goldDark = Color(0xFFE0A21F)
        // rays
        val reach = max(w, h)
        for (i in 0 until 14) {
            val a = TWO_PI * i / 14f + t * 0.9f
            drawLine(Palette.accent.copy(alpha = 0.22f * fade * clamp01(appear)), c, c + Offset(cos(a), sin(a)) * reach, big * 0.16f, StrokeCap.Butt)
        }
        translate(c.x, c.y - k * 0.1f) {
            // handles
            val hc = goldDark
            drawLine(hc, Offset(-0.55f * k, -0.55f * k), Offset(-0.85f * k, -0.45f * k), k * 0.09f, StrokeCap.Round)
            drawLine(hc, Offset(-0.85f * k, -0.45f * k), Offset(-0.8f * k, -0.1f * k), k * 0.09f, StrokeCap.Round)
            drawLine(hc, Offset(-0.8f * k, -0.1f * k), Offset(-0.48f * k, 0.02f * k), k * 0.09f, StrokeCap.Round)
            drawLine(hc, Offset(0.55f * k, -0.55f * k), Offset(0.85f * k, -0.45f * k), k * 0.09f, StrokeCap.Round)
            drawLine(hc, Offset(0.85f * k, -0.45f * k), Offset(0.8f * k, -0.1f * k), k * 0.09f, StrokeCap.Round)
            drawLine(hc, Offset(0.8f * k, -0.1f * k), Offset(0.48f * k, 0.02f * k), k * 0.09f, StrokeCap.Round)
            // bowl, stem, base
            drawRect(goldDark, Offset(-0.1f * k, 0.38f * k), Size(0.2f * k, 0.28f * k))
            drawRoundRect(gold, Offset(-0.42f * k, 0.62f * k), Size(0.84f * k, 0.16f * k), CornerRadius(k * 0.05f))
            drawRoundRect(goldDark, Offset(-0.3f * k, 0.5f * k), Size(0.6f * k, 0.14f * k), CornerRadius(k * 0.04f))
            drawArc(gold, 0f, 180f, true, Offset(-0.58f * k, -1.8f * k), Size(1.16f * k, 2.2f * k)) // lower half of an ellipse centred on the rim line
            drawRoundRect(Color(0xFFFFE08A), Offset(-0.62f * k, -0.78f * k), Size(1.24f * k, 0.12f * k), CornerRadius(k * 0.05f))
            drawOval(Color.White.copy(alpha = 0.35f), Offset(-0.42f * k, -0.58f * k), Size(0.14f * k, 0.5f * k))
            // star on the bowl
            path.rewind()
            for (j in 0 until 10) {
                val a = -PI.toFloat() / 2f + j * PI.toFloat() / 5f
                val rr = if (j % 2 == 0) 0.2f * k else 0.085f * k
                val px = cos(a) * rr; val py = -0.22f * k + sin(a) * rr
                if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            drawPath(path, Palette.high)
        }
        // sparkles
        for (i in 0 until 14) {
            val a = TWO_PI * r1[i]
            val dist = big * (1.15f + r2[i] * 1.2f)
            val p = c + Offset(cos(a) * dist * 1.3f, sin(a) * dist * 0.85f)
            val tw = max(0f, sin(t * TOTAL_S * 3f + r3[i] * TWO_PI))
            val sz = big * 0.12f * tw * clamp01(appear)
            if (sz < 1f) continue
            val col = Color.White.copy(alpha = fade)
            drawLine(col, Offset(p.x - sz, p.y), Offset(p.x + sz, p.y), big * 0.025f, StrokeCap.Round)
            drawLine(col, Offset(p.x, p.y - sz), Offset(p.x, p.y + sz), big * 0.025f, StrokeCap.Round)
            drawCircle(Palette.accent.copy(alpha = fade), big * 0.03f * tw, p)
        }
    }
}
