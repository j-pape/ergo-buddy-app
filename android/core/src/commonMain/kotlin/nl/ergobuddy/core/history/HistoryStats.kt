package nl.ergobuddy.core.history

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.weekIndexOf
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.workout.HeartRateZones

/** What the statistics need to know about a stored session. */
data class SessionBrief(val startedAtMs: Long, val durationSec: Int, val distanceM: Int?, val workoutId: String?, val demo: Boolean = false)

data class Last7Days(val workouts: Int, val seconds: Int, val distanceM: Int)

object HistoryStats {
    private const val DAY_MS = 86_400_000L

    /** Sessions that started in the 7 x 24 hours before [nowMs]. */
    fun last7Days(sessions: List<SessionBrief>, nowMs: Long): Last7Days {
        val recent = sessions.filter { !it.demo }.filter { it.startedAtMs in (nowMs - 7 * DAY_MS)..nowMs }
        return Last7Days(recent.size, recent.sumOf { it.durationSec }, recent.sumOf { it.distanceM ?: 0 })
    }

    /** Minutes rowed per calendar week (Monday to Sunday, local time), the [weeks] most recent weeks, oldest first; the last entry is the current week. */
    fun weeklyMinutes(sessions: List<SessionBrief>, nowMs: Long, utcOffsetMinutes: Int, weeks: Int = 8): List<Int> {
        val current = weekIndexOf(civilDateOf(nowMs, utcOffsetMinutes).epochDay)
        val seconds = LongArray(weeks)
        for (s in sessions.filter { !it.demo }) {
            val w = weekIndexOf(civilDateOf(s.startedAtMs, utcOffsetMinutes).epochDay)
            val i = (weeks - 1 - (current - w)).toInt()
            if (i in 0 until weeks) seconds[i] += s.durationSec.toLong()
        }
        return seconds.map { roundHalfUpInt(it / 60.0) }
    }

    /**
     * Change in percent of the minutes in the last 7 x 24 hours against the 7 x 24 hours before (rounded); null when the earlier period has nothing to compare with.
     * Rolling windows, so a Monday morning does not read as "-100 %".
     */
    fun last7DaysChangePercent(sessions: List<SessionBrief>, nowMs: Long): Int? {
        fun seconds(from: Long, to: Long) = sessions.filter { !it.demo && it.startedAtMs > from && it.startedAtMs <= to }.sumOf { it.durationSec }
        val prev = seconds(nowMs - 14 * DAY_MS, nowMs - 7 * DAY_MS)
        if (prev <= 0) return null
        return roundHalfUpInt((seconds(nowMs - 7 * DAY_MS, nowMs) - prev) * 100.0 / prev)
    }

    /** Share of the samples with a heart rate per zone Z1..Z5 in whole percent (sums to 100 unless there are no heart rate samples: then all 0). */
    fun hrZoneShares(samples: List<SamplePoint>, zones: HeartRateZones): List<Int> {
        val counts = IntArray(5)
        var n = 0
        for (s in samples) {
            val hr = s.heartRate ?: continue
            counts[zones.zoneOf(hr) - 1]++
            n++
        }
        if (n == 0) return List(5) { 0 }
        val raw = counts.map { it * 100.0 / n }
        val shares = raw.map { it.toInt() }.toMutableList()
        // largest remainder: make the percentages add up to exactly 100
        var missing = 100 - shares.sum()
        for (i in raw.indices.sortedByDescending { raw[it] - shares[it] }) {
            if (missing <= 0) break
            shares[i]++
            missing--
        }
        return shares
    }

    /** Parses a stored power target such as `210–230 W` into its bounds; null for other targets (heart rate, split, none). */
    fun powerBand(targetText: String): IntRange? {
        val t = targetText.trim()
        if (!t.endsWith(" W")) return null
        val parts = t.removeSuffix(" W").split('–')
        if (parts.size != 2) return null
        val lo = parts[0].trim().toIntOrNull() ?: return null
        val hi = parts[1].trim().toIntOrNull() ?: return null
        return lo..hi
    }
}
