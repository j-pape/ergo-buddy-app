package nl.ergobuddy.ui.app

import kotlinx.coroutines.flow.first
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
        choice == RaceOpponentChoice.BEST && best == null -> RaceOpponentChoice.NONE
        choice != null -> choice
        best != null -> RaceOpponentChoice.BEST
        else -> RaceOpponentChoice.NONE
    }

    /** The target time shown: the one chosen, else the suggestion for the FTP; null = an empty field. */
    fun target(ftpW: Int?): Long? = targetMs ?: nl.ergobuddy.core.race.RaceTargets.suggestedMs(course, ftpW)
}

/** The ghost of the best time on [course] among [sessions], or null when there is none (or it was stored without checkpoints). */
internal fun bestTrackOf(sessions: List<StoredSession>, course: nl.ergobuddy.core.race.RaceCourse): nl.ergobuddy.core.race.RaceTrack? {
    val key = raceBestsOf(sessions)[course.id]?.key ?: return null
    val game = sessions.firstOrNull { it.uuid == key }?.let { RaceGame.from(it.record.game) } ?: return null
    return nl.ergobuddy.core.race.RaceTrack.fromCheckpoints(course, game.checkpointsMs)
}

internal fun bingoHistoryOf(sessions: List<StoredSession>, level: nl.ergobuddy.core.group.BingoLevel): nl.ergobuddy.core.bingo.BingoHistory =
    nl.ergobuddy.core.bingo.BingoHistory.of(sessions.map { it.record }, level)

internal fun slingshotHistoryOf(sessions: List<StoredSession>): nl.ergobuddy.core.slingshot.SlingshotHistory =
    nl.ergobuddy.core.slingshot.SlingshotHistory.of(sessions.map { it.record })

/**
 * The list of stored games as it was when the game that was just finished had been stored (identity, not content, is what counts when it is compared): the next game of
 * "Nog een keer!" takes its opponent, best and previous game from it, so it never depends on what is derived from the list a moment later.
 */
class SettledSessions(val list: List<StoredSession>)

/** How long "Nog een keer!" waits for the stored game to show up in the list, at most. */
internal const val AGAIN_LIMIT_MS = 3_000L

/**
 * Waits until [sessions] holds the game with [id] and returns that list. Without an id (nothing was stored, or it already had been) it returns the list as it is. When it is
 * not there within [limitMs] it returns the list as it is: the next game then starts without the game that was just stored (it will be in the history later) rather than
 * not starting.
 */
internal suspend fun awaitStored(sessions: kotlinx.coroutines.flow.StateFlow<List<StoredSession>>, id: Long?, limitMs: Long = AGAIN_LIMIT_MS): List<StoredSession> {
    if (id == null) return sessions.value
    return kotlinx.coroutines.withTimeoutOrNull(limitMs) { sessions.first { list -> list.any { it.id == id } } } ?: sessions.value
}

internal fun raceBestsOf(sessions: List<StoredSession>): Map<String, RaceBest> =
    RaceRecords.bests(sessions.mapNotNull { s -> RaceGame.from(s.record.game)?.let { RaceRecordItem(s.uuid, s.record.startedAtMs, it, s.record.isDemo) } })

/** The opponent as it is stored with the race. */
fun RaceOpponentChoice.stored(timeMs: Long?): RaceOpponent = when (this) {
    RaceOpponentChoice.BEST -> RaceOpponent(RaceOpponent.GHOST, timeMs)
    RaceOpponentChoice.TARGET -> RaceOpponent(RaceOpponent.TARGET, timeMs)
    RaceOpponentChoice.NONE -> RaceOpponent(RaceOpponent.NONE, null)
}
