package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.WorkoutTemplate
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutSummary
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** The library with its two filter rows and the new kinds of blocks, on the reference phone ([ReferencePhone]). */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class LibraryExpansionScreenshotTest {
    private val long = ReferencePhone.LONG
    private val short = ReferencePhone.SHORT
    private val dir = ReferencePhone.dir.apply { mkdirs() }
    private val vms = mutableListOf<AppViewModel>()
    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest fun tearDown() { vms.forEach { it.viewModelScope.cancel() }; vms.clear(); Dispatchers.resetMain() }

    private fun shot(name: String, width: Int, height: Int, scroll: Int = 0, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width, height, Density(ReferencePhone.DENSITY)) { content() }
        try {
            var nanos = 0L
            fun frames(n: Int) { nanos = scene.settle(nanos, steps = n) }
            frames(8)
            repeat(scroll) {
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(width / 2f, height * .7f), scrollDelta = Offset(0f, 3f))
                frames(2)
            }
            frames(2)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 10_000, "$name is empty")
        } finally {
            scene.close()
        }
    }

    private fun app(name: String, scroll: Int = 0, setup: (AppViewModel) -> Unit) {
        for (landscape in listOf(false, true)) {
            val host = TestHost()
            runBlocking { host.data.profile.save(sanne) }
            val vm = AppViewModel(host.data, AppEnv(host), host.devices).also { vms += it }
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            setup(vm)
            shot("$name-${if (landscape) "liggend" else "staand"}", if (landscape) long else short, if (landscape) short else long, scroll) {
                CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { ErgoTheme(1f) { AppContent(vm, host) } }
            }
        }
    }

    @Test
    fun libraryAndFilters() {
        app("bibliotheek") { it.open(NavItem.WORKOUTS) }
        app("bibliotheek-gescrold", scroll = 6) { it.open(NavItem.WORKOUTS) }
        app("bibliotheek-afstand-45") {
            it.open(NavItem.WORKOUTS); it.setWorkoutFilter(WorkoutCategory.AFSTAND); it.setDurationFilter(DurationFilter.FROM_30_TO_45)
        }
        app("bibliotheek-langer-dan-60") { it.open(NavItem.WORKOUTS); it.setDurationFilter(DurationFilter.OVER_60) }
        app("bibliotheek-leeg") {
            it.open(NavItem.WORKOUTS); it.setWorkoutFilter(WorkoutCategory.HERSTEL); it.setDurationFilter(DurationFilter.OVER_60)
        }
        app("detail-ladder-meters") { it.openWorkoutDetail("ladder-250-1000") }
    }

    private fun state(t: WorkoutTemplate, block: Int, secondsInBlock: Int, spm: Double = 26.0, power: Double = 220.0): WorkoutUiState {
        val workout = t.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)))
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 100_000_000, staleMs = 100_000_000))
        var state = engine.start(0)
        var second = 0
        var inBlock = 0
        while (inBlock < secondsInBlock) {
            second++
            state = engine.onSample(WorkoutSample(second * 1000L, power, spm, 158.0, strokeCount = second))
            if (state.blockIndex == block) inBlock++
        }
        return WorkoutUiState(workout, state)
    }

    private fun workoutShot(name: String, ui: WorkoutUiState) = shot(name, long, short) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(true).toAppInsets()) { WorkoutScreen(ui) } }

    private fun WorkoutTemplate.work(n: Int = 0) = blocks.withIndex().filter { it.value.kind != BlockKind.WARMUP && it.value.kind != BlockKind.REST }[n].index

    @Test
    fun workoutScreens() {
        val ladder = WorkoutLibrary.afstandLadder
        workoutShot("training-afstand", state(ladder, ladder.work(3), 135))
        val tenK = WorkoutLibrary.afstand10km
        workoutShot("training-10km", state(tenK, 1, 8, power = 165.0))
        workoutShot("training-afstand-straks-afstand", state(WorkoutLibrary.afstand8x500, 2, 40, power = 90.0))
        val pyramid = WorkoutLibrary.tempopiramide
        workoutShot("training-spm-in-doel", state(pyramid, 3, 70, spm = 22.0, power = 165.0))
        workoutShot("training-spm-te-laag", state(pyramid, 4, 70, spm = 21.0, power = 165.0))
        val hiit = WorkoutLibrary.hiit1515
        workoutShot("training-15-15", state(hiit, 21, 8, spm = 32.0, power = 280.0))
    }

    @Test
    fun summaryOfADistanceWorkout() {
        val ui = state(WorkoutLibrary.tijdrit2000, 3, 60)
        val s = ui.engine
        val summary = WorkoutSummary(ui.workout, true, s.totalElapsedMs, 215.0, 162.0, s.blockResults, distanceM = s.live.distanceM!!.toInt())
        shot("samenvatting-afstand-liggend", long, short) { ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(true).toAppInsets()) { SummaryScreen(summary, onBack = {}) } } }
        shot("samenvatting-afstand-staand", short, long) { ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(false).toAppInsets()) { SummaryScreen(summary, onBack = {}) } } }
    }
}
