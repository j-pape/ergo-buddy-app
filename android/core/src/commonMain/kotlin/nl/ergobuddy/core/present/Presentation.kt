package nl.ergobuddy.core.present

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.TargetState
import nl.ergobuddy.core.workout.TargetStatus
import kotlin.math.floor

/** Rounds half up to a whole number (kotlin.math.round would round half to even). */
fun roundHalfUpInt(x: Double): Int = floor(x + 0.5).toInt()

/** `m:ss` for a number of whole seconds (minutes can exceed 59: `75:00`). Negative values show as 0:00. */
fun formatClock(totalSeconds: Int): String {
    val s = if (totalSeconds < 0) 0 else totalSeconds
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** Elapsed time: whole seconds, rounded down (a clock that has not completed the second yet does not show it). */
fun formatElapsed(ms: Long): String = formatClock((ms / 1000).toInt())

/** Remaining time: whole seconds, rounded up (a countdown shows 0:01 until it is really over). */
fun formatRemaining(ms: Long): String = formatClock(((ms + 999) / 1000).toInt())

/** Split per 500 m as `m:ss`, rounded to the nearest whole second (half up). Never shows decimals. */
fun formatSplit(splitSec: Double): String = formatClock(roundHalfUpInt(splitSec))

/** Unit shown next to a target metric: W, bpm, or /500m for split. */
enum class MetricUnit(val label: String) { WATT("W"), BPM("bpm"), SEC_PER_500("/500m"), SPM("spm") }

fun TargetMetric.unit(): MetricUnit = when (this) {
    TargetMetric.POWER -> MetricUnit.WATT
    TargetMetric.HEART_RATE -> MetricUnit.BPM
    TargetMetric.SPLIT -> MetricUnit.SEC_PER_500
    TargetMetric.STROKE_RATE -> MetricUnit.SPM
}

/** `420 m` */
fun formatMeters(meters: Int): String = "$meters m"

/** Length of a block: `4:00` for a time block, `500 m` for a distance block. */
fun formatBlockLength(block: Block): String = block.distanceM?.let(::formatMeters) ?: formatClock(block.durationSec)

/** The range of a target as text: `210–230` or, for split, `1:54–1:50` (slow to fast, like the zone table and the gauge: easy to hard). */
fun formatRange(target: Target, display: PowerDisplay? = null): String = ShownTarget.of(target, display)?.rangeText() ?: formatRangeAsMade(target)

/** The unit that goes with [formatRange] for [target] in [display]. */
fun targetUnit(target: Target, display: PowerDisplay? = null): MetricUnit = ShownTarget.of(target, display)?.unit ?: target.metric.unit()

private fun formatRangeAsMade(target: Target): String = when (target) {
    is Target.Power -> "${target.minW}–${target.maxW}"
    is Target.HeartRate -> "${target.minBpm}–${target.maxBpm}"
    is Target.StrokeRate -> "${target.minSpm}–${target.maxSpm}"
    is Target.Split -> "${formatClock(target.slowestSec)}–${formatClock(target.fastestSec)}"
}

/**
 * Geometry of the half-circle gauge, always oriented by effort: left = too easy, right = too hard. For split the scale is reversed (slow on the left).
 * Fractions are along the arc, 0 = left end, 1 = right end. The scale extends 1.5 range widths beyond both bounds.
 *
 * @property fValue the position of the ball, clamped to the arc ends; null without a measured value
 * @property loLabel label of the left bound, [hiLabel] of the right bound (for split the left one is the slowest split)
 */
data class GaugeModel(
    val metric: TargetMetric,
    val fLo: Double,
    val fHi: Double,
    val fValue: Double?,
    val loLabel: String,
    val hiLabel: String,
    val valueText: String,
    val unit: MetricUnit,
)

fun gaugeModel(target: Target, state: TargetState, display: PowerDisplay? = null): GaugeModel {
    val base = gaugeModelAsMade(target, state)
    // a power target as split (or the other way round): same arc and ball, other numbers; see ShownTarget for the rounding at the edges
    val shown = ShownTarget.of(target, display)?.takeIf { it.converted } ?: return base
    return base.copy(
        loLabel = shown.easyText(),
        hiLabel = shown.hardText(),
        valueText = shown.valueText(shown.liveShown(state.value, state.status)),
        unit = shown.unit,
    )
}

private fun gaugeModelAsMade(target: Target, state: TargetState): GaugeModel {
    val lo = state.min
    val hi = state.max
    val width = hi - lo
    val pad = if (width > 0) width * 1.5 else 5.0
    val smin = lo - pad
    val smax = hi + pad
    val range = smax - smin
    val split = target is Target.Split
    fun frac(v: Double) = if (split) (smax - v) / range else (v - smin) / range
    val v = state.value
    val fLo = if (split) frac(hi) else frac(lo)
    val fHi = if (split) frac(lo) else frac(hi)
    return GaugeModel(
        metric = target.metric,
        fLo = fLo,
        fHi = fHi,
        fValue = v?.let { frac(it).coerceIn(0.0, 1.0) },
        loLabel = if (split) formatSplit(hi) else roundHalfUpInt(lo).toString(),
        hiLabel = if (split) formatSplit(lo) else roundHalfUpInt(hi).toString(),
        valueText = v?.let { if (split) formatSplit(it) else roundHalfUpInt(it).toString() } ?: "–",
        unit = target.metric.unit(),
    )
}

/** A number tile on the workout screen. */
enum class TileKind { SPLIT, SPM, POWER }

/**
 * Which tiles to show: the target metric lives in the gauge, so it is not repeated. [small] is an extra small tile next to the next-block card.
 * Power target: split + SPM. Split target: power + SPM. Stroke rate target: split + power. Heart rate target: split + SPM + small power. No target: power is in the gauge, so split + SPM.
 */
data class TileLayout(val first: TileKind, val second: TileKind, val small: TileKind?)

fun tileLayout(target: Target?, display: PowerDisplay? = null): TileLayout = when (ShownTarget.of(target ?: return tileLayoutAsMade(null), display)?.unit) {
    // the gauge shows the split: the watts get the tile; the gauge shows the watts: the split gets it
    MetricUnit.SEC_PER_500 -> TileLayout(TileKind.POWER, TileKind.SPM, null)
    MetricUnit.WATT -> TileLayout(TileKind.SPLIT, TileKind.SPM, null)
    else -> tileLayoutAsMade(target)
}

private fun tileLayoutAsMade(target: Target?): TileLayout = when (target) {
    is Target.Split -> TileLayout(TileKind.POWER, TileKind.SPM, null)
    is Target.HeartRate -> TileLayout(TileKind.SPLIT, TileKind.SPM, TileKind.POWER)
    is Target.StrokeRate -> TileLayout(TileKind.SPLIT, TileKind.POWER, null)
    else -> TileLayout(TileKind.SPLIT, TileKind.SPM, null)
}

/** Direction of a deviation text. */
enum class DeviationKind { BELOW, ABOVE, SLOWER, FASTER }

/** The deviation for the bottom line of the gauge, or null when in range or unknown. Uses the plain (not effort oriented) deviation: "6 bpm under", "3 s slower". */
data class Deviation(val kind: DeviationKind, val amount: Int)

/** The deviation in the display unit of [shown] (a converted target); otherwise as [deviationOf] says it. */
fun deviationOf(state: TargetState, shown: ShownTarget?): Deviation? =
    if (shown != null && shown.converted) shown.deviation(state.value, state.status) else deviationOf(state)

fun deviationOf(state: TargetState): Deviation? {
    if (state.status == TargetStatus.IN_RANGE || state.status == TargetStatus.NO_DATA) return null
    val amount = roundHalfUpInt(kotlin.math.abs(state.rawDeviation)).coerceAtLeast(1)
    val split = state.metric == TargetMetric.SPLIT
    val kind = when {
        split && state.rawDeviation > 0 -> DeviationKind.SLOWER
        split -> DeviationKind.FASTER
        state.rawDeviation < 0 -> DeviationKind.BELOW
        else -> DeviationKind.ABOVE
    }
    return Deviation(kind, amount)
}

/** What the "Straks" card says about the next block: name, duration and target range text (null without target). */
data class NextBlockInfo(val name: String, val duration: String, val targetText: String?, val unit: MetricUnit?)

fun nextBlockInfo(block: Block, display: PowerDisplay? = null): NextBlockInfo {
    val t = block.target
    return NextBlockInfo(block.name, formatBlockLength(block), t?.let { formatRange(it, display) }, t?.let { targetUnit(it, display) })
}

/** True if the block has no target and is a rest block: the gauge then shows a calm "rest" state instead of "free rowing". */
fun isRest(block: Block): Boolean = block.kind == BlockKind.REST

/**
 * Relative intensity of a block in watts, for the height of the block in the timeline. Targets are converted to the power that matches them
 * (split via the pace formula, heart rate via the demo's steady-state estimate); blocks without target get a low default (rest) or a medium one.
 */
fun blockIntensity(block: Block): Double = when (val t = block.target) {
    is Target.Power -> (t.minW + t.maxW) / 2.0
    is Target.Split -> nl.ergobuddy.core.sim.RowingPhysics.powerFromSplit((t.fastestSec + t.slowestSec) / 2.0)
    is Target.HeartRate -> (((t.minBpm + t.maxBpm) / 2.0) - 85.0) / 0.4
    // only the height in the timeline: 18 spm about as high as a steady block, 24 spm as high as a hard one
    is Target.StrokeRate -> ((t.minSpm + t.maxSpm) / 2.0 - 10.0) * 14.0
    null -> if (block.kind == BlockKind.REST) 60.0 else 100.0
}
