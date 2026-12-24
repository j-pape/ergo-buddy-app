package nl.ergobuddy.core.present

import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetStatus

/**
 * How the rower wants to read a power target: in watts or as a split per 500 m. This is DISPLAY ONLY: targets, scoring, recording, history, sync, export
 * and group messages stay in the unit they were made in. The split is derived from the watts with the Concept2 formula ([RowingPhysics]), like every other
 * split in the app.
 */
enum class PowerDisplay {
    WATT, SPLIT;

    /** The other one (what a tap on the gauge switches to). */
    fun other(): PowerDisplay = if (this == WATT) SPLIT else WATT

    companion object {
        /** What a device shows until the rower chooses (also after "Alle gegevens wissen"): most rowers know their split best. */
        val DEFAULT = SPLIT

        /** What is stored on the device; anything unknown (or nothing) is the [DEFAULT]. */
        fun parse(stored: String?): PowerDisplay = entries.firstOrNull { it.name == stored?.trim() } ?: DEFAULT
    }
}

/** Highest split that is shown for a power: a power this low is not rowing at all. */
private const val NO_SPLIT_SEC = 999

/**
 * A target range as it is SHOWN, in whole numbers of the display unit. [easy] is the end that is easier, [hard] the end that is harder: for watts
 * easy < hard, for split easy (slow) >= hard (fast). The scoring never uses these numbers; they are rounded for the eye.
 *
 * Rounding rule (the edges): every shown number is the exact value rounded half up. A live value that is shown next to the bounds is then moved by at most
 * one unit so that it can never say the opposite of the status that was scored on the exact numbers: in range = between the shown bounds, too easy = beyond
 * the shown easy bound, too hard = beyond the shown hard bound ([liveShown]).
 */
