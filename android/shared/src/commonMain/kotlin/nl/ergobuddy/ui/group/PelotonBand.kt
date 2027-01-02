package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.ordinal
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.Arrow
import nl.ergobuddy.core.group.Gap
import nl.ergobuddy.core.group.GoneRower
import nl.ergobuddy.core.group.GroupConfig
import nl.ergobuddy.core.group.PelotonDot
import nl.ergobuddy.core.group.PelotonFrame
import nl.ergobuddy.core.group.PelotonMode
import nl.ergobuddy.core.group.RankLabel
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.LocalDesignScale
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.TimelineCanvas
import org.jetbrains.compose.resources.stringResource

/** Sizes in the design units of the workout screen (1.46 of them make a dp on a phone). */
private const val LABEL_WIDTH = 160f
private const val LINE_HEIGHT = 76f
private const val BAR_TOP = 84f
private const val GONE_DOT = 34f
private const val GONE_STEP = 38f
private const val GONE_SHOWN = 3

/**
 * The total band of a group workout: the own place left, everybody on a line as two letters in their colour, and the
 * timeline thin underneath. Texts and dots follow the scale of the workout screen.
 */
@Composable
fun PelotonBand(frame: PelotonFrame?, workout: Workout, blockIndex: Int, blockFraction: Float) {
    val scale = LocalDesignScale.current
    val density = LocalDensity.current
    fun u(value: Float): Dp = (value * scale).dp
    // text of the screen's design size, whatever the font setting (the workout screen does not grow with it either)
    fun size(value: Float): Int = (value * scale / density.fontScale).toInt()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value / scale
        val outcome = frame?.blockOutcome
        val short = workout.blocks.getOrNull(blockIndex)?.durationSec?.let { it * 1000L < GroupConfig.MIN_RACE_BLOCK_MS } == true
        if (outcome != null) {
            // a few seconds after a block: how it went, instead of the line
            Box(Modifier.size(u(width), u(LINE_HEIGHT))) {
                val rank = outcome.rank
                Txt(
                    if (rank != null) stringResource(Res.string.grp_block_place, outcome.blockNumber, ordinal(rank)) else stringResource(Res.string.grp_block_done, outcome.blockNumber),
                    size(30f), weight = FontWeight.Bold, maxLines = 1,
                )
                val won = when {
                    outcome.youWon -> stringResource(Res.string.grp_you_won)
                    outcome.winners.isNotEmpty() -> stringResource(Res.string.grp_won_by, outcome.winners.joinToString(", "))
                    else -> ""
                }
                Txt(
                    stringResource(Res.string.grp_block_percent, outcome.percent) + if (won.isEmpty()) "" else " · $won",
                    size(20f), Modifier.offset(y = u(44f)).width(u(width)), maxLines = 1,
                )
            }
        } else if (frame != null) {
            Label(frame, short && frame.mode == PelotonMode.TOGETHER, Modifier.width(u(LABEL_WIDTH)), ::u, ::size)
            // those who are gone stand apart at the end of the line, so that nobody disappears
            val apart = goneWidth(frame.gone.size)
            val lineWidth = width - LABEL_WIDTH - 8f - apart
            val crowded = frame.dots.size > 12
            val dot = if (frame.dots.size <= ONE_LANE_UP_TO) 46f else if (crowded) 35f else 38f
            val gap = if (frame.dots.size <= ONE_LANE_UP_TO) 50f else 41f
            val places = pelotonLayout(frame.dots.map { it.position }, lineWidth, dot, gap)
            val lanes = places.maxOfOrNull { it.lane }?.plus(1) ?: 1
            fun centre(lane: Int) = if (lanes == 1) LINE_HEIGHT / 2 else LINE_HEIGHT / 4 + lane * LINE_HEIGHT / 2
            Box(Modifier.offset(u(LABEL_WIDTH + 8f)).size(u(lineWidth), u(LINE_HEIGHT))) {
                for (lane in 0 until lanes) Box(Modifier.offset(y = u(centre(lane) - 2f)).size(u(lineWidth), u(4f)).background(Palette.fieldBorder))
                // the own dot last, so that it lies on top
                for ((d, place) in frame.dots.zip(places).sortedBy { it.first.you }) {
                    val own = if (d.you) dot + 6f else dot
                    Box(Modifier.offset(u(place.x - own / 2), u(centre(place.lane) - own / 2))) { Dot(d, own, ::u, ::size) }
                }
            }
        }
        if (frame != null && outcome == null && frame.gone.isNotEmpty()) {
            val away = frame.gone.take(GONE_SHOWN)
            val start = width - goneWidth(frame.gone.size)
            away.forEachIndexed { i, rower ->
                Box(Modifier.offset(u(start + i * GONE_STEP + (GONE_STEP - GONE_DOT) / 2), u((LINE_HEIGHT - GONE_DOT) / 2))) { Gone(rower, ::u, ::size) }
            }
            if (frame.gone.size > away.size) {
                Txt("+${frame.gone.size - away.size}", size(16f), Modifier.offset(u(start + away.size * GONE_STEP + 4f), u(LINE_HEIGHT / 2 - 11f)), color = Palette.mute, maxLines = 1)
            }
        }
        TimelineCanvas(workout, blockIndex, blockFraction, Modifier.offset(y = u(BAR_TOP)).size(u(width), u(12f)))
    }
}

