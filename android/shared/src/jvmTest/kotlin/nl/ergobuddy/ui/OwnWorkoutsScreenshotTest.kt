package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import nl.ergobuddy.ui.workouts.LibrarySource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Own, shared and favourite workouts on the reference phone, both orientations, to look at. */
class OwnWorkoutsScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "own")
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, ftpW = 200, maxHr = 185, onboardingDone = true)

    private fun host(vararg workouts: CustomWorkoutEntity, favorites: List<String> = emptyList()): TestHost {
        val host = TestHost()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        trackScope(scope)
        val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
        host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, scope)
        runBlocking {
            host.data.profile.save(profile)
            workouts.forEach { host.db.workouts().upsert(it) }
            favorites.forEach { host.data.favorites.set(it, true, 1) }
        }
        return host
    }

    private fun all() = arrayOf(OwnWorkoutFixtures.own(), OwnWorkoutFixtures.shared(), OwnWorkoutFixtures.newer(), OwnWorkoutFixtures.allOut())

    private fun vm(host: TestHost, setup: (AppViewModel) -> Unit): AppViewModel = track(AppViewModel(host.data, AppEnv(host), host.devices)).also { vm ->
        while (vm.profile.value !is ProfileLoad.Loaded) Thread.sleep(20)
        Thread.sleep(150)
        setup(vm)
    }

    private fun shot(name: String, scroll: Int = 0, content: @Composable () -> Unit) {
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(dir, name, landscape, scroll = scroll, content = content)
            assertTrue(File(dir, "$name${if (landscape) "" else "-staand"}.png").length() > 5_000)
        }
    }

    private fun app(name: String, host: TestHost, scroll: Int = 0, setup: (AppViewModel) -> Unit) {
        val vm = vm(host, setup)
        shot(name, scroll) { AppContent(vm, host) }
    }

    @Test fun library() {
        app("bibliotheek", host(*all(), favorites = listOf(OwnWorkoutFixtures.OWN))) { it.open(NavItem.WORKOUTS) }
        app("bibliotheek-eigen", host(*all(), favorites = listOf(OwnWorkoutFixtures.OWN))) { it.open(NavItem.WORKOUTS); it.setLibrarySource(LibrarySource.OWN) }
        app("bibliotheek-eigen-onder", host(*all()), scroll = 3) { it.open(NavItem.WORKOUTS); it.setLibrarySource(LibrarySource.OWN) }
        app("bibliotheek-gedeeld", host(*all())) { it.open(NavItem.WORKOUTS); it.setLibrarySource(LibrarySource.SHARED) }
        app("favorieten-leeg", host()) { it.open(NavItem.WORKOUTS); it.setLibrarySource(LibrarySource.FAVORITES) }
    }

    @Test fun detail() {
        app("detail-eigen", host(*all(), favorites = listOf(OwnWorkoutFixtures.OWN))) { it.openWorkoutDetail(OwnWorkoutFixtures.OWN) }
        app("detail-gedeeld-lang", host(*all())) { it.openWorkoutDetail(OwnWorkoutFixtures.SHARED) }
        app("detail-gedeeld-lang-onder", host(*all()), scroll = 3) { it.openWorkoutDetail(OwnWorkoutFixtures.SHARED) }
        app("veiligheid", host(*all())) { it.openWorkoutDetail(OwnWorkoutFixtures.TEST); it.startWorkout(OwnWorkoutFixtures.TEST) }
        app("koppelen-lang", host(*all())) { it.startWorkout(OwnWorkoutFixtures.SHARED) }
    }

    @Test fun historyWithAnOwnWorkout() {
        val host = host(*all())
        val id = runBlocking {
            host.data.sessions.save(
                SessionRecord(
                    OwnWorkoutFixtures.SHARED, OwnWorkoutFixtures.LONG_NAME, host.now - 3_600_000, 900, 3000, 160, null, 134, 23, 80, 200, false, true, null,
                    listOf(BlockRecord(0, "Een blok met een uitzonderlijk lange naam die nergens past", BlockKind.WARMUP, "2:10–2:20 /500m", 300, 70, 150, null)),
                    List(60) { SamplePoint(it + 1, 150, null, 23, 130) },
                ),
            )
        }
        app("geschiedenis", host) { it.open(NavItem.HISTORY) }
        app("geschiedenis-detail", host) { it.openSession(id) }
        app("dashboard-recent", host) { it.open(NavItem.DASHBOARD) }
    }

    /** The workout screen is landscape only. */
    @Test fun workoutScreenWithLongNames() {
        val host = host(OwnWorkoutFixtures.shared())
        val vm = vm(host) {}
        while (vm.ownWorkouts.value.isEmpty()) Thread.sleep(20)
        val workout = vm.resolveWorkout(OwnWorkoutFixtures.SHARED)!!.workout
        for ((name, block) in listOf("workout-lang" to 0, "workout-lang-herhaling" to 2, "workout-afstand" to 4)) {
            val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
            engine.start(0)
            var state = engine.tick(0)
            var t = 0
            while (state.blockIndex < block || state.blockElapsedMs < 10_000) {
                t++
                state = engine.onSample(WorkoutSample(t * 1000L, 160.0, 23.0, 134.0, distanceM = t * 4.0, strokeCount = t))
            }
            ReferencePhone.shot(dir, name, true) { WorkoutScreen(WorkoutUiState(workout, state, HeartRateZones(185, restHr = 52))) }
        }
    }
}
