package nl.ergobuddy.ui.workout

import kotlin.time.TimeSource
import kotlin.time.TimeMark
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.GlyphIcon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.present.GaugeModel
import nl.ergobuddy.core.present.MetricUnit
import nl.ergobuddy.core.present.blockIntensity
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.ui.theme.DText
import nl.ergobuddy.ui.theme.LocalDesignScale
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.theme.onZoneColor
import nl.ergobuddy.ui.theme.at
import nl.ergobuddy.ui.theme.du
import nl.ergobuddy.ui.theme.su
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A white rounded card with the soft warm shadow of the design. */
@Composable
fun Card(x: Float, y: Float, w: Float, h: Float, radius: Float = 30f, bg: Color = Palette.card, ring: Color? = null, content: @Composable () -> Unit) {
    if (ring != null) {
        // the ring sits outside the card (a 5 px "box-shadow spread" in the design)
        Box(Modifier.at(x - 5f, y - 5f, w + 10f, h + 10f).clip(RoundedCornerShape(du(radius + 5f))).background(ring))
    }
    val shape = RoundedCornerShape(du(radius))
    val m = Modifier.at(x, y, w, h)
        .shadow(du(8f), shape, ambientColor = Palette.shadow.copy(alpha = .25f), spotColor = Palette.shadow.copy(alpha = .25f))
        .clip(shape).background(bg)
    Box(m, content = { content() })
}

fun statusColor(s: TargetStatus): Color = when (s) {
    TargetStatus.IN_RANGE -> Palette.good
    TargetStatus.TOO_LOW -> Palette.low
    TargetStatus.TOO_HIGH -> Palette.high
    TargetStatus.NO_DATA -> Palette.mute
}

fun statusSoft(s: TargetStatus): Color = when (s) {
    TargetStatus.IN_RANGE -> Palette.softIn
    TargetStatus.TOO_LOW -> Palette.softLow
    TargetStatus.TOO_HIGH -> Palette.softHigh
    TargetStatus.NO_DATA -> Palette.neutralArc
}

// ---------------------------------------------------------------- total band

@Composable
fun TimelineCanvas(workout: Workout, currentIndex: Int, blockFraction: Float, modifier: Modifier) {
    val maxI = workout.blocks.maxOf { blockIntensity(it) } * 1.05
    val total = workout.blocks.sumOf { it.durationSec }.toDouble()
    Canvas(modifier) {
        val u = size.width / 818f // the design's timeline is 818 px wide
        // long interval series have many blocks: the gaps never take more than a quarter of the width
        val gap = minOf(6f * u, size.width * .25f / workout.blocks.size)
        val usable = size.width - gap * (workout.blocks.size - 1)
        val chartH = size.height - 12f * u
        val top0 = 12f * u
        var x = 0f
        workout.blocks.forEachIndexed { i, b ->
            val w = (b.durationSec / total * usable).toFloat()
            val h = (max(.2, blockIntensity(b) / maxI) * chartH).toFloat()
            val y = top0 + chartH - h
            val r = CornerRadius(12f * u, 12f * u)
            when {
                i < currentIndex -> drawRoundRect(Palette.tlDone, Offset(x, y), Size(w, h), r)
                i > currentIndex -> drawRoundRect(Palette.tlTodo, Offset(x, y), Size(w, h), r)
                else -> {
                    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, r)) }
                    clipPath(clip) {
                        drawRect(Palette.tlCurBg, Offset(x, y), Size(w, h))
                        drawRect(Palette.good, Offset(x, y), Size(w * blockFraction, h))
                    }
                    drawRoundRect(Palette.good, Offset(x - 2 * u, y - 2 * u), Size(w + 4 * u, h + 4 * u), CornerRadius(14f * u, 14f * u), style = Stroke(3f * u))
                    val cx = x + w * blockFraction
                    drawCircle(Color.White, 9f * u, Offset(cx, y))
                    drawCircle(Palette.good, 9f * u, Offset(cx, y), style = Stroke(4f * u))
                }
            }
            x += w + gap
        }
    }
}

