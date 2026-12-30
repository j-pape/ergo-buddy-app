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
    private var now = 0L

    private fun TestScope.tracker(store: MemoryStore = MemoryStore(), api: FakeApi = FakeApi(), enabled: Boolean = true, platform: String = "android"): UsageTracker {
        api.store = store
        return UsageTracker(store, api, backgroundScope, enabled, platform) { now }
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
            UsageCount(UsageEvent.WORKOUT_STARTED, "own", 2), UsageCount(UsageEvent.GAME_STARTED, "bingo", 1)
        )
        val compact = kotlinx.serialization.json.Json.parseToJsonElement(example).toString()
        assertEquals(compact, UsageReport.json(counts))
    }

    // ---- openings

    private val minute = 60_000L

    @Test fun anOpeningCountsOnlyAfterAYesToTheNewWording() = runTest {
        // a yes from before the wording was kept: workouts and games, no openings
        val store = MemoryStore("""{"consent":"yes","counts":[{"event":"game_started","item":"tug","count":2}]}""")
        val api = FakeApi()
        val t = tracker(store, api)
        idle()
        assertEquals(UsageConsent.YES, t.consent.value)
        assertEquals(0, t.wording.value)
        assertTrue(t.questionDue.value)
        t.foreground()
        idle()
        // the waiting count of the old yes went out at the start; the opening was neither kept nor sent
        assertEquals(listOf(UsageCount(UsageEvent.GAME_STARTED, "tug", 2)), api.reports.single())
        assertTrue(t.waiting().isEmpty())
        t.record(UsageEvent.WORKOUT_STARTED, "own")
        idle()
        assertEquals(listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "own", 1)), t.waiting(), "the old yes still covers workouts and games")
        // the new yes: the opening that is going on counts once
        t.setConsent(UsageConsent.YES)
        idle()
        assertEquals(2, api.reports.size)
        assertEquals(listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "own", 1), UsageCount(UsageEvent.APP_OPENED, "android", 1)), api.reports.last())
        assertFalse(t.questionDue.value)
        assertTrue("\"wording\":2" in store.text.orEmpty())
    }

    @Test fun oldFilesAreReadForYesNoAndNone() = runTest {
        for ((text, consent) in listOf("""{"consent":"yes","counts":[]}""" to UsageConsent.YES, """{"consent":"no","counts":[]}""" to UsageConsent.NO, null to UsageConsent.NOT_ASKED)) {
            val t = tracker(MemoryStore(text), FakeApi())
            idle()
            assertEquals(consent, t.consent.value, "$text")
            assertEquals(0, t.wording.value, "$text")
            assertTrue(t.questionDue.value, "everybody is asked once more: $text")
        }
    }

    @Test fun theQuestionIsAnsweredOnceAndNeverAskedAgain() = runTest {
        val store = MemoryStore("""{"consent":"no","counts":[]}""")
        val t = tracker(store)
        idle()
        assertTrue(t.questionDue.value)
        t.setConsent(UsageConsent.NO)
        idle()
        assertFalse(t.questionDue.value)
        val again = tracker(store)
        idle()
        assertEquals(UsageConsent.NO, again.consent.value)
        assertFalse(again.questionDue.value, "after an answer it is not asked at the next cold start either")
    }

    @Test fun closingTheQuestionWithoutAnAnswerChangesNothingAndItComesBack() = runTest {
        val store = MemoryStore("""{"consent":"yes","counts":[]}""")
        val t = tracker(store)
        idle()
        t.dismissQuestion()
        assertFalse(t.questionDue.value)
        idle()
        // nothing changes but that the closing is counted: the answer is the same
        assertTrue("\"consent\":\"yes\"" in store.text.orEmpty() && "\"closed\":1" in store.text.orEmpty() && "\"wording\":0" in store.text.orEmpty(), store.text)
        val coldStart = tracker(store)
        idle()
        assertTrue(coldStart.questionDue.value)
    }

    @Test fun theQuestionIsAskedAtMostTwiceWhenItIsClosedWithoutAnAnswer() = runTest {
        for (start in listOf("""{"consent":"yes","counts":[]}""", null)) {
            val store = MemoryStore(start)
            val api = FakeApi()
            val first = tracker(store, api)
            idle()
            assertTrue(first.questionDue.value, "first time: $start")
            first.dismissQuestion()
            idle()
            val second = tracker(store, api)
            idle()
            assertTrue(second.questionDue.value, "the next cold start asks again: $start")
            second.dismissQuestion()
            idle()
            val third = tracker(store, api)
            idle()
            assertFalse(third.questionDue.value, "and then never again: $start")
            // unanswered stays unanswered: no openings, the old answer still covers workouts and games
            third.foreground()
            third.record(UsageEvent.WORKOUT_STARTED, "own")
            idle()
            assertEquals(if (start == null) emptyList() else listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "own", 1)), third.waiting())
            // and the switch can still turn it on, which counts the opening that is going on
            third.setConsent(UsageConsent.YES)
            idle()
            assertEquals(UsageConsent.YES, third.consent.value)
            assertTrue(api.reports.last().any { it.event == UsageEvent.APP_OPENED })
        }
    }

    @Test fun noOpeningIsKeptOrSentWithoutAYes() = runTest {
        for (text in listOf(null, """{"consent":"no","wording":2,"counts":[]}""")) {
            val api = FakeApi()
            val store = MemoryStore(text)
            val t = tracker(store, api)
            idle()
            t.foreground()
            idle()
            assertTrue(api.reports.isEmpty())
            assertTrue(t.waiting().isEmpty())
            assertFalse("app_opened" in store.text.orEmpty())
        }
    }

    @Test fun theOpeningOfTheFirstStartCountsOnceAfterTheYes() = runTest {
        val store = MemoryStore()
        val api = FakeApi()
        val t = tracker(store, api, platform = "ios")
        idle()
        t.foreground()
        idle()
        assertTrue(t.waiting().isEmpty())
        t.setConsent(UsageConsent.YES)
        idle()
        assertEquals(listOf(UsageCount(UsageEvent.APP_OPENED, "ios", 1)), api.reports.single())
        assertEquals("""{"v":1,"events":[{"event":"app_opened","item":"ios","count":1}]}""", UsageReport.json(api.reports.single()))
        // switching off and on again in the same opening does not count it twice
        t.setConsent(UsageConsent.NO)
        t.setConsent(UsageConsent.YES)
        idle()
        assertEquals(1, api.reports.size)
    }

    @Test fun openingsFollowTheClockAndCountWithoutAWorkout() = runTest {
        val api = FakeApi()
        val t = tracker(MemoryStore("""{"consent":"yes","wording":2,"counts":[]}"""), api)
        idle()
        t.foreground()
        idle()
        assertEquals(1, api.reports.size, "a cold start; the demo or any use counts as an opening, no workout needed")
        t.background(); now += 29 * minute; t.foreground()
        idle()
        assertEquals(1, api.reports.size, "back within half an hour")
        t.background(); now += 30 * minute; t.foreground()
        idle()
        assertEquals(2, api.reports.size, "after half an hour away")
    }

    @Test fun aDebugBuildCountsNoOpenings() = runTest {
        val api = FakeApi()
        val t = tracker(MemoryStore("""{"consent":"yes","wording":2,"counts":[]}"""), api, enabled = false)
        idle()
        t.foreground()
        idle()
        assertTrue(api.reports.isEmpty())
        assertFalse(t.questionDue.value, "a debug build does not ask either")
    }

    @Test fun theClockOfTheOpeningsHandlesRotationWorkoutsAndProcessesWithoutAScreen() {
        var at = 0L
        val clock = OpeningClock({ at })
        // a process that starts without a screen (a service, Bluetooth) is no opening
        clock.background()
        clock.workoutActive(true)
        clock.workoutActive(false)
        // the first screen is the cold start
        assertTrue(clock.foreground())
        // a rotation: the activity stops and starts again
        clock.background(); at += 400; assertFalse(clock.foreground())
        // a short visit elsewhere
        clock.background(); at += 5 * minute; assertFalse(clock.foreground())
        clock.background(); at += 30 * minute; assertTrue(clock.foreground())
        assertFalse(clock.foreground(), "already in front")
        // a workout that runs while the app is away keeps being the same opening, however long
        clock.workoutActive(true)
        clock.background(); at += 3 * 60 * minute; assertFalse(clock.foreground())
        // the time away starts when the workout is over
        clock.background(); at += 3 * 60 * minute; clock.workoutActive(false); at += 10 * minute; assertFalse(clock.foreground())
        clock.background(); clock.workoutActive(true); at += minute; clock.workoutActive(false); at += 30 * minute; assertTrue(clock.foreground())
    }

    @Test fun theOpeningReportIsTheOneOfTheContract() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "contracts/usage/examples/report-app-opened.json") }.first { it.exists() }
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(file.readText()).toString()
        val events = kotlinx.serialization.json.Json.parseToJsonElement(file.readText()).let { (it as kotlinx.serialization.json.JsonObject)["events"] as kotlinx.serialization.json.JsonArray }
        val counts = events.map { e ->
            val o = e as kotlinx.serialization.json.JsonObject
            UsageCount(UsageEvent.entries.first { it.wire == (o["event"] as kotlinx.serialization.json.JsonPrimitive).content }, (o["item"] as kotlinx.serialization.json.JsonPrimitive).content, (o["count"] as kotlinx.serialization.json.JsonPrimitive).content.toInt())
        }
        assertTrue(counts.any { it.event == UsageEvent.APP_OPENED })
        assertEquals(parsed, UsageReport.json(counts))
    }

    @Test fun aSessionIsCountedOnlyAfterAYesToTheNewWording() = runTest {
        val store = MemoryStore("""{"consent":"yes","counts":[]}""")
        val api = FakeApi()
        val t = tracker(store, api)
        idle()
        t.record(UsageEvent.GAME_STARTED, "bingo")
        t.record(UsageEvent.SESSION_STARTED, "game_group_guest")
        idle()
        assertEquals(listOf(UsageCount(UsageEvent.GAME_STARTED, "bingo", 1)), t.waiting(), "an old yes covers the game, not how it is done")
        t.setConsent(UsageConsent.YES)
        t.record(UsageEvent.SESSION_STARTED, "game_group_guest")
        idle()
        assertTrue(UsageCount(UsageEvent.SESSION_STARTED, "game_group_guest", 1) in t.waiting())
    }

    @Test fun theRolesHaveTheItemsOfTheContract() {
        assertEquals(
            listOf("workout_solo", "workout_group_host", "workout_group_guest"), listOf(UsageRole.SOLO, UsageRole.GROUP_HOST, UsageRole.GROUP_GUEST).map { it.item(workout = true) },
        )
        assertEquals(
            listOf("game_solo", "game_group_host", "game_group_guest"), listOf(UsageRole.SOLO, UsageRole.GROUP_HOST, UsageRole.GROUP_GUEST).map { it.item(workout = false) },
        )
        assertEquals(UsageRole.GROUP_HOST, usageRoleOf(true))
        assertEquals(UsageRole.GROUP_GUEST, usageRoleOf(false))
        assertNull(usageRoleOf(null), "not known: not guessed")
        assertEquals(
            """{"v":1,"events":[{"event":"workout_started","item":"own","count":1},{"event":"session_started","item":"workout_group_host","count":1}]}""",
            UsageReport.json(listOf(UsageCount(UsageEvent.WORKOUT_STARTED, "own", 1), UsageCount(UsageEvent.SESSION_STARTED, "workout_group_host", 1))),
        )
    }

    @Test fun theSplitKeepsEveryReportWithinTheContractWithAllTheEvents() {
        val all = buildList {
            for (e in UsageEvent.entries) for (i in 1..12) add(UsageCount(e, "lang-blok-item-number-$i-with-a-long-name", 50))
        }
        var rest = all
        var reports = 0
        while (rest.isNotEmpty()) {
            val (batch, left) = UsageReport.split(rest)
            assertTrue(batch.isNotEmpty() && batch.size <= UsageReport.MAX_EVENTS && UsageReport.json(batch).encodeToByteArray().size <= UsageReport.MAX_BYTES)
            rest = left
            reports++
        }
        assertTrue(reports >= 2)
    }
}
