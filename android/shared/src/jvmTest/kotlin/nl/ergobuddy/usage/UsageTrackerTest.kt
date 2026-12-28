package nl.ergobuddy.usage

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.group.TextStore
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryStore(var text: String? = null) : TextStore {
    var saves = 0
    override suspend fun load(): String? = text
    override suspend fun save(text: String?) { this.text = text; saves++ }
}

private class FakeApi(var fail: Boolean = false) : UsageApi {
    val reports = ArrayList<List<UsageCount>>()
    /** What the file held at the moment of the request: the counts must be gone from it by then. */
    var fileAtRequest: String? = null
    var store: MemoryStore? = null
    override suspend fun send(counts: List<UsageCount>) {
        fileAtRequest = store?.text
        reports += counts
        if (fail) throw IllegalStateException("no connection")
    }
}

/** Nothing is counted or sent before a yes; what waits goes out once; and an offline phone, a failing request and the demo lose a count rather than double it. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UsageTrackerTest {
    private fun TestScope.tracker(store: MemoryStore = MemoryStore(), api: FakeApi = FakeApi(), enabled: Boolean = true): UsageTracker {
        api.store = store
        return UsageTracker(store, api, backgroundScope, enabled)
    }

    // runCurrent, not advanceUntilIdle: the tracker works in the background scope, which the latter does not wait for
    private fun TestScope.idle() = testScheduler.runCurrent()

    @Test fun nothingIsStoredOrSentWhileNotAsked() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api)
        t.record(UsageEvent.WORKOUT_STARTED, "rustig-duur-30")
        t.record(UsageEvent.WORKOUT_FINISHED, "rustig-duur-30")
        idle()
        assertEquals(UsageConsent.NOT_ASKED, t.consent.value)
        assertTrue(api.reports.isEmpty())
        assertNull(store.text)
        assertTrue(t.waiting().isEmpty())
    }

    @Test fun nothingIsStoredOrSentAfterNo() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api)
        t.setConsent(UsageConsent.NO)
        t.record(UsageEvent.GAME_STARTED, "bingo")
        t.record(UsageEvent.GAME_FINISHED, "bingo")
        idle()
        assertTrue(api.reports.isEmpty())
        assertTrue(t.waiting().isEmpty())
        assertFalse("bingo" in store.text.orEmpty())
        // and the answer is remembered: a new tracker on the same file is still at no
        val again = tracker(store, api)
        idle()
        assertEquals(UsageConsent.NO, again.consent.value)
    }

    @Test fun afterYesCountsWaitAndAFinishedTrainingSendsThemOnce() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api)
        t.setConsent(UsageConsent.YES)
        t.record(UsageEvent.WORKOUT_STARTED, "rustig-duur-30")
        t.record(UsageEvent.WORKOUT_STARTED, "rustig-duur-30")
        t.record(UsageEvent.GAME_STARTED, "bingo")
        idle()
        assertTrue(api.reports.isEmpty(), "a start alone does not send: not during a training")
        assertEquals(listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "rustig-duur-30", 2), UsageCount(UsageEvent.GAME_STARTED, "bingo", 1)), t.waiting())
        t.record(UsageEvent.WORKOUT_FINISHED, "rustig-duur-30")
        idle()
        assertEquals(1, api.reports.size)
        assertEquals(
            listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "rustig-duur-30", 2), UsageCount(UsageEvent.GAME_STARTED, "bingo", 1), UsageCount(UsageEvent.WORKOUT_FINISHED, "rustig-duur-30", 1)),
            api.reports.single(),
        )
        // taken out of the file before the request was made, and never sent again
        assertFalse("rustig-duur-30" in api.fileAtRequest.orEmpty())
        t.flush()
        idle()
        assertEquals(1, api.reports.size)
        assertTrue(t.waiting().isEmpty())
    }

    @Test fun waitingCountsSurviveARestartAndGoOutAtTheStart() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val first = tracker(store, FakeApi())
        first.setConsent(UsageConsent.YES)
        first.record(UsageEvent.GAME_STARTED, "tug")
        idle()
        assertTrue("tug" in store.text.orEmpty())
        // the next start of the app
        val second = tracker(store, api)
        idle()
        assertEquals(listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 1)), api.reports.single())
        assertEquals(UsageConsent.YES, second.consent.value)
    }

    @Test fun switchingOffDeletesWhatWaitsAtOnce() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api)
        t.setConsent(UsageConsent.YES)
        t.record(UsageEvent.WORKOUT_STARTED, "own")
        idle()
        assertEquals(1, t.waiting().size)
        t.setConsent(UsageConsent.NO)
        idle()
        assertTrue(t.waiting().isEmpty())
        assertFalse("own" in store.text.orEmpty())
        t.flush()
        assertTrue(api.reports.isEmpty())
    }

    @Test fun aFailingRequestLosesTheCountsAndNeverResendsThem() = runTest {
        val store = MemoryStore()
        val api = FakeApi(fail = true)
        val t = tracker(store, api)
        t.setConsent(UsageConsent.YES)
        t.record(UsageEvent.GAME_STARTED, "dive")
        t.record(UsageEvent.GAME_FINISHED, "dive")
        idle()
        assertEquals(1, api.reports.size)
        assertTrue(t.waiting().isEmpty())
        api.fail = false
        t.flush()
        idle()
        assertEquals(1, api.reports.size, "no second attempt")
    }

    @Test fun aDebugBuildCountsAndSendsNothing() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api, enabled = false)
        t.setConsent(UsageConsent.YES)
        t.record(UsageEvent.GAME_STARTED, "climb")
        t.record(UsageEvent.GAME_FINISHED, "climb")
        idle()
        assertTrue(api.reports.isEmpty())
        assertTrue(t.waiting().isEmpty())
    }

    @Test fun aLargeBacklogGoesOutInReportsOfTheContract() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api)
        t.setConsent(UsageConsent.YES)
        for (i in 1..45) t.record(UsageEvent.WORKOUT_STARTED, "workout-$i")
        idle()
        t.flush()
        idle()
        assertEquals(40, api.reports.single().size)
        assertEquals(5, t.waiting().size, "the rest is for the next occasion")
        for (report in api.reports) assertTrue(UsageReport.json(report).encodeToByteArray().size <= UsageReport.MAX_BYTES)
    }

    @Test fun theReportIsTheOneOfTheContract() {
        val example = File(generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "contracts/usage/examples/report.json") }.first { it.exists() }.path).readText()
        val counts = listOf(
            UsageCount(UsageEvent.WORKOUT_STARTED, "rustig-duur-30", 1), UsageCount(UsageEvent.WORKOUT_FINISHED, "rustig-duur-30", 1),
            UsageCount(UsageEvent.WORKOUT_STARTED, "own", 2), UsageCount(UsageEvent.GAME_STARTED, "bingo", 1),
        )
        val compact = kotlinx.serialization.json.Json.parseToJsonElement(example).toString()
        assertEquals(compact, UsageReport.json(counts))
    }
}