class ShownTarget internal constructor(
    val unit: MetricUnit,
    /** Null = no limit on the easy side (a power target from 0 W). */
    val easy: Int?,
    val hard: Int,
    /** True when the unit is not the one the target was made in (a watt target as split, or a split target in watts). */
    val converted: Boolean,
    private val authored: Authored,
) {
    internal enum class Authored { WATT, SPLIT }

    private val split get() = unit == MetricUnit.SEC_PER_500

    /** `210–230` in watts, `1:58–1:55` as split: slow to fast, easy to hard. */
    fun rangeText(): String = "${boundText(easy)}–${boundText(hard)}"

    fun easyText(): String = boundText(easy)
    fun hardText(): String = boundText(hard)

    private fun boundText(v: Int?): String = if (v == null) "–" else if (split) formatClock(v) else v.toString()

    /** The text of a live number in the display unit; "–" when there is none. */
    fun valueText(v: Int?): String = boundText(v)

    /**
     * The live value [raw] (in the unit the target was made in: watts for a power target, seconds for a split target) as a whole number of the display
     * unit, for the [status] that the engine scored on the exact numbers. Null without a value or for a power too low to have a split.
     */
    fun liveShown(raw: Double?, status: TargetStatus): Int? {
        if (raw == null) return null
        val exact = when {
            !converted -> raw
            authored == Authored.WATT -> Pace.splitFromWatts(raw) ?: return null // watts shown as split
            else -> RowingPhysics.powerFromSplit(raw) // split shown as watts
        }
        val shown = roundHalfUpInt(exact)
        if (!converted) return shown
        // on the effort axis a bigger number is always harder (watts as they are, split seconds negated), so one rule serves both units
        val sign = if (split) -1 else 1
        val e = sign * shown
        val easyE = easy?.let { sign * it }
        val hardE = sign * hard
        val moved = when (status) {
            TargetStatus.IN_RANGE -> e.coerceIn(easyE ?: Int.MIN_VALUE, hardE)
            TargetStatus.TOO_LOW -> if (easyE == null) e else minOf(e, easyE - 1)
            TargetStatus.TOO_HIGH -> maxOf(e, hardE + 1)
            TargetStatus.NO_DATA -> e
        }
        return sign * moved
    }

    /**
     * The deviation to show for [status], in the display unit: how far the shown live value is from the shown bound it is beyond (always at least 1),
     * or null when in range or unknown.
     */
    fun deviation(raw: Double?, status: TargetStatus): Deviation? {
        if (status != TargetStatus.TOO_LOW && status != TargetStatus.TOO_HIGH) return null
        val live = liveShown(raw, status) ?: return null
        return if (status == TargetStatus.TOO_LOW) {
            val bound = easy ?: return null
            Deviation(if (split) DeviationKind.SLOWER else DeviationKind.BELOW, kotlin.math.abs(live - bound).coerceAtLeast(1))
        } else {
            Deviation(if (split) DeviationKind.FASTER else DeviationKind.ABOVE, kotlin.math.abs(live - hard).coerceAtLeast(1))
        }
    }

    companion object {
        /**
         * The range of [target] in [display]; null for a heart rate or stroke rate target (they do not change). A target in the unit that is asked for
         * is shown as it is, and so is every target when [display] is null (the numbers as they were made, for recorded data and the like).
         */
        fun of(target: Target, display: PowerDisplay?): ShownTarget? = when (target) {
            is Target.Power -> when (display) {
                PowerDisplay.WATT, null -> ShownTarget(MetricUnit.WATT, target.minW, target.maxW, false, Authored.WATT)
                PowerDisplay.SPLIT -> ShownTarget(
                    MetricUnit.SEC_PER_500, splitOf(target.minW.toDouble()), splitOf(target.maxW.toDouble()) ?: NO_SPLIT_SEC, true, Authored.WATT,
                )
            }
            is Target.Split -> when (display) {
                PowerDisplay.SPLIT, null -> ShownTarget(MetricUnit.SEC_PER_500, target.slowestSec, target.fastestSec, false, Authored.SPLIT)
                PowerDisplay.WATT -> ShownTarget(
                    MetricUnit.WATT, Pace.watts(target.slowestSec.toDouble()), Pace.watts(target.fastestSec.toDouble()), true, Authored.SPLIT,
                )
            }
            else -> null
        }

        private fun splitOf(watts: Double): Int? = Pace.splitSec(watts)

        /** A power as text in [display]: `210` or `1:57`. Null when it is too low to have a split. */
        fun powerText(watts: Double, display: PowerDisplay): String? = when (display) {
            PowerDisplay.WATT -> roundHalfUpInt(watts).toString()
            PowerDisplay.SPLIT -> Pace.splitSec(watts)?.let(::formatClock)
        }
    }
}

/** A power with its unit as the rower reads it: `210 W` or `1:57 /500m` (`– /500m` for a power too low to have a split). */
fun powerLabel(watts: Double, display: PowerDisplay): String = when (display) {
    PowerDisplay.WATT -> "${roundHalfUpInt(watts)} ${MetricUnit.WATT.label}"
    PowerDisplay.SPLIT -> "${Pace.splitSec(watts)?.let(::formatClock) ?: "–"} ${MetricUnit.SEC_PER_500.label}"
}

fun powerLabel(watts: Int, display: PowerDisplay): String = powerLabel(watts.toDouble(), display)

/** An FTP as the rower reads it, with the watts beside the split because the FTP itself is kept in watts: `200 W` or `2:01 /500m (200 W)`. */
fun ftpLabel(watts: Int, display: PowerDisplay): String =
    if (display == PowerDisplay.WATT) powerLabel(watts, display) else "${powerLabel(watts, display)} (${powerLabel(watts, PowerDisplay.WATT)})"

/** The range of a power target with its unit: `200–230 W` or `2:01–1:57 /500m`. */
fun powerRangeLabel(minW: Int, maxW: Int, display: PowerDisplay): String {
    val shown = ShownTarget.of(Target.Power(minW, maxW), display)!!
    return "${shown.rangeText()} ${shown.unit.label}"
}