// ---------------------------------------------------------------- gauge

private fun point(cx: Float, cy: Float, r: Float, f: Float): Offset {
    val t = PI * (1 - f)
    return Offset(cx + r * cos(t).toFloat(), cy - r * sin(t).toFloat())
}

private fun DrawScope.arc(cx: Float, cy: Float, r: Float, f0: Float, f1: Float, color: Color, width: Float, cap: StrokeCap) {
    drawArc(
        color = color,
        startAngle = 180f + 180f * f0,
        sweepAngle = 180f * (f1 - f0),
        useCenter = false,
        topLeft = Offset(cx - r, cy - r),
        size = Size(2 * r, 2 * r),
        style = Stroke(width, cap = cap),
    )
}

/** The status icon: a coloured disc with a check (in range), an arrow up (too easy) or an arrow down (too hard). */
@Composable
fun StatusIcon(status: TargetStatus, size: Float, modifier: Modifier) {
    val color = statusColor(status)
    Canvas(modifier.at(0f, 0f, size, size)) {
        val s = this.size.width
        drawCircle(color, s / 2)
        fun p(x: Float, y: Float) = Offset(s / 2 + x * s, s / 2 + y * s)
        val path = Path()
        when (status) {
            TargetStatus.IN_RANGE -> { path.moveTo(p(-.32f, .02f).x, p(-.32f, .02f).y); path.lineTo(p(-.1f, .26f).x, p(-.1f, .26f).y); path.lineTo(p(.34f, -.22f).x, p(.34f, -.22f).y) }
            TargetStatus.TOO_LOW -> {
                path.moveTo(p(0f, .28f).x, p(0f, .28f).y); path.lineTo(p(0f, -.28f).x, p(0f, -.28f).y)
                path.moveTo(p(-.27f, -.02f).x, p(-.27f, -.02f).y); path.lineTo(p(0f, -.3f).x, p(0f, -.3f).y); path.lineTo(p(.27f, -.02f).x, p(.27f, -.02f).y)
            }
            TargetStatus.TOO_HIGH -> {
                path.moveTo(p(0f, -.28f).x, p(0f, -.28f).y); path.lineTo(p(0f, .28f).x, p(0f, .28f).y)
                path.moveTo(p(-.27f, .02f).x, p(-.27f, .02f).y); path.lineTo(p(0f, .3f).x, p(0f, .3f).y); path.lineTo(p(.27f, .02f).x, p(.27f, .02f).y)
            }
            TargetStatus.NO_DATA -> {}
        }
        drawPath(path, Color.White, style = Stroke(.11f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The half-circle target gauge card. [gauge] is null for blocks without target (then a calm neutral state is shown). */
@Composable
fun GaugeCard(
    gauge: GaugeModel?,
    status: TargetStatus,
    statusWord: String,
    goalLine: String,
    freeTitle: String,
    freeSub: String,
    freeValue: String,
    freeUnit: String,
    calmLabel: String,
    hardLabel: String,
    /** Rest: the target is only a light guide, drawn in calm colours without a status word or icon. */
    calm: Boolean = false,
    /** Switching between watt and split by a double tap on the big number; null = not offered (no power target, ramp test, group standing). */
    unitSwitch: UnitSwitch? = null,
) {
    val W = 600f
    // a longer title ("Zo hard als je kunt") is set smaller, so that it fits the card also with a large font and stays clear of the number
    val titleFit = if (freeTitle.length > 14) 0.76f else 1f
    val H = 376f
    val cx = W / 2
    val cy = H - 72f
    val r = min(W / 2 - 84f, cy - 56f)
    val k = r / 210f
    val ring = if (gauge != null && !calm) statusSoft(status) else null
    val ball by animateFloatAsState((gauge?.fValue ?: 0.5).toFloat(), tween(450))
    Card(24f, 152f, W, H, ring = ring) {
        val scale = LocalDesignScale.current
        Canvas(Modifier.fillMaxSize()) {
            val u = scale * density
            if (gauge != null) {
                val sw = 46f * k * u
                val f0 = gauge.fLo.toFloat()
                val f1 = gauge.fHi.toFloat()
                arc(cx * u, cy * u, r * u, 0.004f, f0 - .004f, if (calm) Palette.neutralArc else Palette.softLow, sw, StrokeCap.Round)
                arc(cx * u, cy * u, r * u, f1 + .004f, .996f, if (calm) Palette.neutralArc else Palette.softHigh, sw, StrokeCap.Round)
                arc(cx * u, cy * u, r * u, f0, f1, if (calm) Palette.calmBand else Palette.good, sw, StrokeCap.Butt)
                if (gauge.fValue != null) {
                    val c = point(cx * u, cy * u, r * u, ball)
                    drawCircle(Color.Black.copy(alpha = .22f), 31f * k * u, c + Offset(0f, 3f * u))
                    drawCircle(Color.White, 33.5f * k * u, c)
                    drawCircle(if (calm) Palette.calmBand else statusColor(status), 26.5f * k * u, c)
                }
            } else {
                arc(cx * u, cy * u, r * u, 0.004f, .996f, Palette.neutralArc, 46f * k * u, StrokeCap.Round)
            }
        }
        if (gauge != null) {
            listOf(gauge.fLo to gauge.loLabel, gauge.fHi to gauge.hiLabel).forEach { (f, label) ->
                val p = point(cx, cy, r + 42f * k, f.toFloat())
                DText(label, max(20f, 22f * k), Modifier.at(p.x - 60f, p.y - 14f, 120f, 36f), weight = FontWeight.Bold, align = TextAlign.Center)
            }
        }
        DText(calmLabel, 16f, Modifier.at(cx - r - 60f, cy + 25f, 120f, 24f), color = Palette.mute, align = TextAlign.Center)
        DText(hardLabel, 16f, Modifier.at(cx + r - 60f, cy + 25f, 120f, 24f), color = Palette.mute, align = TextAlign.Center)
        if (gauge != null) {
            if (!calm) {
                Box(Modifier.at(0f, cy - 158f * k, W, 72f * k), contentAlignment = Alignment.TopCenter) { StatusIcon(status, 72f * k, Modifier) }
                DText(statusWord, 46f * k, Modifier.at(0f, cy - 84f * k, W, 52f * k), color = statusColor(status), weight = FontWeight.Bold, align = TextAlign.Center)
            } else {
                DText(freeTitle, 40f * k * titleFit, Modifier.at(0f, cy - 120f * k, W, 52f * k), color = Palette.ink, weight = FontWeight.Bold, align = TextAlign.Center)
            }
            ValueWithUnit(gauge.valueText, gauge.unit.label, 64f * k, 28f * k, Modifier.at(0f, cy - 32f * k, W, 66f * k))
            if (unitSwitch != null) {
                // one tap anywhere on the card (nothing is covered or moved; a wrong tap is undone by another one). A tap within half a second of a switch is
                // ignored, so that a nervous double tap does not switch back. TalkBack gets the action under its own name.
                val lastSwitch = remember { arrayOfNulls<TimeMark>(1) }
                val switchOnce = {
                    val last = lastSwitch[0]
                    if (last == null || last.elapsedNow() > SWITCH_PAUSE) {
                        lastSwitch[0] = TimeSource.Monotonic.markNow()
                        unitSwitch.onSwitch()
                    }
                }
                Box(
                    Modifier.at(0f, 0f, W, H)
                        .pointerInput(unitSwitch.onSwitch) { detectTapGestures(onTap = { switchOnce() }) }
                        .semantics { onClick(label = unitSwitch.action) { switchOnce(); true } },
                )
                // small and quiet: which unit is shown, and that the other one is behind it
                val on = Palette.ink
                val off = Palette.mute
                DText(unitSwitch.watt, 15f, Modifier.at(W - 142f, 18f, 44f, 22f), color = if (!unitSwitch.split) on else off, weight = if (!unitSwitch.split) FontWeight.Bold else FontWeight.Normal, align = TextAlign.End)
                GlyphIcon(Glyph.REFRESH, du(16f), off, Modifier.at(W - 94f, 20f, 18f, 18f))
                DText(unitSwitch.splitUnit, 15f, Modifier.at(W - 72f, 18f, 60f, 22f), color = if (unitSwitch.split) on else off, weight = if (unitSwitch.split) FontWeight.Bold else FontWeight.Normal)
            }
            DText(goalLine, 20f, Modifier.at(0f, cy + 44f, W, 28f), color = Palette.subtle, weight = FontWeight.Medium, align = TextAlign.Center)
        } else {
            DText(freeTitle, 46f * k * titleFit, Modifier.at(0f, cy - 120f * k, W, 52f * k), color = Palette.ink, weight = FontWeight.Bold, align = TextAlign.Center)
            ValueWithUnit(freeValue, freeUnit, 64f * k, 28f * k, Modifier.at(0f, cy - 52f * k, W, 66f * k))
            DText(freeSub, 20f, Modifier.at(0f, cy + 44f, W, 28f), color = Palette.subtle, weight = FontWeight.Medium, align = TextAlign.Center)
        }
    }
}

/** Taps on the gauge that come sooner after a switch than this are ignored. */
internal val SWITCH_PAUSE = 500.milliseconds

/** The unit choice on the gauge: [split] is what is shown now; [action] is the accessibility label of the double tap. */
class UnitSwitch(val split: Boolean, val watt: String, val splitUnit: String, val action: String, val onSwitch: () -> Unit)

/** A big value with a small unit next to it, centred in the width of the modifier. */
@Composable
fun ValueWithUnit(value: String, unit: String, valueSize: Float, unitSize: Float, modifier: Modifier, color: Color = Palette.ink) {
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.material3.Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontSize = su(valueSize), fontWeight = FontWeight.Bold, color = color)) { append(value) }
                if (unit.isNotEmpty()) withStyle(SpanStyle(fontSize = su(unitSize), fontWeight = FontWeight.Medium, color = color)) { append("\u2009 $unit") }
            },
            maxLines = 1,
            softWrap = false,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = LocalFont.current,
                fontFeatureSettings = "tnum",
                lineHeight = su(valueSize * 1.03f),
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None),
            ),
        )
    }
}

