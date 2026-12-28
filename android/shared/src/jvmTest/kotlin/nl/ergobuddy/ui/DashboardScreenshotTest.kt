package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.present.formatRange
import nl.ergobuddy.core.present.unit
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Screenshots of dashboard, workouts, history, result and wizard (phase 2c), landscape and portrait, to compare with the designs. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class DashboardScreenshotTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2c").apply { mkdirs() }





    private val sanne = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, ftpTestedAt = 1_794_000_000_000L,
        createdAt = 1, onboardingDone = true,
    )

    private val day = 86_400_000L
    private val now = TestHost().now

    private data class Seed(val id: String, val daysAgo: Int, val hour: Int, val watts: Int, val hr: Int, val pct: List<Int>)

    private fun record(seed: Seed): SessionRecord {
        val t = WorkoutLibrary.byId(seed.id)!!
        val w = t.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)))
        var cum = 0
        val blocks = w.blocks.mapIndexed { i, b ->
            BlockRecord(
                i, b.name, b.kind, b.target?.let { "${formatRange(it)} ${it.metric.unit().label}" } ?: "", b.durationSec,
                if (b.target == null) null else seed.pct[i % seed.pct.size], seed.watts, seed.hr,
            )
        }
        val samples = ArrayList<SamplePoint>()
        var sec = 0
        for (b in w.blocks) {
            val target = (b.target as? nl.ergobuddy.core.workout.Target.Power)?.let { (it.minW + it.maxW) / 2 } ?: if (b.kind == BlockKind.REST) 90 else seed.watts
            repeat(b.durationSec) {
                sec++
                val p = target + (sin(sec / 4.0) * 7).toInt() + (sin(sec / 1.7) * 3).toInt()
                val hr = 70 + (sec * 90 / w.totalDurationSec) + (target / 8) - 10 + (sin(sec / 30.0) * 3).toInt()
                samples += SamplePoint(sec, p, hr, 22 + (target / 60), 500 * 0 + 120)
            }
        }
        val start = now - seed.daysAgo * day + (seed.hour - 9) * 3_600_000L
        return SessionRecord(
            seed.id, t.name, start, w.totalDurationSec, w.totalDurationSec * 4, seed.watts, seed.hr, 116, 24, seed.pct.average().toInt(), 200, false, true,
            if (seed.id == "ftp-test-20") 200 else null, blocks, samples,
        )
    }

    private val seeds = listOf(
        Seed("pyramide-4x4", 1, 10, 186, 152, listOf(88, 74, 81, 60, 70, 55, 90)),
        Seed("tempotraining-4x6", 4, 18, 176, 158, listOf(80, 76, 71, 84)),
        Seed("duurtraining-3x10", 6, 7, 158, 142, listOf(90, 88, 92)),
        Seed("herstelroeien-20", 8, 17, 112, 118, listOf(95)),
        Seed("sprint-8x30", 10, 19, 171, 149, listOf(60, 70, 66)),
    )

    private fun shot(name: String, landscape: Boolean, host: TestHost, vm: AppViewModel) {
        val (w, h) = if (landscape) 2400 to 1080 else 1080 to 2400
        val scene = ImageComposeScene(w, h, Density(2f)) { ErgoTheme(1f) { AppContent(vm, host) } }
        try {
            val nanos = scene.settle()
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "$name rendered ${bytes.size} bytes")
        } finally {
            scene.close()
        }
        ReferencePhone.shot(ReferencePhone.dir, name, landscape) { AppContent(vm, host) }
    }

    private fun both(name: String, profile: UserProfile = sanne, sessions: Boolean = true, setup: (AppViewModel, List<Long>) -> Unit) {
        for (landscape in listOf(true, false)) {
            val host = TestHost()
            val ids = runBlocking {
                host.data.profile.save(profile)
                if (sessions) seeds.reversed().map { host.data.sessions.save(record(it)) } else emptyList()
            }
            val vm = track(AppViewModel(host.data, AppEnv(host)))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            runBlocking { while (sessions && vm.sessions.value.size < seeds.size) Thread.sleep(20) }
            setup(vm, ids)
            shot(name, landscape, host, vm)
        }
    }

    @Test fun dashboardAndWorkouts() {
        both("07-dashboard") { vm, _ -> vm.open(NavItem.DASHBOARD) }
        both("07c-dashboard-zonder-naam", sanne.copy(name = "")) { vm, _ -> vm.open(NavItem.DASHBOARD) }
        both("07b-dashboard-leeg", sessions = false) { vm, _ -> vm.open(NavItem.DASHBOARD) }
        both("09-workouts-bladeren") { vm, _ -> vm.open(NavItem.WORKOUTS) }
        both("09b-workouts-geschat", sanne.copy(ftpW = null, ftpTestedAt = null)) { vm, _ -> vm.open(NavItem.WORKOUTS) }
        both("10-workout-detail") { vm, _ -> vm.openWorkoutDetail("pyramide-4x4") }
        both("10b-workout-detail-ftp-test", sanne.copy(ftpW = null, ftpTestedAt = null)) { vm, _ -> vm.openWorkoutDetail("ftp-test-20") }
    }

    @Test fun historyAndWizard() {
        both("11-geschiedenis") { vm, _ -> vm.open(NavItem.HISTORY) }
        both("11b-geschiedenis-leeg", sessions = false) { vm, _ -> vm.open(NavItem.HISTORY) }
        both("12-workout-resultaat") { vm, ids -> vm.openSession(ids.last()) }
        both("13-schema-wizard-doel") { vm, _ -> vm.openWizard() }
    }
}
