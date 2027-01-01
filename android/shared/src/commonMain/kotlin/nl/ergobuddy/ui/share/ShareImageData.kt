package nl.ergobuddy.ui.share

import nl.ergobuddy.core.history.HistoryStats
import nl.ergobuddy.core.language.ContentNames
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.displayAvgSplitSec

/** The Dutch texts of the two images, resolved by the caller (the renderer itself uses no resources). */
data class ShareLabels(
    val site: String,
    val time: String,
    val avgPower: String,
    val inTarget: String,
    val distance: String,
    val avgSplit: String,
    val strokeRate: String,
    val avgHeartRate: String,
    val timeInTarget: String,
    val legendPower: String,
    val legendTarget: String,
    val legendHeartRate: String,
    val minutes: String,
    val seconds: String,
    val perMinute: String,
    val noSamples: String,
)

/** One 1 Hz measurement; a missing value is null. */
data class ShareSample(val tSec: Int, val powerW: Int?, val heartRate: Int?)

/** One block of the session: where it lies on the time axis and, for a target in watts (or a split, converted), its band. */
data class ShareBlock(val startSec: Int, val endSec: Int, val bandW: IntRange?)

/**
 * Everything the two images show, with the values exactly as the app shows them (see [SessionRecord.displayAvgSplitSec]: the split comes from the power,
 * the distance is the one of the summary and the result). A value that is null is left out of the image, with its tile or line.
 */
data class ShareImageData(
    val title: String,
    /** The date of the training, e.g. `dinsdag 22 december 2026`. */
    val dateText: String,
    val durationSec: Int,
    val distanceM: Int?,
    val avgPowerW: Int?,
    val splitSec: Int?,
    val strokeRate: Int?,
    val inTargetPct: Int?,
    val avgHeartRate: Int?,
    val blocks: List<ShareBlock>,
    val samples: List<ShareSample>,
) {
    /** Does the session hold any heart rate at all (decides whether the switch is offered)? */
    val hasHeartRate: Boolean get() = avgHeartRate != null || samples.any { it.heartRate != null }

    /** The same data without any heart rate: what the renderer gets when the switch is off, so that it cannot show any by mistake. */
    fun withoutHeartRate(): ShareImageData = copy(avgHeartRate = null, samples = samples.map { it.copy(heartRate = null) })

    /** The plotted line needs at least two points with a value. */
    val hasChart: Boolean get() = samples.count { it.powerW != null } >= 2

    val hasBands: Boolean get() = blocks.any { it.bandW != null }

    companion object {
        /** [dateText] is the date of the training (not of the sharing). */
        fun from(record: SessionRecord, dateText: String, names: ContentNames = ContentNames.of(Language.CANONICAL)): ShareImageData {
            var cum = 0
            val blocks = record.blocks.sortedBy { it.index }.map { b ->
                val start = cum
                cum += b.durationSec
                ShareBlock(start, cum, HistoryStats.powerBand(b.targetText) ?: splitBand(b.targetText))
            }
            return ShareImageData(
                title = names.workoutName(record.workoutId, record.workoutName),
                dateText = dateText,
                durationSec = record.durationSec,
                distanceM = record.distanceM?.takeIf { it > 0 },
                avgPowerW = record.avgPowerW,
                splitSec = record.displayAvgSplitSec,
                strokeRate = record.avgSpm?.takeIf { it > 0 },
                inTargetPct = record.timeInTargetPct,
                avgHeartRate = record.avgHeartRate,
                blocks = blocks,
                samples = record.samples.map { ShareSample(it.tSec, it.powerW, it.heartRate) },
            )
        }

        /** `2:27–2:13 /500m` (slowest–fastest) as a band in watts, so a split target shows in the power chart too; null for other texts. */
        fun splitBand(targetText: String): IntRange? {
            val t = targetText.trim().removeSuffix("/500m").trim()
            val parts = t.split('–')
            if (parts.size != 2) return null
            fun sec(s: String): Int? = s.trim().split(':').takeIf { it.size == 2 }?.let { (m, x) -> (m.toIntOrNull() ?: return null) * 60 + (x.toIntOrNull() ?: return null) }
            val slow = sec(parts[0]) ?: return null
            val fast = sec(parts[1]) ?: return null
            if (slow <= 0 || fast <= 0) return null
            return minOf(Pace.watts(slow.toDouble()), Pace.watts(fast.toDouble()))..maxOf(Pace.watts(slow.toDouble()), Pace.watts(fast.toDouble()))
        }
    }
}

/** Whole number with a dot between the thousands, as written in Dutch: `9.466`. */
fun formatDutchNumber(n: Int): String {
    val digits = kotlin.math.abs(n).toString()
    val grouped = buildString {
        digits.forEachIndexed { i, c ->
            if (i > 0 && (digits.length - i) % 3 == 0) append('.')
            append(c)
        }
    }
    return if (n < 0) "-$grouped" else grouped
}
