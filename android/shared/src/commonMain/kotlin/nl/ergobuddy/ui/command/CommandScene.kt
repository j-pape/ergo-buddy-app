package nl.ergobuddy.ui.command

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.command.CommandMeters
import nl.ergobuddy.core.command.CommandMood
import nl.ergobuddy.core.command.SergeantAnimator
import nl.ergobuddy.core.command.SergeantMotion
import nl.ergobuddy.ui.game.WaterSprites
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import kotlin.math.min

/**
 * One of the two meters. [value], [normal] and the zone are in strokes per minute for the rate and in watts for the power. The zone is shown only with a verdict;
 * an end that is null is open (to the end of the bar).
 */
data class CommandMeterUi(
    val label: String, val value: Double?, val normal: Double?, val valueText: String, val zoneFrom: Double? = null, val zoneTo: Double? = null,
)

/** A rower of a group; [out] sits in the water with the duck. */
data class CommandPlayerUi(val id: String, val name: String, val you: Boolean, val out: Boolean)

/**
 * What the scene of Commando shows.
 *
 * @property sinceMs when [mood] began, on the clock of the scene; a new order has a new value
 * @property words the balloon: the order exactly as it is called, or the title of the verdict
 * @property sub the small line under the title of a verdict
 * @property strokesAllowed how many strokes the order gives; 0 shows no dots
 * @property footer a line for who is out, or for how many are left in a group
 * @property lives how many of your [livesTotal] lives are left; a heart breaks when this goes down
 */
data class CommandSceneUi(
    val mood: CommandMood, val sinceMs: Long, val heading: String, val words: String, val rate: CommandMeterUi, val power: CommandMeterUi,
    val strokesLabel: String, val note: String = "", val sub: String = "", val strokesAllowed: Int = 0, val strokesUsed: Int = 0,
    val players: List<CommandPlayerUi> = emptyList(), val footer: String = "", val lives: Int = 3, val livesTotal: Int = 3,
)

private val CommandMood.judged get() = this == CommandMood.DONE || this == CommandMood.HEARD || this == CommandMood.FOOLED || this == CommandMood.MISSED

/**
 * The scene of Commando: the drill sergeant, the balloon with the order, the strokes that are left, the meters for rate and power and the group. It fills
 * [modifier] (the frame gives it everything left of the tiles) and draws on 590 x 369 units placed inside [insets].
 *
 * @param nowMs the clock of the game; everything moves with it
 * @param reducedMotion nothing moves by itself and the changes are at once
 */
@Composable
fun CommandScene(
    ui: CommandSceneUi, nowMs: () -> Long, insets: PaddingValues = PaddingValues(0.dp), modifier: Modifier = Modifier, reducedMotion: Boolean = false,
) {
    val state by rememberUpdatedState(ui)
    val clock by rememberUpdatedState(nowMs)
    // a tick per frame, read in the draw block only: the canvas is redrawn, nothing is composed again
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion) { if (!reducedMotion) while (true) withFrameNanos { frame = it } }
    val density = LocalDensity.current
    // the texts belong to the drawing: the size of the text of the system does not change them
    CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val font = LocalFont.current
        val painter = remember(measurer, font, density.density) { CommandPainter(measurer, font, density.density) }
        Canvas(modifier.clipToBounds()) {
            frame.let { }
            val start = insets.calculateStartPadding(LayoutDirection.Ltr).toPx()
            painter.draw(this, state, clock(), reducedMotion, start, insets.calculateTopPadding().toPx(), insets.calculateBottomPadding().toPx())
        }
    }
}

/** The sergeant on his own, for the result page: his head and coat, moving, in the mood given. It keeps the shape of that part (150 x 160). */
@Composable
fun CommandSergeant(mood: CommandMood, modifier: Modifier = Modifier, reducedMotion: Boolean = false) {
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reducedMotion) { if (!reducedMotion) while (true) withFrameNanos { frame = it / 1_000_000L } }
    val painter = remember { SergeantPainter() }
    val animator = remember { SergeantAnimator() }
    val began = remember(mood) { longArrayOf(-1L) }
    Canvas(modifier.aspectRatio(150f / 160f).clipToBounds()) {
        val now = frame
        if (began[0] < 0L && now > 0L) began[0] = now
        val pose = animator.update(mood, began[0].coerceAtLeast(0L), now, reducedMotion)
        val k = size.width / 150f
        scale(k, k, Offset.Zero) { painter.draw(this, pose, now) }
    }
}

