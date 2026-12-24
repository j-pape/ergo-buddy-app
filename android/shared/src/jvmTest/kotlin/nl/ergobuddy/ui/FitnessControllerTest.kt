package nl.ergobuddy.ui

import nl.ergobuddy.core.profile.FtpTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.fitness.FitnessComparison
import nl.ergobuddy.core.fitness.FitnessVerdict
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.fitness.FitnessController
import nl.ergobuddy.ui.fitness.FitnessUiState
import nl.ergobuddy.ui.fitness.NotCounted
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FitnessControllerTest : ViewModelTestBase() {
    private fun host() = TestHost().also { runBlocking { it.data.profile.save(fitnessProfile) } }

    private fun controller(host: TestHost): FitnessController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        trackScope(scope)
        return FitnessController(host.data, scope, host::nowMs, host::utcOffsetMinutes)
    }

    private fun FitnessController.await(condition: (FitnessUiState) -> Boolean): FitnessUiState = runBlocking {
        repeat(500) {
            val s = state.value
            if (s.loaded && condition(s)) return@runBlocking s
            Thread.sleep(20)
        }
        error("state never reached: ${state.value}")
    }

    private fun measurements(host: TestHost) = runBlocking { host.data.fitness.all() }

    @Test
    fun theSessionsAlreadyOnThePhoneAreMeasuredOnceAndNeverADemo() {
        val host = host()
        host.row(12.0, source = null)
        host.row(8.0, workMin = 37, name = "Lange duur", source = null)
        val demo = host.row(5.0, source = RecordingSource(demo = true, machineKind = "DEMO_WATERROWER", heartRateSource = RecordingSource.STRAP))
        host.row(3.0, source = null)
        val state = controller(host).await { measurements(host).size == 3 && it.trend?.points?.size == 3 }
        assertTrue(measurements(host).none { it.sessionId == demo })
        val data = state.comparison as FitnessComparison.NotEnoughData
        assertEquals(8, data.stillNeeded)
        assertNull(state.suggestion)

        // a second start derives nothing again
        runBlocking { host.data.fitness.clear() }
        controller(host).await { true }
        assertEquals(0, measurements(host).size)
    }

    @Test
    fun anOldMarkerMakesEverySessionBeMeasuredOnceMore() {
        val host = host()
        host.row(12.0, source = null)
        host.row(8.0, source = null)
        controller(host).await { measurements(host).size == 2 }
        // the marker of before version 2 had no version: sessions judged then, maybe before their samples were stored, are judged again
        val old = host.data.fitnessMarker()!!.substringBeforeLast(':')
        runBlocking { host.data.fitness.clear() }
        host.data.setFitnessMarker(old)
        controller(host).await { measurements(host).size == 2 }
        assertTrue(host.data.fitnessMarker()!!.endsWith(":2"))
        // and with the new marker nothing is derived again
        runBlocking { host.data.fitness.clear() }
        controller(host).await { true }
        assertEquals(0, measurements(host).size)
    }

    @Test
    fun aNewSessionIsMeasuredWhenItIsSavedAndASkippedOneSaysWhy() {
        val host = host()
        val controller = controller(host)
        controller.await { true }
        host.row(1.0)
        controller.await { it.trend?.points?.size == 1 }
        assertNull(controller.state.value.notCounted)
        host.row(0.02, heart = 118)
        assertEquals(NotCounted.HEART_RATE_LOW, controller.await { it.notCounted != null }.notCounted)
        assertEquals(1, measurements(host).size)
    }

    @Test
    fun aClearChangeSuggestsATestAndNeverChangesTheFtp() {
        val host = host()
        host.history(laterHeart = 130)
        val controller = controller(host)
        val state = controller.await { it.suggestion != null }
        assertEquals(FitnessVerdict.BETTER, state.suggestion)
        assertNotNull(state.justRowed)
        assertEquals(200, runBlocking { host.data.profile.get()?.ftpW })

        controller.notNow()
        controller.await { it.suggestion == null }
        runBlocking {
            while (host.data.testAdvice.get()?.quietUntilMs == null) Thread.sleep(20)
            assertEquals(host.now + 61 * DAY_MS, host.data.testAdvice.get()?.quietUntilMs)
        }
        assertEquals(200, runBlocking { host.data.profile.get()?.ftpW })
    }

    @Test
    fun aPlannedTestLastsUntilATestHasAResult() {
        val host = host()
        host.history(laterHeart = 130)
        val controller = controller(host)
        controller.await { it.suggestion != null }
        controller.planTest()
        assertNull(controller.await { it.testPlanned }.suggestion)

        // a stopped test without a result changes nothing
        host.row(0.02, workoutId = "ramp-test", name = "Ramp-test")
        controller.await { true }
        assertTrue(controller.state.value.testPlanned)

        host.row(0.01, workoutId = "ramp-test", name = "Ramp-test", ftpCandidate = 210)
        val after = controller.await { !it.testPlanned }
        assertNull(after.suggestion)
        assertTrue(after.restarted)
        assertEquals(210, after.lastTest?.ftpW)
        assertEquals(0, (after.comparison as FitnessComparison.NotEnoughData).collected)
    }

    @Test
    fun aTestPlannedByTheUserKeepsItsChoiceAndRemovingItStartsNoQuietMonths() {
        val host = host()
        val controller = controller(host)
        controller.await { true }
        controller.planOwnTest(FtpTest.TWENTY_MIN_ID)
        assertTrue(controller.justPlanned.value)
        assertEquals(FtpTest.TWENTY_MIN_ID, controller.await { it.testPlanned }.plannedTest)
        // still the same test after a restart of the app
        assertEquals(FtpTest.TWENTY_MIN_ID, controller(host).await { it.testPlanned }.plannedTest)

        controller.cancelTest()
        controller.await { !it.testPlanned }
        assertFalse(controller.justPlanned.value)
        assertNull(runBlocking { host.data.testAdvice.get()?.quietUntilMs })
    }

    @Test
    fun removingASuggestedTestStartsTheQuietMonths() {
        val host = host()
        host.history(laterHeart = 130)
        val controller = controller(host)
        controller.await { it.suggestion != null }
        controller.planTest()
        assertEquals(FtpTest.RAMP_ID, controller.await { it.testPlanned }.plannedTest)
        controller.cancelTest()
        controller.await { !it.testPlanned }
        assertEquals(host.now + 61 * DAY_MS, runBlocking { host.data.testAdvice.get()?.quietUntilMs })
    }

    @Test
    fun aTypedInFtpStartsANewBaselineAndAnotherMaximumHeartRateMeasuresAgain() {
        val host = host()
        host.row(3.0)
        val controller = controller(host)
        controller.await { it.trend?.points?.size == 1 }
        assertFalse(controller.state.value.restarted)
        runBlocking { host.data.profile.save(fitnessProfile.copy(ftpW = 215)) }
        controller.await { it.restarted }
        // 70 % of 210 is above the 140 bpm of the block: it no longer counts
        runBlocking { host.data.profile.save(fitnessProfile.copy(ftpW = 215, maxHr = 210)) }
        controller.await { it.trend?.points?.isEmpty() == true }
        assertEquals(0, measurements(host).size)
    }
}