@Composable
private fun Label(frame: PelotonFrame, shortBlock: Boolean, modifier: Modifier, u: (Float) -> Dp, size: (Float) -> Int) {
    Box(modifier.size(u(LABEL_WIDTH), u(LINE_HEIGHT))) {
        when (val label = frame.label) {
            is RankLabel.Together -> Txt(
                if (shortBlock) stringResource(Res.string.grp_short_block) else stringResource(Res.string.grp_together, label.count),
                // the longer sentence takes two lines, in a smaller letter
                size(if (shortBlock) 18f else 22f), weight = FontWeight.Bold, maxLines = 2,
            )
            is RankLabel.Place -> {
                Txt(stringResource(Res.string.grp_place, ordinal(label.rank), label.of), size(30f), weight = FontWeight.Bold, maxLines = 1)
                // during the rest it is the standing over the whole workout, not a gap to the next one
                val gap = label.gap.takeUnless { label.total }
                val words = if (label.total) stringResource(Res.string.grp_total) else when (gap) {
                    is Gap.Behind -> stringResource(Res.string.grp_behind, gap.points)
                    is Gap.Ahead -> stringResource(Res.string.grp_ahead, gap.points)
                    is Gap.EqualWith -> stringResource(Res.string.grp_equal)
                    null -> ""
                }
                Txt(words, size(18f), Modifier.offset(y = u(36f)), weight = FontWeight.Bold, maxLines = 1)
                // whom it is about: their letters in their colour, then the name
                val other = when (gap) {
                    is Gap.Behind -> Triple(gap.name, gap.letters, gap.colorIndex)
                    is Gap.EqualWith -> Triple(gap.name, gap.letters, gap.colorIndex)
                    else -> null
                }
                if (other != null) {
                    Box(Modifier.offset(y = u(60f))) { MemberDot(other.second, other.third.takeIf { it >= 0 }, u(24f), size(13f)) }
                    Txt(other.first, size(18f), Modifier.offset(u(28f), u(60f)).width(u(LABEL_WIDTH - 28f)), maxLines = 1)
                }
            }
            null -> Unit
        }
    }
}

/** Room at the end of the line for those who are gone. */
private fun goneWidth(count: Int): Float = if (count == 0) 0f else (minOf(count, GONE_SHOWN) + if (count > GONE_SHOWN) 1 else 0) * GONE_STEP

/** Somebody without a connection, or who left: a faded dot with a broken edge, with a clock while they may still come back. */
@Composable
private fun Gone(rower: GoneRower, u: (Float) -> Dp, size: (Float) -> Int) {
    val words = rower.name + ", " + stringResource(if (rower.left) Res.string.grp_left else Res.string.grp_away)
    Box(Modifier.size(u(GONE_DOT)).semantics(mergeDescendants = true) { contentDescription = words }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(noColour.copy(alpha = .5f))
            val dashes = PathEffect.dashPathEffect(floatArrayOf(this.size.width / 7, this.size.width / 9))
            drawCircle(Palette.mute, style = Stroke(this.size.width / 18, pathEffect = dashes))
        }
        rower.letters?.let { Txt(it, size(GONE_DOT * 0.4f), weight = FontWeight.Bold, color = Palette.mute, maxLines = 1) }
        if (!rower.left) Box(Modifier.align(Alignment.BottomEnd).size(u(16f)).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            nl.ergobuddy.ui.components.GlyphIcon(nl.ergobuddy.ui.components.Glyph.TIMER, u(14f))
        }
    }
}

/** One rower: letters in their colour; the own dot is dark with a yellow ring and says JIJ. A silent one is faded, with a clock. */
@Composable
private fun Dot(dot: PelotonDot, diameter: Float, u: (Float) -> Dp, size: (Float) -> Int) {
    // without a place: no colour, whatever the letters, so that standing at the back does not read as being last
    val colour = if (dot.colorIndex >= 0 && !dot.unplaced) memberColours[dot.colorIndex % memberColours.size] else noColour
    val you = stringResource(Res.string.grp_dot_you)
    val silent = stringResource(Res.string.grp_away)
    val label = (if (dot.you) you else dot.name) + if (dot.stale) ", $silent" else ""
    Box(Modifier.size(u(diameter)).semantics(mergeDescendants = true) { contentDescription = label }, contentAlignment = Alignment.Center) {
        val base = Modifier.fillMaxSize().alpha(if (dot.stale) 0.45f else 1f).clip(CircleShape).background(if (dot.you) Palette.ink else colour)
        Box(if (dot.you) base.border(u(4f), Palette.accent, CircleShape) else base, contentAlignment = Alignment.Center) {
            val letters = if (dot.you) you else dot.letters
            if (letters != null) {
                Txt(letters, size(diameter * if (dot.you) 0.34f else 0.42f), weight = FontWeight.Bold, color = if (dot.you) Color.White else Palette.ink, maxLines = 1)
            }
        }
        if (dot.stale) Box(Modifier.align(Alignment.BottomEnd).size(u(16f)).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            nl.ergobuddy.ui.components.GlyphIcon(nl.ergobuddy.ui.components.Glyph.TIMER, u(14f))
        }
        // moved up or down: a shape of its own, not a colour
        dot.arrow?.let {
            Txt(if (it == Arrow.UP) "▲" else "▼", size(16f), Modifier.align(Alignment.TopEnd).offset(u(3f), u(-4f)), maxLines = 1)
        }
    }
}
