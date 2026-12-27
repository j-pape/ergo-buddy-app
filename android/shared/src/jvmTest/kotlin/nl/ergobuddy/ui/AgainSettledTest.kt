package nl.ergobuddy.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.slingshot.RoundScore
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotRecorder
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.app.AGAIN_LIMIT_MS
import nl.ergobuddy.ui.app.awaitStored
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Nog een keer!" waits for the stored game itself, by its id, with a limit and a defined outcome; virtual time, no real clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class AgainSettledTest {
    private fun stored(id: Long, total: Int = 3000): StoredSession {
        val attempt = SlingshotAttempt(List(5) { RoundScore(it + 1, total, 14, false) }, List(5) { List(30) { s -> total * (s + 1) / 30 } })
        val record = SlingshotRecorder().build(attempt, 1_000_000L + id, 480, RecordingSource(demo = false))!!
        return StoredSession(id, record, "uuid-$id")
    }

    @Test fun itWaitsForTheStoredGameByItsIdAndNotForAnythingElseThatArrivesFirst() = runTest {
        val flow = MutableStateFlow(emptyList<StoredSession>()) // the list is still loading
        val result = async { awaitStored(flow, 7) }
        delay(300)
        flow.value = listOf(stored(3)) // another game shows up first, the size grows, but it is not this game
        delay(300)
        assertTrue(!result.isCompleted, "another game in the list is not the game that was just stored")
        flow.value = listOf(stored(3), stored(7))
        val list = result.await()
        assertTrue(list.any { it.id == 7L })
        assertEquals(600, currentTime, "it did not wait longer than it had to")
    }

    @Test fun whenTheGameDoesNotShowUpItGivesTheListAsItIsAtTheLimitAndTheNextGameStartsAnyway() = runTest {
        val flow = MutableStateFlow(listOf(stored(1)))
        val list = awaitStored(flow, 99)
        assertEquals(AGAIN_LIMIT_MS, currentTime)
        assertEquals(listOf(1L), list.map { it.id }, "the list as it is: the game that was just stored is not in it")
    }

    @Test fun withoutAnIdNothingWasStoredOrItIsDoneAndItDoesNotWaitAtAll() = runTest {
        val flow = MutableStateFlow(listOf(stored(1)))
        val list = awaitStored(flow, null)
        assertEquals(0, currentTime)
        assertEquals(1, list.size)
    }

    @Test fun aGameThatIsAlreadyInTheListIsNotWaitedFor() = runTest {
        val flow = MutableStateFlow(listOf(stored(1), stored(2)))
        awaitStored(flow, 2)
        assertEquals(0, currentTime)
    }
}
