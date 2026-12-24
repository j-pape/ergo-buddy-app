package nl.ergobuddy.ui.workout

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import nl.ergobuddy.ui.celebration.confettiColors
import nl.ergobuddy.ui.celebration.confettiPiece
import nl.ergobuddy.ui.theme.LocalAnimationsEnabled
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** One pop a second in the last three: "drie, twee, een". */
private const val POPS = 3
private const val LIFE_MS = 1_700L
/** A grid of places over the whole screen, one piece of a shot thrown at each: so it really is everywhere. */
private const val COLUMNS = 8
private const val ROWS = 5
private const val PIECES = COLUMNS * ROWS
private const val STREAMERS = 3
/** When a piece is at its place, and how fast it falls after, in design pixels a second. */
private const val AT_PLACE_S = 0.75f
private const val FALL = 300f
private const val DRAG = 2.0f
/** Over the big time and over "Klaar!" the confetti is this faint. */
private const val FAINT = 0.12f
/** Nothing is left in the air when the workout ends: the celebration starts on a clean screen. */
private const val GONE_BEFORE_END_MS = 250f

/** A pop that was fired: number [n] (3, 2, 1 = the second it belongs to), at [atMs] on the frame clock. */
private class Pop(val n: Int, val atMs: Long)

/**
 * The shots of the party popper in the last three seconds, over the whole screen. It takes no touches, and only this canvas is drawn again for a
 * frame. [remainingMs] of the whole workout (an estimate when it ends on a distance); no new shot while it does not run. With the system animations
 * off nothing flies. [mouth] and [keepClear] (what has to stay readable) are in design pixels of the screen that starts at [originX], [originY].
 */
@Composable
internal fun FinalPops(remainingMs: Long, running: Boolean, originX: Dp, originY: Dp, scale: Float, mouth: Offset, keepClear: List<Rect>) {
    if (!LocalAnimationsEnabled.current) return
    val pops = remember { mutableStateListOf<Pop>() }
    val fired = remember { BooleanArray(POPS + 1) }
    var now by remember { mutableLongStateOf(0L) }
    val due = running && remainingMs in 1..POPS * 1_000L
    LaunchedEffect(due, remainingMs) {
        if (!due) return@LaunchedEffect
        val frame = withFrameMillis { it }
        for (n in POPS downTo 1) {
            // how long ago this second began; a shot that is over already is not fired after all
            val age = n * 1_000L - remainingMs
            if (age >= 0 && age < LIFE_MS && !fired[n]) {
                fired[n] = true
                pops += Pop(n, frame - age)
            }
        }
        if (now == 0L) now = frame
    }
    LaunchedEffect(pops.size) {
        while (pops.any { now - it.atMs < LIFE_MS }) now = withFrameMillis { it }
    }
    val sky = remember { Sky() }
    Canvas(Modifier.fillMaxSize()) {
        // design pixels to screen pixels
        sky.u = scale * density
        sky.origin = Offset(originX.toPx(), originY.toPx())
        sky.mouth = sky.origin + mouth * sky.u
        sky.clear = keepClear
        for (pop in pops) pop(sky, pop.n, now - pop.atMs)
    }
}

/** What all shots share: fixed random numbers, so that a shot looks the same every time, where things are on this screen. */
private class Sky {
    private val random = Random(23)
    val r = Array(5) { FloatArray((POPS + 1) * PIECES) { random.nextFloat() } }
    var u = 1f
    var origin = Offset.Zero
    var mouth = Offset.Zero
    var clear: List<Rect> = emptyList()

    /** How much of a piece at [p] shows: little over what has to stay readable. */
    fun shows(p: Offset): Float {
        val x = (p.x - origin.x) / u
        val y = (p.y - origin.y) / u
        return if (clear.any { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }) FAINT else 1f
    }
}

private fun travelled(t: Float) = (1f - exp(-DRAG * t)) / DRAG

private fun DrawScope.pop(sky: Sky, n: Int, ageMs: Long) {
    if (ageMs < 0 || ageMs >= LIFE_MS) return
    val t = ageMs / 1000f
    // gone in time for the end of the workout, whatever its own life
    val alpha = minOf((LIFE_MS - ageMs) / 450f, (n * 1_000f - ageMs - GONE_BEFORE_END_MS) / 250f).coerceIn(0f, 1f)
    if (alpha <= 0f) return
    val u = sky.u
    val mouth = sky.mouth
    /** Thrown so that it is at [place] after a moment, slowed by the air, then falling. */
    fun speed(place: Offset) = (place - mouth - Offset(0f, FALL * u * (AT_PLACE_S - travelled(AT_PLACE_S)))) / travelled(AT_PLACE_S)
    fun at(v: Offset, time: Float) = mouth + v * travelled(time) + Offset(0f, FALL * u * (time - travelled(time)))
    val (r1, r2, r3, r4, r5) = sky.r
    for (k in 0 until PIECES) {
        val i = n * PIECES + k
        val place = Offset(size.width * (0.01f + 0.94f * (k % COLUMNS + r1[i]) / COLUMNS), size.height * (0.02f + 0.86f * (k / COLUMNS + r2[i]) / ROWS))
        val p = at(speed(place), t)
        if (p.y > size.height) continue
        val color = confettiColors[i % confettiColors.size].copy(alpha = alpha * sky.shows(p))
        val big = (12f + r3[i] * 7f) * u
        val spin = t * (120f + r4[i] * 300f) + r5[i] * 360f
        when (k % 5) {
            0 -> drawCircle(color, big * 0.45f, p)
            1 -> { // a curl of paper
                rotate(spin, p) { drawArc(color, 0f, 250f, false, p - Offset(big * 0.6f, big * 0.6f), Size(big * 1.2f, big * 1.2f), style = Stroke(big * 0.3f, cap = StrokeCap.Round)) }
            }
            else -> confettiPiece(color, p.x, p.y, big, spin, t * (5f + r5[i] * 5f) + r4[i] * 6f)
        }
    }
    for (k in 0 until STREAMERS) {
        val i = n * PIECES + k * 7
        // one towards the top left, one far to the left, one over the middle
        val place = Offset(size.width * (0.12f + 0.24f * k + 0.1f * r1[i]), size.height * (floatArrayOf(0.5f, 0.12f, 0.3f)[(k + n) % 3] + 0.1f * r2[i]))
        streamer(sky, speed(place), t, ::at, confettiColors[(n * 2 + k) % confettiColors.size], alpha, r3[i] * 6f)
    }
}

/** A curly ribbon behind a head that flies like a piece of confetti: a corkscrew, seen from the side. */
private fun DrawScope.streamer(sky: Sky, v: Offset, t: Float, at: (Offset, Float) -> Offset, color: Color, alpha: Float, turn: Float) {
    val u = sky.u
    val head = at(v, t)
    val ahead = at(v, t + 0.04f) - head
    val length = ahead.getDistance()
    if (length == 0f) return
    val along = ahead / length
    val across = Offset(-along.y, along.x)
    // it pays out from the mouth
    val long = minOf((head - sky.mouth).getDistance(), 170f * u)
    var last = head
    for (step in 0..48) {
        val s = step / 48f
        val phase = s * 18f + turn - t * 9f
        val p = head - along * (s * long - sin(phase) * 19f * u) + across * (cos(phase) * 14f * u)
        if (step > 0) {
            // drawn in short pieces, so that it can thin out over the time and the word
            drawLine(color.copy(alpha = alpha * sky.shows(p)), last, p, (8f - 3f * s) * u, StrokeCap.Round)
        }
        last = p
    }
}
