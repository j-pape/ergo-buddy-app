package nl.ergobuddy.ui.app

import nl.ergobuddy.core.race.RaceBest
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceRecordItem
import nl.ergobuddy.core.race.RaceRecords
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.storage.StoredSession

/** Who a solo race is against. */
enum class RaceOpponentChoice { BEST, TARGET, NONE }

/**
 * What has been chosen on the Race page. [choice] null = nothing chosen yet: the own best time when there is one, else a target time. [targetMs] is a
 * time typed or stepped to; null = the suggestion from the FTP, or empty without one.
 */
data class RaceSetup(
    val course: RaceCourse = RaceCourse.M2000,
    val choice: RaceOpponentChoice? = null,
    val targetMs: Long? = null,
) {
    /** What the choice comes to: a best time that is not there is no choice. */
    fun effectiveChoice(best: RaceBest?): RaceOpponentChoice = when {
        choice == RaceOpponentChoice.BEST && best == null -> RaceOpponentChoice.TARGET
        choice != null -> choice
        best != null -> RaceOpponentChoice.BEST
        else -> RaceOpponentChoice.TARGET
    }

    /** The target time shown: the one chosen, else the suggestion for the FTP; null = an empty field. */
    fun target(ftpW: Int?): Long? = targetMs ?: nl.ergobuddy.core.race.RaceTargets.suggestedMs(course, ftpW)
}

internal fun raceBestsOf(sessions: List<StoredSession>): Map<String, RaceBest> =
    RaceRecords.bests(sessions.mapNotNull { s -> RaceGame.from(s.record.game)?.let { RaceRecordItem(s.uuid, s.record.startedAtMs, it, s.record.isDemo) } })

/** The opponent as it is stored with the race. */
fun RaceOpponentChoice.stored(timeMs: Long?): RaceOpponent = when (this) {
    RaceOpponentChoice.BEST -> RaceOpponent(RaceOpponent.GHOST, timeMs)
    RaceOpponentChoice.TARGET -> RaceOpponent(RaceOpponent.TARGET, timeMs)
    RaceOpponentChoice.NONE -> RaceOpponent(RaceOpponent.NONE, null)
}