// ---------------------------------------------------------------- heart rate thermometer

@Composable
fun Thermometer(
    hr: Double?,
    zone: Int?,
    lowerBounds: List<Int>,
    displayMax: Int,
    targetRange: IntRange?,
    label: String,
    zoneLabel: String,
    targetLabel: String?,
    bpmLabel: String,
) {
    val X = 638f
    val Y = 152f
    val W = 170f
    val H = 376f
    val tx = 46f
    val tw = 44f
    val top = 112f
    val th = H - top - 10f
    val dMin = 90f
    val dMax = displayMax.toFloat()
    fun f(v: Float) = (v.coerceIn(dMin, dMax) - dMin) / (dMax - dMin)
    fun yy(v: Float) = top + th * (1 - f(v))
    val hrAnim by animateFloatAsState((hr ?: dMin.toDouble()).toFloat(), tween(450))
    val bounds = listOf(dMin) + lowerBounds.map { it.toFloat() } + listOf(dMax)
    val activeZone = zone ?: 0
    Box(Modifier.at(X, Y, W, H)) {
        val scale = LocalDesignScale.current
        Canvas(Modifier.fillMaxSize()) {
            val u = scale * density
            val tube = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(tx * u, top * u, (tx + tw) * u, (top + th) * u, CornerRadius(22f * u, 22f * u))) }
            clipPath(tube) {
                for (z in 1..5) {
                    val y0 = yy(bounds[z]) * u
                    val y1 = yy(bounds[z - 1]) * u
                    drawRect(Palette.zones[z - 1].copy(alpha = if (z == activeZone) 1f else .35f), Offset(tx * u, y0), Size(tw * u, y1 - y0))
                }
            }
            drawPath(tube, Palette.ink, style = Stroke(3f * u))
            lowerBounds.forEach { v ->
                val y = yy(v.toFloat()) * u
                drawLine(Palette.ink.copy(alpha = .5f), Offset(tx * u, y), Offset((tx + tw) * u, y), 1.5f * u)
            }
            if (targetRange != null) {
                drawRoundRect(Palette.ink, Offset((tx - 6) * u, yy(targetRange.last.toFloat()) * u), Size((tw + 12) * u, (yy(targetRange.first.toFloat()) - yy(targetRange.last.toFloat())) * u), CornerRadius(9f * u, 9f * u), style = Stroke(4f * u))
            }
            if (hr != null) {
                val y = yy(hrAnim)
                drawRoundRect(Color.White, Offset((tx - 6) * u, (y - 6) * u), Size((tw + 12) * u, 12f * u), CornerRadius(6f * u, 6f * u))
                drawRoundRect(Palette.ink, Offset((tx - 6) * u, (y - 6) * u), Size((tw + 12) * u, 12f * u), CornerRadius(6f * u, 6f * u), style = Stroke(3.5f * u))
            }
        }
        // zone labels and boundary numbers
        for (z in 1..5) {
            val mid = (yy(bounds[z]) + yy(bounds[z - 1])) / 2
            val on = z == activeZone
            DText("Z$z", if (on) 21f else 16f, Modifier.at(0f, mid - 14f, tx - 13f, 28f), color = if (on) Palette.ink else Palette.mute, weight = FontWeight.Bold, align = TextAlign.End)
        }
        lowerBounds.forEach { v ->
            DText(v.toString(), 12f, Modifier.at(0f, yy(v.toFloat()) - 9f, tx - 13f, 18f), color = Palette.mute, align = TextAlign.End)
        }
        // current heart rate and zone, centred above the thermometer; the zone as a pill in its own colour (V1, V2)
        val zc = Palette.zones[(activeZone - 1).coerceIn(0, 4)]
        Box(Modifier.at(0f, 0f, W, 46f), contentAlignment = Alignment.Center) {
            ValueWithUnit(hr?.let { (it + 0.5).toInt().toString() } ?: "–", if (hr != null) bpmLabel else "", 40f, 17f, Modifier.fillMaxSize())
        }
        val pillBg = if (zone != null) zc else Palette.neutralArc
        Box(
            Modifier.at(10f, 46f, W - 20f, 36f).clip(RoundedCornerShape(du(18f))).background(pillBg),
            contentAlignment = Alignment.Center,
        ) {
            DText(zoneLabel, 22f, Modifier.at(0f, 2f, W - 20f, 32f), color = onZoneColor(pillBg), weight = FontWeight.Bold, align = TextAlign.Center, lineHeight = 32f)
        }
        if (targetLabel != null) DText(targetLabel, 15f, Modifier.at(0f, 86f, W, 22f), weight = FontWeight.Bold, align = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- countdown, tiles, next

@Composable
fun CountdownCard(label: String, elapsedOfTotal: String, remaining: String, fraction: Float) {
    Card(822f, 152f, 354f, 170f, bg = Palette.dark) {
        DText(label, 17f, Modifier.at(24f, 12f), color = Palette.darkMute)
        DText(elapsedOfTotal, 17f, Modifier.at(0f, 12f, 330f), color = Palette.darkMute, align = TextAlign.End)
        // "4:00" at full size; "10000 m" has to shrink to fit
        val size = if (remaining.length <= 5) 110f else 110f * 5.4f / remaining.length
        DText(remaining, size, Modifier.at(18f, 30f, 336f, 114f), color = Color.White, weight = FontWeight.Bold, lineHeight = 114f, letterSpacing = -2f)
        val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(250))
        Box(Modifier.at(24f, 144f, 306f, 12f).clip(RoundedCornerShape(du(6f))).background(Color.Black.copy(alpha = .18f))) {
            Box(Modifier.fillMaxSize().then(Modifier)) {
                Box(Modifier.fillMaxSize(f).clip(RoundedCornerShape(du(6f))).background(Palette.accent))
            }
        }
    }
}