private const val DESIGN_W = 590f
private const val DESIGN_H = 369f

/** The room for words in a balloon, in design units, and the size of the words: the same for every order. */
internal const val ORDER_WIDTH = 278f
internal const val ORDER_SIZE = 30f

internal fun orderStyle(font: FontFamily, size: Float = ORDER_SIZE) = TextStyle(
    fontFamily = font, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.12f).sp, letterSpacing = (-1).sp,
    textAlign = TextAlign.Center,
)

/**
 * The words of the balloon: at [ORDER_SIZE] on two lines, which every order of the game does (there is a test), and smaller on up to three lines for words
 * that would not fit, so that nothing ever runs out of the balloon.
 */
internal fun measureOrder(measurer: TextMeasurer, font: FontFamily, words: String, density: Float): TextLayoutResult {
    val w = (ORDER_WIDTH * density).toInt()
    val constraints = Constraints(minWidth = w, maxWidth = w)
    var layout = measurer.measure(words, orderStyle(font), TextOverflow.Ellipsis, maxLines = 2, constraints = constraints)
    var size = ORDER_SIZE
    while (layout.hasVisualOverflow && size > 15f) {
        size -= 3f
        layout = measurer.measure(words, orderStyle(font, size), TextOverflow.Ellipsis, maxLines = 3, constraints = constraints)
    }
    return layout
}

private val Sky = Color(0xFFE6F1FF)
private val Mute = Color(0xFF5F5A7E)
private val Track = Color(0xFFEFE7D6)
private val TrackEdge = Color(0xFFD8CDB4)
private val ZoneFill = Color(0xFFBFE8CF)
private val Good = Color(0xFF11A05A)
private val GoodFill = Color(0xFFE3F7EC)
private val BadFill = Color(0xFFFFDDD2)
private val OutFill = Color(0xFFCFE3F7)
private val PoolWater = Color(0xFFA9CFF2)
private val Board = Color(0xF2FFFDF6)
private val OutEdge = Color(0xFFB4CFE8)
private val CellEdge = Color(0xFFE3D6BD)
private val YouFill = Color(0xFFFFC84A)
private val Faces = arrayOf(Color(0xFFFF9A4A), Color(0xFFC3A6F0), Color(0xFF8ECBFF), Color(0xFF5FD6A6), Color(0xFFF9A8C4))
private val OutFace = Color(0xFFD5D2E0)

/**
 * Where the parts stand, in design units. The sergeant stands with his boots on the ground at [sergeantY] + 250 x [sergeant]; the tail of the balloon ends at
 * ([mouthX], [mouthY]), at his megaphone. Alone the board with the strokes and meters stands below the balloon; in a group it holds the meters beside it and
 * the lower half is for the rowers. The hearts are at the top right in both.
 */
private class Layout(
    val horizon: Float, val sergeantX: Float, val sergeantY: Float, val sergeant: Float, val balloonX: Float, val balloonY: Float, val balloonH: Float,
    val mouthX: Float, val mouthY: Float, val panelX: Float, val panelY: Float, val panelW: Float, val panelH: Float,
    val meterX: Float, val meterY: Float, val meterH: Float, val dotsX: Float, val dotsY: Float,
)

private val Solo = Layout(200f, 4f, 66f, 1.14f, 208f, 40f, 116f, 176f, 146f, 208f, 206f, 372f, 154f, 446f, 212f, 98f, 224f, 278f)
private val Group = Layout(132f, 6f, 24f, 0.68f, 136f, 36f, 100f, 108f, 84f, 450f, 42f, 134f, 138f, 455f, 48f, 90f, 148f, 150f)
private const val BALLOON_W = 300f

/** The hearts: their middles from left to right, and their size. */
private const val HEARTS_X = 481f
private const val HEARTS_Y = 20f
private const val HEART_STEP = 39f

/** The rows of the group: chips of 27 units under each other; those who are out fill the pool from below. */
private const val GRID_Y = 198f
private const val ROW = 30f
private const val POOL_BOTTOM = 360f

private class Cell {
    lateinit var name: TextLayoutResult
    lateinit var initials: TextLayoutResult
    var text = ""
    var out = false
    var seen = false
    var outAt = 0L
    var x = 0f
    var y = 0f
}

private class Label(private val style: TextStyle) {
    private var text: String? = null
    private var width = -1f
    private var lines = 0
    private var layout: TextLayoutResult? = null

