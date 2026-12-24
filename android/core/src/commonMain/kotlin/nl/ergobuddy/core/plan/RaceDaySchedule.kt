package nl.ergobuddy.core.plan

import nl.ergobuddy.core.present.roundHalfUpInt
import kotlin.math.ceil

/** One turn of a long race rowed in turns, in minutes after midnight of race day (it may run past 24 hours). */
data class RaceTurn(val fromMinute: Int, val toMinute: Int, val rowing: Boolean)

object RaceDaySchedule {
    /**
     * The turns from [startMinute] until the race is probably finished, starting with the rower at the oars. How long the race takes is a guess from
     * the distance and [PlanRules.WHERRY_KMH], so the app says the list is a guide.
     */
    fun turns(race: Race, startMinute: Int): List<RaceTurn> {
        val turns = race.turns ?: return emptyList()
        val total = ceil(race.distanceM / 1000.0 / PlanRules.WHERRY_KMH * 60).toInt()
        val result = ArrayList<RaceTurn>()
        var at = 0
        var rowing = true
        while (at < total) {
            val length = if (rowing) turns.onMinutes else turns.offMinutes
            result += RaceTurn(startMinute + at, startMinute + at + length, rowing)
            at += length
            rowing = !rowing
        }
        return result
    }

    /** The effort to row at, in watts for this FTP, rounded to 5 W. */
    fun watts(race: Race, ftpW: Int): IntRange {
        val effort = PlanRules.raceEffort(race)
        fun w(fraction: Double) = roundHalfUpInt(ftpW * fraction / 5.0) * 5
        return w(effort.start)..w(effort.endInclusive)
    }

    val STROKE_RATE = 18..22
}