@Composable
fun BigTile(x: Float, label: String, value: String, unit: String, range: String?, out: Boolean) {
    val c = if (out) Palette.high else Palette.ink
    Card(x, 332f, 171f, 120f, radius = 26f) {
        DText(label, 17f, Modifier.at(18f, 12f), color = Palette.mute)
        if (range != null) DText(range, 17f, Modifier.at(0f, 12f, 153f), color = if (out) Palette.high else Palette.mute, weight = FontWeight.Bold, align = TextAlign.End)
        Box(Modifier.at(18f, 120f - 120f * .14f - 62f, 150f, 62f), contentAlignment = Alignment.CenterStart) {
            androidx.compose.material3.Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = su(62f), fontWeight = FontWeight.Bold, color = c)) { append(value) }
                    if (unit.isNotEmpty()) withStyle(SpanStyle(fontSize = su(21f), fontWeight = FontWeight.Medium, color = Palette.mute)) { append("\u2009$unit") }
                },
                maxLines = 1, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = LocalFont.current, fontFeatureSettings = "tnum", lineHeight = su(62f),
                    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None),
                ),
            )
        }
    }
}

@Composable
fun SmallTile(x: Float, label: String, value: String, unit: String) {
    Card(x, 464f, 118f, 64f, radius = 22f) {
        DText(label, 15f, Modifier.at(16f, 8f), color = Palette.mute)
        Box(Modifier.at(16f, 26f, 100f, 34f), contentAlignment = Alignment.CenterStart) {
            androidx.compose.material3.Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = su(32f), fontWeight = FontWeight.Bold, color = Palette.ink)) { append(value) }
                    withStyle(SpanStyle(fontSize = su(15f), fontWeight = FontWeight.Medium, color = Palette.mute)) { append("\u2009$unit") }
                },
                maxLines = 1, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(fontFamily = LocalFont.current, fontFeatureSettings = "tnum", lineHeight = su(34f)),
            )
        }
    }
}