    fun of(measurer: TextMeasurer, value: String, maxWidth: Float, maxLines: Int, density: Float): TextLayoutResult {
        val have = layout
        if (have != null && value == text && maxWidth == width && maxLines == lines) return have
        text = value; width = maxWidth; lines = maxLines
        val w = (maxWidth * density).toInt()
        // centred text needs the full width; other text only as much as it takes
        val constraints = if (style.textAlign == TextAlign.Center) Constraints(minWidth = w, maxWidth = w) else Constraints(maxWidth = w)
        return measurer.measure(value, style, TextOverflow.Ellipsis, maxLines = maxLines, constraints = constraints).also { layout = it }
    }
}

/** Draws the scene and keeps what moves between the frames. Nothing is made while drawing, except when a text or a rower is new. */
private class CommandPainter(private val measurer: TextMeasurer, private val font: FontFamily, private val density: Float) {
    private val sergeant = SergeantPainter()
    private val animator = SergeantAnimator()
    private val water = WaterSprites()
    private val cells = HashMap<String, Cell>()
    private val yard = CommandYard()
    private val hearts = CommandHearts()
    private val tail = Path()
    private val balloonEdge = Stroke(4f)
    private val thin = Stroke(2f)
    private val youEdge = Stroke(2.5f)
    private val cellEdge = Stroke(1f)

    private fun style(size: Float, weight: FontWeight = FontWeight.Bold, align: TextAlign = TextAlign.Start, spacing: Float = 0f) =
        TextStyle(fontFamily = font, fontWeight = weight, fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = spacing.sp, textAlign = align)

    private val heading = Label(style(13f, spacing = 0.4f))
    private val note = Label(style(14f))
    private var orderText: String? = null
    private var orderLayout: TextLayoutResult? = null
    private val title = Label(style(42f, align = TextAlign.Center, spacing = -1f))
    private val titleSmall = Label(style(32f, align = TextAlign.Center, spacing = -1f))
    private val sub = Label(style(14f, FontWeight.Normal, TextAlign.Center))
    private val strokes = Label(style(13f))
    private val numbers = Array(DIGITS.size) { Label(style(16f, align = TextAlign.Center)) }
    private val rateName = Label(style(11f, align = TextAlign.Center, spacing = 0.4f))
    private val rateText = Label(style(12f, align = TextAlign.Center))
    private val powerName = Label(style(11f, align = TextAlign.Center, spacing = 0.4f))
    private val powerText = Label(style(12f, align = TextAlign.Center))
    private val footer = Label(style(12f))
    private val panelFooter = Label(style(15f))
    private val tailEdge = Stroke(4f, join = StrokeJoin.Round)
    private val poolEdge = Stroke(3f)

    private var skyHeight = 0f
    private var sky: Brush? = null
    private var lastMs = 0L
    private var rateAt = 0f
    private var powerAt = 0f
    private var strokesShown = 0
    private var strokeAt = 0L

    fun draw(scope: DrawScope, ui: CommandSceneUi, nowMs: Long, reduced: Boolean, start: Float, top: Float, bottom: Float) = with(scope) {
        if (sky == null || skyHeight != size.height) {
            skyHeight = size.height
            sky = Brush.verticalGradient(0f to Sky, 0.7f to Palette.bg, endY = size.height)
        }
        drawRect(sky!!)
        val k = min((size.width - start) / DESIGN_W, (size.height - top - bottom) / DESIGN_H)
        if (k <= 0f) return@with
        val dt = if (lastMs == 0L) 1f else ((nowMs - lastMs) / 1000f).coerceIn(0f, 0.1f)
        lastMs = nowMs
        val layout = if (ui.players.isEmpty()) Solo else Group
        val pose = animator.update(ui.mood, ui.sinceMs, nowMs, reduced)
        translate(start, top) {
            scale(k, k, Offset.Zero) {
                val time = if (reduced) 0L else nowMs
                yard.draw(this, layout.horizon, -start / k, (scope.size.width - start) / k, (scope.size.height - top) / k, time)
                translate(layout.sergeantX, layout.sergeantY) {
                    scale(layout.sergeant, layout.sergeant, Offset.Zero) { sergeant.draw(this, pose, time) }
                }
                head(ui, layout)
                if (ui.livesTotal > 1) hearts.draw(this, HEARTS_X, HEARTS_Y, HEART_STEP, ui.lives, ui.livesTotal, nowMs, reduced)
                balloon(ui, layout, nowMs, reduced)
                val ease = if (reduced) 1f else (dt * 8f).coerceAtMost(1f)
                rateAt += ((CommandMeters.rate(ui.rate.value, ui.rate.normal) ?: 0f) - rateAt) * ease
                powerAt += ((CommandMeters.power(ui.power.value, ui.power.normal) ?: 0f) - powerAt) * ease
                val grow = if (reduced) 1f else SergeantMotion.smooth((nowMs - ui.sinceMs) / 300f)
                board(layout)
                meter(layout.meterX, layout, ui, ui.rate, false, rateName, rateText, rateAt, grow)
                meter(layout.meterX + 64f, layout, ui, ui.power, true, powerName, powerText, powerAt, grow)
                // without an order the places for the strokes stay, empty; who is out reads the reason there instead
                if (ui.strokesAllowed > 0 || ui.players.isNotEmpty() || ui.footer.isEmpty()) dots(ui, layout, nowMs, reduced)
                if (ui.players.isNotEmpty()) group(ui, dt, nowMs, reduced)
                else if (ui.footer.isNotEmpty() && ui.strokesAllowed == 0) {
                    // who is out reads why on the board, where the strokes were
                    val words = panelFooter.of(measurer, ui.footer, layout.meterX - layout.dotsX - 12f, 7, density)
                    text(words, layout.dotsX, layout.panelY + (layout.panelH - words.size.height / density) / 2f, Palette.ink)
                }
            }
        }
    }

