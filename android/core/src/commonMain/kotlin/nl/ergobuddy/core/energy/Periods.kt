package nl.ergobuddy.core.energy

import nl.ergobuddy.core.profile.CivilDate
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.weekIndexOf

/** The periods a total can be shown for. A week starts on Monday; a season runs from 1 September to 31 August, so a winter stays together. */
enum class PeriodType { WEEK, MONTH, SEASON, ALL }

/** One period of a type, named by its first day ([start] is null for [PeriodType.ALL]). */
data class PeriodId(val type: PeriodType, val start: CivilDate?) {
    /** Stable text that identifies the period (for choices derived from it). */
    val key: String get() = if (start == null) type.name else "${type.name}:${start.year}-${start.month}-${start.day}"

    /** For a season: the year it started in (`2025` for the season 2025/2026). */
    val seasonStartYear: Int? get() = if (type == PeriodType.SEASON) start?.year else null
}

/** What the history needs of a session for the totals. [demo] sessions never count. */
data class EnergyEntry(val startedAtMs: Long, val wh: Double?, val demo: Boolean)

/**
 * The total of a period. [current] is false when the chosen period had no workouts and [id] is the latest earlier period of that type that has some.
 */
data class PeriodTotal(val id: PeriodId, val current: Boolean, val totalWh: Double, val workouts: Int)

object EnergyPeriods {
    /** The period of [type] that holds [epochMs], in local time ([utcOffsetMinutes]). */
    fun periodOf(type: PeriodType, epochMs: Long, utcOffsetMinutes: Int): PeriodId {
        val d = civilDateOf(epochMs, utcOffsetMinutes)
        return when (type) {
            PeriodType.ALL -> PeriodId(type, null)
            PeriodType.MONTH -> PeriodId(type, CivilDate(d.year, d.month, 1, 0))
            PeriodType.SEASON -> PeriodId(type, CivilDate(if (d.month >= 9) d.year else d.year - 1, 9, 1, 0))
            PeriodType.WEEK -> {
                val monday = weekIndexOf(d.epochDay) * 7 - 3 // epoch day of that Monday
                PeriodId(type, civilDateOfDay(monday))
            }
        }
    }

    private fun civilDateOfDay(epochDay: Long): CivilDate = civilDateOf(epochDay * 86_400_000L, 0)

    /**
     * The total for [type] at [nowMs]: the current period, or when it has no workout with energy the latest period of that type that has
     * ([PeriodTotal.current] false). Null when no workout has energy at all. Demo sessions never count.
     */
    fun total(entries: List<EnergyEntry>, type: PeriodType, nowMs: Long, utcOffsetMinutes: Int): PeriodTotal? {
        val counted = entries.filter { !it.demo && it.wh != null }
        if (counted.isEmpty()) return null
        val byPeriod = counted.groupBy { periodOf(type, it.startedAtMs, utcOffsetMinutes) }
        val now = periodOf(type, nowMs, utcOffsetMinutes)
        byPeriod[now]?.let { return PeriodTotal(now, true, it.sumOf { e -> e.wh!! }, it.size) }
        val latest = byPeriod.keys.maxBy { it.start?.epochDay ?: 0L }
        val list = byPeriod.getValue(latest)
        return PeriodTotal(latest, false, list.sumOf { it.wh!! }, list.size)
    }
}