@Composable
fun NextCard(x: Float, w: Float, fontSize: Float, label: String, text: String) {
    // crude fit: the text shrinks when it would not fit (average glyph width about half the font size)
    val avail = w - 36f
    val fs = min(fontSize, avail / ((text.length + label.length * .66f + 1f) * .5f))
    Card(x, 464f, w, 64f) {
        Box(Modifier.at(20f, 0f, w - 24f, 64f), contentAlignment = Alignment.CenterStart) {
            androidx.compose.material3.Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = su(fs * .66f), fontWeight = FontWeight.Medium, color = Palette.mute)) { append("$label ") }
                    withStyle(SpanStyle(fontSize = su(fs), fontWeight = FontWeight.Bold, color = Palette.ink)) { append(text) }
                },
                maxLines = 1, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(fontFamily = LocalFont.current, fontFeatureSettings = "tnum"),
            )
        }
    }
}

internal const val POPPER_TAG = "popper"

private const val DONE_Y = 464f
private const val DONE_H = 64f
/** Beside the Watt tile the box is narrow: a narrower popper, so that it stays clear of the word. */
private fun popperWidth(w: Float): Float = if (w < 300f) 60f else 96f

/** The mouth of the popper in the "Klaar!" tile at [x] with width [w], in design pixels: where its shots start. */
internal fun popperMouth(x: Float, w: Float): Offset =
    Offset(x + w - 8f - DONE_H * nl.ergobuddy.ui.celebration.TILE_MOUTH_FROM_RIGHT, DONE_Y + DONE_H * nl.ergobuddy.ui.celebration.TILE_MOUTH_FROM_TOP)