    /** The board on the ground that the meters (and, alone, the strokes) are on. */
    private fun DrawScope.board(at: Layout) {
        val corner = CornerRadius(18f, 18f)
        drawRoundRect(Palette.ink.copy(alpha = 0.12f), Offset(at.panelX, at.panelY + 4f), Size(at.panelW, at.panelH), corner)
        drawRoundRect(Board, Offset(at.panelX, at.panelY), Size(at.panelW, at.panelH), corner)
        drawRoundRect(TrackEdge, Offset(at.panelX, at.panelY), Size(at.panelW, at.panelH), corner, style = thin)
    }

    private fun DrawScope.text(layout: TextLayoutResult, x: Float, y: Float, color: Color) {
        translate(x, y) { scale(1f / density, 1f / density, Offset.Zero) { drawText(layout, color = color) } }
    }

    private fun DrawScope.head(ui: CommandSceneUi, at: Layout) {
        val h = heading.of(measurer, ui.heading, 200f, 1, density)
        text(h, 16f, 9f, Mute)
        val beside = 30f + h.size.width / density
        // up to the hearts
        val room = HEARTS_X - HEART_STEP / 2f - 8f - beside
        if (ui.note.isNotEmpty()) text(note.of(measurer, ui.note, room, 1, density), beside, 8f, Mute)
        else if (at === Group && ui.footer.isNotEmpty()) text(footer.of(measurer, ui.footer, room, 2, density), beside, 3f, Mute)
    }

    private fun DrawScope.balloon(ui: CommandSceneUi, at: Layout, nowMs: Long, reduced: Boolean) {
        val judged = ui.mood.judged
        val good = ui.mood == CommandMood.DONE || ui.mood == CommandMood.HEARD
        val fill = if (!judged) Color.White else if (good) GoodFill else BadFill
        val edge = if (!judged) Palette.ink else if (good) Good else Palette.high
        // every new balloon comes in the same way, whatever it says
        val pop = if (reduced) 1f else 0.9f + 0.1f * SergeantMotion.smooth((nowMs - ui.sinceMs) / 160f)
        val corner = CornerRadius(28f, 28f)
        val boxSize = Size(BALLOON_W, at.balloonH)
        val from = Offset(at.balloonX, at.balloonY)
        scale(pop, pop, Offset(at.balloonX + BALLOON_W / 2f, at.balloonY + at.balloonH / 2f)) {
            drawRoundRect(Palette.ink.copy(alpha = 0.12f), Offset(at.balloonX, at.balloonY + 4f), boxSize, corner)
            drawRoundRect(fill, from, boxSize, corner)
            drawRoundRect(edge, from, boxSize, corner, style = balloonEdge)
            // the tail points at his mouth: its outline first, then the fill over the edge of the box
            val base = at.balloonY + at.balloonH * 0.66f
            tail.rewind()
            tail.moveTo(at.balloonX + 2f, base - 16f); tail.lineTo(at.mouthX, at.mouthY); tail.lineTo(at.balloonX + 2f, base + 12f)
            drawPath(tail, fill)
            drawPath(tail, edge, style = tailEdge)
            drawRect(fill, Offset(at.balloonX + 1f, base - 14f), Size(7f, 24f))
            val left = at.balloonX + (BALLOON_W - ORDER_WIDTH) / 2f
            if (!judged) {
                if (ui.words != orderText) {
                    orderText = ui.words
                    orderLayout = measureOrder(measurer, font, ui.words, density)
                }
                val words = orderLayout!!
                text(words, left, at.balloonY + (at.balloonH - words.size.height / density) / 2f, Palette.ink)
            } else {
                val label = if (ui.words.length > 9) titleSmall else title
                val words = label.of(measurer, ui.words, ORDER_WIDTH, 1, density)
                val line = if (ui.sub.isEmpty()) null else sub.of(measurer, ui.sub, ORDER_WIDTH - 8f, 3, density)
                val wordsH = words.size.height / density
                val all = wordsH + (line?.let { it.size.height / density + 2f } ?: 0f)
                val y = at.balloonY + (at.balloonH - all) / 2f
                text(words, left, y, edge)
                if (line != null) text(line, left + 4f, y + wordsH + 2f, Palette.ink)
            }
        }
    }

