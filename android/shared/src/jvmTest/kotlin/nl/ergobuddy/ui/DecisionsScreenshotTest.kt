package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.ramp.RampPhase
import nl.ergobuddy.core.ramp.RampTestRunner
import nl.ergobuddy.core.workout.BlockResult
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.RestTargets
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.history.ResultScreen
import nl.ergobuddy.ui.pairing.PairingScreen
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workout.StopDialog
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutSummary
import nl.ergobuddy.ui.workout.WorkoutUiState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

private class PairDevices(scan: ErgConnState, results: List<ScannedDevice>, conns: Map<String, DeviceConnection>) : DeviceManager by NoDeviceManager() {
    override val scanState: StateFlow<ErgConnState> = MutableStateFlow(scan)
    override val scanResults: StateFlow<List<ScannedDevice>> = MutableStateFlow(results)
    override val connections: StateFlow<Map<String, DeviceConnection>> = MutableStateFlow(conns)
}

/** Screenshots at the reference phone (369x822 dp) of the app decisions: menu, pairing, summary, heart rate pill, rest gauge, ramp button, stop dialog, settings chips. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class DecisionsScreenshotTest : ViewModelTestBase() {
    // these tests render many scenes
    override val watchdogMs = 300_000L


    private val dir get() = ReferencePhone.dir
    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)
    private val rower = ScannedDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, -48)
    private val strap = ScannedDevice("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, -57)

    private fun app(name: String, landscape: Boolean, setup: (AppViewModel) -> Unit) {
        val host = TestHost()
        runBlocking { host.data.profile.save(sanne) }
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        try {
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            setup(vm)
            ReferencePhone.shot(dir, name, landscape) { AppContent(vm, host) }
        } finally { }
    }

    @Test
    fun menuAndSettingsChips() {
        for (landscape in listOf(false, true)) {
            app("menu-dashboard", landscape) { it.open(NavItem.DASHBOARD) }
            app("menu-workouts-games", landscape) { it.open(NavItem.WORKOUTS) }
        }
        app("instellingen-zones", true) { it.openSettings(SettingsPage.ZONES) }
        app("instellingen-zones", false) { it.openSettings(SettingsPage.ZONES) }
        app("instellingen-over", true) { it.openSettings(SettingsPage.ABOUT) }
    }

    private fun pairing(name: String, landscape: Boolean, scan: ErgConnState, results: List<ScannedDevice>, conns: Map<String, DeviceConnection>) {
        val host = TestHost(devices = PairDevices(scan, results, conns))
        ReferencePhone.shot(dir, name, landscape) { PairingScreen(host, "Tempotraining 4×6", 43, {}, {}, {}) }
    }

    @Test
    fun pairingScreens() {
        val connected = mapOf(
            rower.address to DeviceConnection(rower.address, rower.name!!, BleDeviceKind.FTMS_ROWER, ErgConnState.Connected(rower.name!!)),
            strap.address to DeviceConnection(strap.address, strap.name!!, BleDeviceKind.HEART_RATE, ErgConnState.Connected(strap.name!!)),
        )
        for (landscape in listOf(false, true)) {
            pairing("koppelen-zoeken", landscape, ErgConnState.Scanning, listOf(rower), emptyMap())
            pairing("koppelen-verbonden", landscape, ErgConnState.Idle, listOf(rower, strap), connected)
        }
    }

    @Test
    fun summaryAfterCompletedAndStoppedWorkouts() {
        val w = DemoWorkouts.pyramid
        val results = w.blocks.indices.map { BlockResult(it, 60_000, if (it % 2 == 0) 50_000 else 20_000) }
        val done = WorkoutSummary(w, true, 2_040_000, 188.0, 151.0, results, distanceM = 8_466, record = nl.ergobuddy.share.duur())
        val stopped = WorkoutSummary(w, false, 600_000, 140.0, null, results, record = nl.ergobuddy.share.duur().copy(completed = false))
        for (landscape in listOf(false, true)) {
            ReferencePhone.shot(dir, "samenvatting-voltooid", landscape) { SummaryScreen(done, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60) }
            ReferencePhone.shot(dir, "samenvatting-gestopt", landscape) { SummaryScreen(stopped, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60) }
        }
    }

    private fun engineState(workout: nl.ergobuddy.core.workout.Workout, blockIndex: Int, secInBlock: Int, power: Double, hr: Double): WorkoutUiState {
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val target = workout.blocks.take(blockIndex).sumOf { it.durationSec } + secInBlock
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..target) last = engine.onSample(WorkoutSample(t * 1000L, power, 22.0, hr, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(workout, last, HeartRateZones(185, restHr = 52))
    }

    @Test
    fun workoutScreensHeartRatePillAndRest() {
        for (hr in listOf(104.0, 134.0, 158.0, 172.0, 181.0)) {
            val name = "workout-hartslag-${hr.toInt()}"
            ReferencePhone.shot(dir, name, true) { WorkoutScreen(engineState(DemoWorkouts.pyramid, 1, 120, 220.0, hr)) }
        }
        val withRest = RestTargets.apply(DemoWorkouts.pyramid, 200)
        ReferencePhone.shot(dir, "workout-rust-licht-doel", true) { WorkoutScreen(engineState(withRest, 2, 40, 70.0, 128.0)) }
        ReferencePhone.shot(dir, "workout-rust-stilstaan", true) { WorkoutScreen(engineState(withRest, 2, 40, 0.0, 120.0)) }
    }

    @Test
    fun rampButtonAndStopDialogAndDelete() {
        val zones = HeartRateZones(185)
        val runner = RampTestRunner(null, 150, null, zones).also { it.start(0) }
        var sec = 0
        var strokes = 0
        fun packet(p: Double) { sec++; strokes++; runner.onSample(WorkoutSample(sec * 1000L, p, 24.0, 120.0 + p / 6, sec * 4.0, strokes)) }
        while (runner.phase == RampPhase.WARMUP) packet(100.0)
        repeat(60 * 6 + 25) { packet(runner.info.stepTargetW!! + 3.0) }
        val ui = WorkoutUiState(runner.workout, runner.tick(sec * 1000L), zones, ErgLabel.DEMO, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, true, runner.info)
        ReferencePhone.shot(dir, "ramp-knop-onderkant", true) { WorkoutScreen(ui) }
        ReferencePhone.shot(dir, "stoppen-bewaren-weggooien", true) { StopDialog(false, {}, {}, {}, {}) }
        ReferencePhone.shot(dir, "stoppen-bewaren-weggooien", false) { StopDialog(false, {}, {}, {}, {}) }
        ReferencePhone.shot(dir, "stoppen-ramp", true) { StopDialog(true, {}, {}, {}, {}) }
    }

    @Test
    fun historyResultWithDeleteButton() {
        val host = TestHost()
        val w = DemoWorkouts.pyramid
        val rec = SessionRecord(
            "pyramide-4x4", w.name, host.now - 86_400_000L, 2040, 7600, 188, 151, 150, 24, 78, 200, false, true, null,
            emptyList(), emptyList(), source = nl.ergobuddy.core.session.RecordingSource(demo = true),
        )
        val session = StoredSession(1, rec, "00000000-0000-0000-0000-000000000001")
        for (landscape in listOf(false, true)) ReferencePhone.shot(dir, "resultaat-verwijderen", landscape) {
            ResultScreen(session, emptyList(), HeartRateZones(185), "maandag 21 december 2026", null, 200, landscape, {}, {})
        }
    }
}