/** The "Straks" tile of the last block: nothing comes next, so it says "Klaar!" with a small party popper. */
@Composable
fun DoneCard(x: Float, w: Float, fontSize: Float, label: String, text: String) {
    Card(x, DONE_Y, w, DONE_H) {
        Box(Modifier.at(20f, 0f, w - 24f, DONE_H), contentAlignment = Alignment.CenterStart) {
            androidx.compose.material3.Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = su(fontSize * .66f), fontWeight = FontWeight.Medium, color = Palette.mute)) { append("$label ") }
                    withStyle(SpanStyle(fontSize = su(fontSize), fontWeight = FontWeight.Bold, color = Palette.good)) { append(text) }
                },
                maxLines = 1, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(fontFamily = LocalFont.current, fontFeatureSettings = "tnum"),
            )
        }
        val popper = popperWidth(w)
        Box(Modifier.at(w - popper - 8f, 0f, popper, DONE_H).testTag(POPPER_TAG)) { nl.ergobuddy.ui.celebration.PopperIcon(Modifier.fillMaxSize()) }
    }
}

@Composable
fun Dot(color: Color) {
    Box(Modifier.size(du(10f)).clip(RoundedCornerShape(50)).background(color))
}

/** Icons for [ActionPill]. */
object PillIcon {
    @Composable
    fun Speaker(on: Boolean, color: Color) {
        Canvas(Modifier.size(du(34f))) {
            val u = size.width / 32f
            val body = Path().apply {
                moveTo(3 * u, 12 * u); lineTo(9 * u, 12 * u); lineTo(17 * u, 5 * u); lineTo(17 * u, 27 * u); lineTo(9 * u, 20 * u); lineTo(3 * u, 20 * u); close()
            }
            drawPath(body, color)
            val st = Stroke(2.6f * u, cap = StrokeCap.Round)
            if (on) {
                drawPath(Path().apply { moveTo(21 * u, 11 * u); quadraticTo(26 * u, 16 * u, 21 * u, 21 * u) }, color, style = st)
                drawPath(Path().apply { moveTo(25 * u, 7 * u); quadraticTo(34 * u, 16 * u, 25 * u, 25 * u) }, color, style = st)
            } else {
                drawLine(color, Offset(21 * u, 12 * u), Offset(29 * u, 20 * u), 2.6f * u, StrokeCap.Round)
                drawLine(color, Offset(29 * u, 12 * u), Offset(21 * u, 20 * u), 2.6f * u, StrokeCap.Round)
            }
        }
    }

    @Composable
    fun Stop(color: Color) {
        Canvas(Modifier.size(du(30f))) { drawRoundRect(color, Offset(size.width * .15f, size.height * .15f), Size(size.width * .7f, size.height * .7f), CornerRadius(size.width * .12f)) }
    }
}

/** A large rounded button with an icon and a label, for actions the rower must be able to hit with sweaty hands. */
@Composable
fun ActionPill(modifier: Modifier, bg: Color, fg: Color, onClick: () -> Unit, label: String, showLabel: Boolean = true, icon: @Composable (Color) -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(du(32f))).background(bg)
            .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            icon(fg)
            if (showLabel) {
                androidx.compose.foundation.layout.Spacer(Modifier.size(du(8f)))
                DText(label, 22f, Modifier, color = fg, weight = FontWeight.Bold)
            }
        }
    }
}