    private fun DrawScope.meter(
        x: Float, at: Layout, ui: CommandSceneUi, m: CommandMeterUi, power: Boolean, name: Label, value: Label, position: Float, grow: Float,
    ) {
        text(name.of(measurer, m.label, 60f, 1, density), x, at.meterY, Mute)
        val top = at.meterY + 20f
        val h = at.meterH
        val mid = top + h / 2f
        val left = x + 17f
        drawRoundRect(Track, Offset(left, top), Size(26f, h), CornerRadius(13f, 13f))
        if (ui.mood.judged && (m.zoneFrom != null || m.zoneTo != null)) {
            val low = m.zoneFrom?.let { if (power) CommandMeters.power(it, m.normal) else CommandMeters.rate(it, m.normal) } ?: -1f
            val high = m.zoneTo?.let { if (power) CommandMeters.power(it, m.normal) else CommandMeters.rate(it, m.normal) } ?: 1f
            val centre = mid - (low + high) / 2f * (h / 2f)
            val half = (high - low).coerceAtLeast(0f) / 2f * (h / 2f) * grow
            drawRoundRect(ZoneFill, Offset(left, centre - half), Size(26f, half * 2f), CornerRadius(8f, 8f))
            drawRoundRect(Good, Offset(left, centre - half), Size(26f, half * 2f), CornerRadius(8f, 8f), style = thin)
        }
        drawRect(Palette.ink, Offset(left - 4f, mid - 1f), Size(34f, 2f))
        if (m.value != null) {
            val y = mid - position * (h / 2f)
            drawRoundRect(Color.White, Offset(left - 3f, y - 7f), Size(32f, 14f), CornerRadius(7f, 7f))
            drawRoundRect(Palette.ink, Offset(left - 1f, y - 5f), Size(28f, 10f), CornerRadius(5f, 5f))
        }
        text(value.of(measurer, m.valueText, 60f, 1, density), x, top + h + 4f, Palette.ink)
    }

    private fun DrawScope.dots(ui: CommandSceneUi, at: Layout, nowMs: Long, reduced: Boolean) {
        val label = strokes.of(measurer, ui.strokesLabel, 150f, 1, density)
        val alone = at === Solo
        // alone the label stands above the dots on the board, in a group before them
        if (alone) text(label, at.dotsX, at.dotsY - 44f, Mute) else text(label, at.dotsX, at.dotsY + 17f - label.size.height / density / 2f, Mute)
        val first = if (alone) at.dotsX + 19f else at.dotsX + label.size.width / density + 30f
        val step = if (alone) 46f else 40f
        val radius = if (alone) 19f else 16f
        val used = ui.strokesUsed.coerceIn(0, ui.strokesAllowed)
        if (used != strokesShown) {
            strokesShown = used
            strokeAt = nowMs
        }
        if (ui.strokesAllowed <= 0) {
            for (i in 0 until IDLE_DOTS) drawCircle(Track, radius * 0.45f, Offset(first + i * step, at.dotsY + 17f))
            return
        }
        for (i in 0 until ui.strokesAllowed.coerceAtMost(DIGITS.size)) {
            val centre = Offset(first + i * step, at.dotsY + 17f)
            val done = i < used
            // the stroke that was just counted jumps up
            val grow = if (!reduced && done && i == used - 1) 1f + 0.35f * (1f - SergeantMotion.smooth((nowMs - strokeAt) / 300f)) else 1f
            drawCircle(if (done) Palette.ink else Track, radius * grow, centre)
            if (done) continue
            drawCircle(TrackEdge, radius - 1f, centre, style = thin)
            val n = numbers[i].of(measurer, DIGITS[i], 34f, 1, density)
            text(n, centre.x - 17f, centre.y - n.size.height / density / 2f, Mute)
        }
    }

