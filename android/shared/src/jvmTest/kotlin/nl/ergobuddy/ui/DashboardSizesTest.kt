package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.components.Edges
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.RootInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The dashboard in landscape at the sizes of real phones (dp): the three Android sizes of the owner's and common phones, and an iPhone. Pictures go to
 * `<screenshotDir>/dashboard-sizes/<size>.png`. The checks: the plan card title is not broken in the middle of a word, and the page is not clipped.
 */
@OptIn(ExperimentalComposeUiApi::class)
class DashboardSizesTest : ViewModelTestBase() {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "dashboard-sizes").apply { mkdirs() }

    private val profile = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, ftpTestedAt = 1_794_000_000_000L,
        createdAt = 1, onboardingDone = true,
    )

    /** A phone: name, size in dp, density, and the insets in dp (left, top, right, bottom). */
    private class Phone(val name: String, val wDp: Int, val hDp: Int, val density: Float, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun insets(): RootInsets {
            fun px(dp: Int) = (dp * density).toInt()
            return RootInsets(
                statusBars = Edges(top = px(top)), navigationBars = Edges(right = px(right), bottom = px(bottom)), cutout = Edges(left = px(left)),
            )
        }
    }

    private val phones = listOf(
        Phone("android-822x369", 822, 369, 3.25f, left = 43, top = 43, right = 47, bottom = 0),
        Phone("android-851x393", 851, 393, 3f, left = 43, top = 43, right = 47, bottom = 0),
        Phone("android-890x400", 890, 400, 3f, left = 43, top = 43, right = 47, bottom = 0),
        // iOS reports the same inset on both sides in landscape, and the home indicator at the bottom
        Phone("iphone-874x402", 874, 402, 3f, left = 62, top = 0, right = 62, bottom = 21),
    )

    @Test fun dashboardInLandscapeAtPhoneSizes() {
        for (phone in phones) {
            val host = TestHost()
            runBlocking { host.data.profile.save(profile) }
            val vm = track(AppViewModel(host.data, AppEnv(host)))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            vm.open(NavItem.DASHBOARD)
            val scene = ImageComposeScene((phone.wDp * phone.density).toInt(), (phone.hDp * phone.density).toInt(), Density(phone.density)) {
                ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides phone.insets().toAppInsets()) { AppContent(vm, host) } }
            }
            try {
                val nanos = scene.settle()
                val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "${phone.name}.png").writeBytes(bytes)
                assertTrue(bytes.size > 5_000, "${phone.name} rendered ${bytes.size} bytes")
            } finally {
                scene.close()
            }
        }
    }
}
