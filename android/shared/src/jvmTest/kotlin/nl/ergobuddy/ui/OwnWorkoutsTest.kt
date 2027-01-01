package nl.ergobuddy.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.core.workout.library.resolveContext
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.WorkoutViewModel
import nl.ergobuddy.ui.workouts.LibrarySource
import nl.ergobuddy.ui.workouts.toOwnWorkout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Workouts from the website in the app: library, start, history, changes from outside, favourites and the build switch. */
class OwnWorkoutsTest : ViewModelTestBase() {
    private val profile = nl.ergobuddy.core.profile.UserProfile(
        name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, ftpW = 200, maxHr = 185, onboardingDone = true,
    )

    private fun host(account: Boolean = false): TestHost {
        val host = TestHost()
        if (account) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            trackScope(scope)
            val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
            host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, scope)
        }
        runBlocking { host.data.profile.save(profile) }
        return host
    }

    private fun store(host: TestHost, vararg workouts: nl.ergobuddy.storage.CustomWorkoutEntity) = runBlocking {
        workouts.forEach { host.db.workouts().upsert(it) }
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) { check(System.currentTimeMillis() < end) { "timeout: $what" }; Thread.sleep(20) }
    }

    private fun vm(host: TestHost): AppViewModel = track(AppViewModel(host.data, AppEnv(host), host.devices)).also { vm ->
        await("profile") { vm.profile.value is ProfileLoad.Loaded }
    }

    @Test fun anOwnWorkoutIsResolvedForTheUserAndStartsLikeAnyOther() {
        val host = host()
        store(host, OwnWorkoutFixtures.own())
        val vm = vm(host)
        await("stored") { vm.ownWorkouts.value.isNotEmpty() }
        val resolved = assertNotNull(vm.resolveWorkout(OwnWorkoutFixtures.OWN))
        assertEquals("Mijn 5×3 intervallen", resolved.workout.name)
        assertEquals(listOf("Warming-up", "Interval 1", "Rust", "Interval 2"), resolved.workout.blocks.take(4).map { it.name })
        assertEquals(nl.ergobuddy.core.workout.Target.Power(180, 200), resolved.workout.blocks[1].target)
        vm.startWorkout(OwnWorkoutFixtures.OWN)
        assertEquals(Screen.Pair(OwnWorkoutFixtures.OWN), vm.screen.value)
        vm.startWithDemo(OwnWorkoutFixtures.OWN)
        assertIs<Screen.Workout>(vm.screen.value)
    }

    /** A running workout keeps what it started with; the library follows the website. */
    @Test fun changesFromTheWebsiteReachTheLibraryButNotARunningWorkout() {
        val host = host()
        store(host, OwnWorkoutFixtures.own())
        val vm = vm(host)
        await("stored") { vm.ownWorkouts.value.isNotEmpty() }
        val running = assertNotNull(vm.workoutOfRun(1, OwnWorkoutFixtures.OWN))
        store(host, OwnWorkoutFixtures.own("Aangepast"))
        await("updated") { vm.ownWorkouts.value.single().name == "Aangepast" }
        assertEquals(running, vm.workoutOfRun(1, OwnWorkoutFixtures.OWN))
        assertEquals("Aangepast", vm.resolveWorkout(OwnWorkoutFixtures.OWN)?.workout?.name)
        runBlocking { host.data.workouts.remove(OwnWorkoutFixtures.OWN) }
        await("removed") { vm.ownWorkouts.value.isEmpty() }
        assertEquals(running, vm.workoutOfRun(1, OwnWorkoutFixtures.OWN))
        assertNull(vm.resolveWorkout(OwnWorkoutFixtures.OWN), "a removed workout is never replaced by the demo")
        assertNull(vm.workoutOfRun(2, OwnWorkoutFixtures.OWN))
    }

    @Test fun aSessionKeepsTheNameAndDataOfAWorkoutThatIsGone() = runVmTest {
        val host = host()
        store(host, OwnWorkoutFixtures.own())
        // as the app resolves it; no view model here, its flows do not run in virtual time
        val stored = host.data.workouts.all().single().toOwnWorkout()
        val context = profile.resolveContext(2026)
        val r = nl.ergobuddy.ui.app.ResolvedWorkout(stored.template(context.ftp.value)!!.resolve(context), stored.id, context.ftp)
        val rowing = track(
            WorkoutViewModel(
                r.workout, SilentSpeaker, { scope -> DemoErgometerSource(scope, timeScale = 20.0).let { WorkoutSources(it, null, it) } },
                sessionSink = host.data.sessions, sessionInfo = SessionInfo(r.workoutId, r.ftp),
            ),
        )
        try {
            advanceTimeBy(5_000)
            host.data.workouts.remove(OwnWorkoutFixtures.OWN)
            rowing.confirmStop()
            advanceTimeBy(1_000)
            // the save reads the recent comparisons first (on the database's thread) and goes on on the test dispatcher: it has to be driven
            await("saved") { runCurrent(); runBlocking { host.data.sessions.all() }.isNotEmpty() }
            val session = host.data.sessions.all().single().record
            assertEquals("Mijn 5×3 intervallen", session.workoutName)
            assertEquals(OwnWorkoutFixtures.OWN, session.workoutId)
            assertTrue(session.blocks.isNotEmpty())
        } finally { }
    }

    @Test fun anAllOutBlockAsksForTheSafetyConfirmation() {
        val host = host()
        store(host, OwnWorkoutFixtures.allOut())
        val vm = vm(host)
        await("stored") { vm.ownWorkouts.value.isNotEmpty() }
        vm.startWorkout(OwnWorkoutFixtures.TEST)
        assertEquals(OwnWorkoutFixtures.TEST, vm.safety.value)
    }

    @Test fun theFiltersExcludeEachOther() {
        val vm = vm(host())
        vm.setLibrarySource(LibrarySource.OWN)
        vm.setWorkoutFilter(WorkoutCategory.DUUR)
        assertNull(vm.librarySource.value)
        vm.setLibrarySource(LibrarySource.FAVORITES)
        assertNull(vm.workoutFilter.value)
        vm.resetWorkoutFilters()
        assertNull(vm.librarySource.value)
    }

    @Test fun favouritesAreKept() {
        val host = host(account = true)
        val vm = vm(host)
        vm.toggleFavorite("duur-45")
        await("set") { "duur-45" in vm.favorites.value }
        vm.toggleFavorite("duur-45")
        await("cleared") { vm.favorites.value.isEmpty() }
    }

    private fun library(host: TestHost, source: LibrarySource? = null): UiHarness {
        val vm = vm(host)
        vm.open(NavItem.WORKOUTS)
        source?.let(vm::setLibrarySource)
        return UiHarness { AppContent(vm, host) }.also { it.frames(40) }
    }

    private fun UiHarness.described(text: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text) == true }

    /** Stars are there with and without the account; "Eigen" and "Gedeeld" only once there is such a workout. */
    @Test fun favouritesWorkWithoutTheAccountAndOwnWorkoutsShowOnceThereAreAny() {
        for (account in listOf(false, true)) {
            val empty = library(host(account))
            assertNotNull(empty.findText("Favorieten"))
            assertTrue(empty.described("Favoriet maken"))
            assertNull(empty.findText("Eigen"))
            assertNull(empty.findText("Gedeeld"))
            empty.close()
            val host = host(account)
            store(host, OwnWorkoutFixtures.own())
            val h = library(host)
            assertNotNull(h.findText("Eigen"))
            assertNotNull(h.findText("Mijn 5×3 intervallen"))
            assertNull(h.findText("Gedeeld"))
            h.close()
        }
    }

    @Test fun aWorkoutFromANewerWebsiteIsKeptAndAsksForAnUpdate() {
        val host = host()
        store(host, OwnWorkoutFixtures.newer())
        val h = library(host, LibrarySource.OWN)
        assertNotNull(h.findText("Met hellingen"))
        assertNotNull(h.findText("Werk de app bij"))
        h.close()
    }

    @Test fun aWorkoutRemovedWhileConnectingGoesBackToTheLibrary() {
        val host = host()
        store(host, OwnWorkoutFixtures.own())
        val vm = vm(host)
        await("stored") { vm.ownWorkouts.value.isNotEmpty() }
        vm.startWorkout(OwnWorkoutFixtures.OWN)
        val h = UiHarness { AppContent(vm, host) }
        h.frames(30)
        runBlocking { host.data.workouts.remove(OwnWorkoutFixtures.OWN) }
        await("removed") { vm.ownWorkouts.value.isEmpty() }
        h.frames(30)
        assertEquals(Screen.Tab(NavItem.WORKOUTS), vm.screen.value)
        h.close()
    }
}