    /**
     * The rowers: who is still in stands in rows on the yard, who is out sits in the pool in front with the duck. A chip that goes out slides to the pool while
     * the water comes up.
     */
    private fun DrawScope.group(ui: CommandSceneUi, dt: Float, nowMs: Long, reduced: Boolean) {
        val width = (DESIGN_W - 24f - 4 * 5f) / 5f
        val time = if (reduced) 0L else nowMs
        val count = min(ui.players.size, 20)
        var outs = 0
        for (i in 0 until count) if (ui.players[i].out) outs++
        val poolTop = POOL_BOTTOM - ((outs + 4) / 5) * ROW - 3f
        if (outs > 0) {
            val corner = CornerRadius(22f, 22f)
            drawRoundRect(PoolWater, Offset(4f, poolTop), Size(DESIGN_W - 8f, POOL_BOTTOM - poolTop + 6f), corner)
            drawRoundRect(OutEdge, Offset(4f, poolTop), Size(DESIGN_W - 8f, POOL_BOTTOM - poolTop + 6f), corner, style = poolEdge)
        }
        var inside = 0
        var outside = 0
        for (i in 0 until count) {
            val p = ui.players[i]
            var cell = cells[p.id]
            if (cell == null) {
                cell = Cell()
                cells[p.id] = cell
            }
            if (cell.text != p.name || !cell.seen) {
                cell.text = p.name
                cell.name = measurer.measure(p.name, style(12.5f), TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (60f * density).toInt()))
                val w = (20f * density).toInt()
                cell.initials = measurer.measure(p.name.take(2).uppercase(), style(9f, align = TextAlign.Center), maxLines = 1, constraints = Constraints(minWidth = w, maxWidth = w))
            }
            if (p.out && !cell.out) cell.outAt = if (cell.seen) nowMs else nowMs - SINK_MS
            val slot = if (p.out) outside++ else inside++
            val tx = 12f + (slot % 5) * (width + 5f)
            val ty = (if (p.out) poolTop + 3f else GRID_Y) + (slot / 5) * ROW
            if (!cell.seen || reduced) {
                cell.x = tx
                cell.y = ty
            } else {
                val ease = (dt * 7f).coerceAtMost(1f)
                cell.x += (tx - cell.x) * ease
                cell.y += (ty - cell.y) * ease
            }
            cell.out = p.out
            cell.seen = true
            val sunk = if (!p.out) 0f else if (reduced) 1f else ((nowMs - cell.outAt) / SINK_MS.toFloat()).coerceIn(0f, 1f)
            val x = cell.x
            val y = cell.y
            val corner = CornerRadius(13f, 13f)
            drawRoundRect(if (p.you) YouFill else if (sunk >= 1f) OutFill else Color.White, Offset(x, y), Size(width, 27f), corner)
            val face = if (p.you) Palette.ink else if (p.out) OutFace else Faces[(p.id.hashCode() and 0x7fffffff) % Faces.size]
            drawCircle(face, 10f, Offset(x + 15f, y + 13.5f))
            text(cell.initials, x + 5f, y + 13.5f - cell.initials.size.height / density / 2f, if (p.you) Color.White else Palette.ink)
            text(cell.name, x + 30f, y + 13f - cell.name.size.height / density / 2f, if (p.out) Mute else Palette.ink)
            if (p.out) {
                // the water comes up to below the name, which stays readable; the duck swims in
                water.water(this, x, y + 20f, width, 7f, time + i * 170L, rise = sunk, bubbles = sunk < 1f)
                water.duck(this, x + width - 15f + (1f - sunk) * 8f, y + 13f, 21f * sunk, if (reduced) 0L else time + i * 260L)
            }
            drawRoundRect(if (p.you) Palette.ink else if (p.out) OutEdge else CellEdge, Offset(x, y), Size(width, 27f), corner, style = if (p.you) youEdge else cellEdge)
        }
    }

    private companion object {
        const val SINK_MS = 900L

        /** The small places shown while no strokes are counted. */
        const val IDLE_DOTS = 4
        val DIGITS = arrayOf("1", "2", "3", "4", "5", "6")
    }
}
