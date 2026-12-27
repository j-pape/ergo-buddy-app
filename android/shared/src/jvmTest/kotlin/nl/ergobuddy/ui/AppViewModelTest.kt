package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.backTarget
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.onboarding.ProfileDraft
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest : ViewModelTestBase() {




    private val draft = ProfileDraft(name = " Sanne ", birthYear = "1986", sex = Sex.VROUW, weightKg = "78", restHr = "52")

    private fun newVm(host: TestHost = TestHost()) = track(AppViewModel(host.data, AppEnv(host))).also { vm ->
        runBlocking { withTimeout(5_000) { while (vm.profile.value == ProfileLoad.Loading) kotlinx.coroutines.delay(10) } }
    }

    private fun <T> awaitValue(timeoutMs: Long = 5_000, get: () -> T?): T = runBlocking {
        withTimeout(timeoutMs) { var v = get(); while (v == null) { kotlinx.coroutines.delay(10); v = get() }; v }
    }

    @Test
    fun startsInOnboardingWithoutProfile() {
        val vm = newVm()
        assertEquals(ProfileLoad.None, vm.profile.value)
        assertEquals(OnboardingStep.WELCOME, vm.onboarding.value.step)
        assertEquals(2026, vm.currentYear)
    }

    @Test
    fun invalidAboutStepStaysAndShowsErrors() {
        val vm = newVm()
        vm.onboardingNext()
        assertEquals(OnboardingStep.ABOUT, vm.onboarding.value.step)
        vm.onboardingNext()
        assertEquals(OnboardingStep.ABOUT, vm.onboarding.value.step)
        assertTrue(vm.onboarding.value.showErrors)
        vm.onboardingDraft { draft }
        vm.onboardingNext()
        assertEquals(OnboardingStep.HEART, vm.onboarding.value.step)
        assertFalse(vm.onboarding.value.showErrors)
    }

    @Test
    fun heartStepAcceptsBlankButRejectsNonsense() {
        val vm = newVm()
        vm.onboardingDraft { draft }
        repeat(2) { vm.onboardingNext() }
        vm.onboardingDraft { it.copy(maxHr = "400") }
        vm.onboardingNext()
        assertEquals(OnboardingStep.HEART, vm.onboarding.value.step)
        vm.onboardingDraft { it.copy(maxHr = "", restHr = "40") }
        vm.onboardingNext()
        assertEquals(OnboardingStep.POWER, vm.onboarding.value.step)
    }

    @Test
    fun skippingFtpSavesNoFtpAndAdvances() {
        val vm = newVm()
        vm.onboardingDraft { draft.copy(ftpKnown = true) }
        repeat(3) { vm.onboardingNext() }
        assertEquals(OnboardingStep.POWER, vm.onboarding.value.step)
        vm.onboardingNext() // FTP known but empty: refuses
        assertEquals(OnboardingStep.POWER, vm.onboarding.value.step)
        vm.onboardingDraft { it.copy(ftpKnown = false) } // "Nog niet"
        vm.onboardingNext()
        assertEquals(OnboardingStep.DEVICES, vm.onboarding.value.step)
        var done = false
        vm.finishOnboarding { done = true }
        val p = (awaitValue { vm.profile.value as? ProfileLoad.Loaded }).profile
        assertTrue(done)
        assertEquals("Sanne", p.name)
        assertEquals(1986, p.birthYear)
        assertNull(p.ftpW)
        assertTrue(p.onboardingDone)
        assertEquals(52, p.restHr)
        assertNull(p.maxHr, "no typed maximum: the estimate 220 - age is used and not stored")
    }

    @Test
    fun aNewUserStartsOnNotYetAndDoneWorksAtOnce() {
        val vm = newVm()
        assertEquals(false, vm.onboarding.value.draft.ftpKnown)
        vm.onboardingDraft { draft }
        repeat(4) { vm.onboardingNext() }
        assertEquals(OnboardingStep.DEVICES, vm.onboarding.value.step)
        vm.finishOnboarding {}
        assertNull(awaitValue { (vm.profile.value as? ProfileLoad.Loaded)?.profile }.ftpW)
    }

    @Test
    fun theChoiceIsKeptWhenGoingBackAndForth() {
        val vm = newVm()
        vm.onboardingDraft { draft.copy(ftpKnown = true, ftp = "230") }
        repeat(3) { vm.onboardingNext() }
        vm.onboardingBack()
        vm.onboardingNext()
        assertEquals(true, vm.onboarding.value.draft.ftpKnown)
        assertEquals("230", vm.onboarding.value.draft.ftp)
    }

    @Test
    fun typedFtpIsStored() {
        val vm = newVm()
        vm.onboardingDraft { draft.copy(ftpKnown = true, ftp = "200", maxHr = "185") }
        repeat(4) { vm.onboardingNext() }
        assertEquals(OnboardingStep.DEVICES, vm.onboarding.value.step)
        vm.finishOnboarding {}
        val p = awaitValue { (vm.profile.value as? ProfileLoad.Loaded)?.profile }
        assertEquals(200, p.ftpW)
        assertEquals(185, p.maxHr)
    }

    @Test
    fun updateProfileAndResolveWorkoutUseTheProfile() {
        val vm = newVm()
        vm.onboardingDraft { draft.copy(ftpKnown = true, ftp = "200") }
        repeat(4) { vm.onboardingNext() }
        vm.finishOnboarding {}
        awaitValue { vm.profile.value as? ProfileLoad.Loaded }
        val r = vm.resolveWorkout("drempel-3x8")!!
        assertEquals("drempel-3x8", r.workoutId)
        assertEquals(200, r.ftp.value)
        assertEquals(Target.Power(190, 205), r.workout.blocks.first { it.name == "Drempel 1" }.target)
        vm.updateProfile { it.copy(ftpW = 250) }
        awaitValue { (vm.profile.value as? ProfileLoad.Loaded)?.takeIf { it.profile.ftpW == 250 } }
        assertEquals(Target.Power(240, 255), vm.resolveWorkout("drempel-3x8")!!.workout.blocks.first { it.name == "Drempel 1" }.target)
    }

    @Test
    fun withoutFtpTheEstimateIsUsedAndFlagged() {
        val vm = newVm()
        vm.onboardingDraft { draft }
        repeat(3) { vm.onboardingNext() }
        vm.onboardingNext()
        vm.finishOnboarding {}
        awaitValue { vm.profile.value as? ProfileLoad.Loaded }
        val r = vm.resolveWorkout(FtpTest.TWENTY_MIN_ID)!!
        assertTrue(r.ftp.estimated)
        assertEquals(125, r.ftp.value) // woman, 78 kg
        assertEquals("FTP-test 20 min", r.workout.name)
        assertEquals("FTP-test (ramp)", vm.resolveWorkout(FtpTest.WORKOUT_ID)!!.workout.name)
    }

    @Test
    fun unknownWorkoutIdFallsBackToTheDemo() {
        val vm = newVm()
        assertEquals(WorkoutLibrary.pyramide4x4.id, vm.resolveWorkout(null)!!.workoutId)
    }

    @Test
    fun theWorkoutsTabRemembersItsSideAndStartGroupComesBackToWhereItWasPressed() {
        val vm = newVm()
        assertEquals(nl.ergobuddy.ui.app.WorkoutsSide.WORKOUTS, vm.workoutsSide.value)
        vm.setWorkoutsSide(nl.ergobuddy.ui.app.WorkoutsSide.GAMES)
        // a game page and back: the same side
        vm.openRace()
        assertEquals(Screen.Tab(NavItem.WORKOUTS), backTarget(vm.screen.value, true))
        vm.open(NavItem.WORKOUTS)
        assertEquals(nl.ergobuddy.ui.app.WorkoutsSide.GAMES, vm.workoutsSide.value)
        // "Start groep" on a workout: the group page with that workout, and Back returns to its detail
        val detail = Screen.Tab(NavItem.WORKOUTS, null, "duur-45")
        vm.openGroupMake("duur-45", detail)
        assertEquals(Screen.GroupMake("duur-45", detail), vm.screen.value)
        assertEquals(detail, backTarget(vm.screen.value, false))
        // and on a game page it returns to that page; "Code invullen" has no choice and returns to the Workouts tab
        vm.openGroupMake("race-2000", Screen.Race)
        assertEquals(Screen.Race, backTarget(vm.screen.value, false))
        vm.openGroup()
        assertEquals(Screen.Tab(NavItem.WORKOUTS), backTarget(vm.screen.value, false))
    }

    @Test
    fun navigation() {
        val vm = newVm()
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value)
        vm.openSettings(SettingsPage.ZONES)
        assertEquals(Screen.Tab(NavItem.SETTINGS, SettingsPage.ZONES), vm.screen.value)
        vm.open(NavItem.WORKOUTS)
        assertEquals(Screen.Tab(NavItem.WORKOUTS), vm.screen.value)
        assertEquals(5, NavItem.entries.size, "Games is a filter under Workouts, not a menu item")
        vm.startWorkout("duur-45")
        assertEquals(Screen.Pair("duur-45"), vm.screen.value, "no rower is connected: the pairing screen comes first")
        assertEquals(Screen.Tab(NavItem.WORKOUTS, null, "duur-45"), backTarget(vm.screen.value, true))
        vm.startWithDemo("duur-45")
        assertEquals(true, (vm.screen.value as Screen.Workout).demo)
        vm.startPaired("duur-45")
        assertEquals(false, (vm.screen.value as Screen.Workout).demo)
        vm.startWorkout(null)
        assertEquals(true, (vm.screen.value as Screen.Workout).demo, "the demo workout rows on the demo ergometer without pairing")
        vm.leaveWorkout()
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value)
    }

    @Test
    fun exportContainsProfileAndIsWrittenThroughTheHost() {
        val host = TestHost()
        val vm = newVm(host)
        vm.onboardingDraft { draft.copy(ftpKnown = true, ftp = "200") }
        repeat(4) { vm.onboardingNext() }
        vm.finishOnboarding {}
        awaitValue { vm.profile.value as? ProfileLoad.Loaded }
        vm.exportData(host)
        val (name, json) = awaitValue { host.exported }
        assertEquals("ergo-buddy-2026-12-21.json", name)
        assertTrue("\"name\": \"Sanne\"" in json && "\"ftpW\": 200" in json && "\"sessions\": []" in json, json)
    }

    @Test
    fun wipeRemovesEverythingAndReturnsToOnboarding() {
        val host = TestHost()
        val vm = newVm(host)
        vm.onboardingDraft { draft.copy(ftpKnown = true, ftp = "200") }
        repeat(4) { vm.onboardingNext() }
        vm.finishOnboarding {}
        awaitValue { vm.profile.value as? ProfileLoad.Loaded }
        vm.openSettings(SettingsPage.PRIVACY)
        vm.askWipe(true)
        vm.wipeAll(exportFirst = true, host = host)
        awaitValue { vm.profile.value.takeIf { it == ProfileLoad.None } }
        assertNotNull(host.exported, "the export is made before the wipe")
        assertNull(runBlocking { host.data.profile.get() })
        assertEquals(OnboardingStep.WELCOME, vm.onboarding.value.step)
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value)
        assertFalse(vm.wipeAsked.value)
        assertTrue(runBlocking { host.data.sessions.all() }.isEmpty())
    }

    @Test
    fun savingTheFtpFromATestUpdatesTheProfileAndTheTestDate() {
        val host = TestHost()
        val vm = newVm(host)
        vm.onboardingDraft { draft }
        repeat(3) { vm.onboardingNext() }
        vm.onboardingNext()
        vm.finishOnboarding {}
        awaitValue { vm.profile.value as? ProfileLoad.Loaded }
        vm.saveFtpFromTest(212)
        val p = awaitValue { (vm.profile.value as? ProfileLoad.Loaded)?.profile?.takeIf { it.ftpW == 212 } }
        assertEquals(host.now, p.ftpTestedAt)
        assertFalse(vm.resolveWorkout("drempel-3x8")!!.ftp.estimated)
    }

    @Test
    fun wizardAndFilterState() {
        val vm = newVm()
        vm.openWizard()
        assertEquals(Screen.Wizard(), vm.screen.value)
        vm.leaveWizard(changing = false)
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value)
        vm.open(NavItem.SCHEMA)
        assertEquals(Screen.Tab(NavItem.SCHEMA), vm.screen.value, "the Schema tab shows the plan")
        vm.setWorkoutFilter(nl.ergobuddy.core.workout.library.WorkoutCategory.SPRINT)
        assertEquals(nl.ergobuddy.core.workout.library.WorkoutCategory.SPRINT, vm.workoutFilter.value)
        vm.openWorkoutDetail("duur-45")
        assertEquals(Screen.Tab(NavItem.WORKOUTS, null, "duur-45"), vm.screen.value)
        vm.openSession(7)
        assertEquals(Screen.Tab(NavItem.HISTORY, null, "7"), vm.screen.value)
    }

    @Test
    fun againStoresTheFinishedGameFirstAndTheNextGameIsMadeFromTheListThatHoldsIt() {
        val host = TestHost()
        val vm = newVm(host)
        val attempt = nl.ergobuddy.core.slingshot.SlingshotAttempt(
            List(5) { nl.ergobuddy.core.slingshot.RoundScore(it + 1, 3000, 14, false) }, List(5) { List(30) { s -> 100 * (s + 1) } }, demo = false,
        )
        val record = nl.ergobuddy.core.slingshot.SlingshotRecorder().build(attempt, 1_000_000L, 480, nl.ergobuddy.core.session.RecordingSource(demo = false))!!
        var storedId = -1L
        vm.againSlingshot(demo = false) { host.data.sessions.save(record).also { storedId = it } }
        val next = awaitValue { vm.screen.value as? nl.ergobuddy.ui.app.Screen.SlingshotRun }
        // the screen of the next game carries the list of stored games with THIS game in it, and the history of the next game is made from that list
        val settled = assertNotNull(next.settled)
        assertTrue(settled.list.any { it.id == storedId }, "the game that was just stored is in the list the next game is made from")
        val history = nl.ergobuddy.ui.app.slingshotHistoryOf(settled.list)
        assertNotNull(history.previous, "the next game compares with the game that was just stored")
        assertEquals(15_000, history.best?.total)
        assertEquals(false, next.demo)
        // a second press while it is busy starts nothing twice
        val run = next.run
        vm.againSlingshot(demo = false) { null }
        awaitValue { (vm.screen.value as? nl.ergobuddy.ui.app.Screen.SlingshotRun)?.takeIf { it.run != run } }
    }
}
