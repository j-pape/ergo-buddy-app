package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.AppInsets
import nl.ergobuddy.ui.components.Edges
import nl.ergobuddy.ui.components.RootInsets
import nl.ergobuddy.ui.components.InsetsTracker
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Simulated insets of the reference phone (1200x2670 px, status bar 140 px, 3-button navigation bar 153 px, density 3.25): the bottom bar must draw its
 * background behind the navigation buttons while its items stay above them, and the pages must stay inside the bars (and a camera cutout in landscape).
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class InsetsTest : ViewModelTestBase() {
    private val density = 3.25f // the reference phone: 520 dpi, 1200x2670 px = 369x822 dp
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "phase-2e/insets").apply { mkdirs() }





    /** Simple helper: [left] and [right] stand for the cutout and a side navigation bar, [top] for the status bar, [bottom] for the navigation bar. */
    private fun insets(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0, ime: Int = 0): AppInsets =
        RootInsets(statusBars = Edges(top = top), navigationBars = Edges(bottom = bottom), cutout = Edges(left = left, right = right), ime = Edges(bottom = ime)).toAppInsets()

    private fun scene(w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit): ImageComposeScene =
        ImageComposeScene(w, h, Density(density)) { ErgoTheme(1f) { content() } }

    private fun settle(s: ImageComposeScene): ByteArray {
                val nanos = s.settle()
        return s.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
    }

    @Test
    fun portraitBottomBarItemsSitAboveTheNavigationBarAndItsBackgroundRunsBehindIt() {
        var items = Rect.Zero
        var page = Rect.Zero
        val s = scene(1200, 2670) {
            CompositionLocalProvider(LocalAppInsets provides insets(top = 140, bottom = 153)) {
                NavShell(NavItem.DASHBOARD, {}, onBarBounds = { items = it }) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.boundsInWindow() })
                }
            }
        }
        try {
            val bytes = settle(s)
            File(dir, "portrait-bar.png").writeBytes(bytes)
            assertTrue(items.bottom <= 2670 - 153 + 0.5f, "bar items end at ${items.bottom}, the navigation bar starts at ${2670 - 153}")
            assertTrue(items.height > 100f, "the bar items have height: ${items.height}")
            assertTrue(page.top >= 140f - 0.5f, "page starts at ${page.top}, below the status bar (140)")
            assertEquals(1200f, page.width, 1f)
            // the bar background (white) reaches the last pixel row, the page background (cream) does not
            val image = org.jetbrains.skia.Image.makeFromEncoded(bytes)
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(image)
            fun rgb(x: Int, y: Int) = bmp.getColor(x, y) and 0xFFFFFF
            assertEquals(0xFFFFFF, rgb(20, 2669), "white bar background behind the navigation buttons")
            assertEquals(0xFFF1DE, rgb(20, 2670 - 153 - items.height.toInt() - 90), "cream page background above the bar")
        } finally { s.close() }
    }

    @Test
    fun landscapeContentClearsTheCutoutAndTheNavigationBarOnTheSide() {
        for ((left, right) in listOf(120 to 153, 153 to 120)) {
            var page = Rect.Zero
            val s = scene(2670, 1200) {
                CompositionLocalProvider(LocalAppInsets provides insets(left = left, top = 60, right = right)) {
                    NavShell(NavItem.DASHBOARD, {}) { Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Red).onGloballyPositioned { page = it.boundsInWindow() }) }
                }
            }
            try {
                File(dir, "landscape-$left-$right.png").writeBytes(settle(s))
                assertTrue(page.right <= 2670 - right + 0.5f, "page ends at ${page.right}, the bar on the right starts at ${2670 - right}")
                assertTrue(page.left >= left + 208 * density - 1f, "page starts at ${page.left}: right of the rail, which starts at $left")
                assertTrue(page.top >= 60f, "page below the status bar")
            } finally { s.close() }
        }
    }

    @Test
    fun theKeyboardLiftsThePageAndHidesTheBar() {
        var page = Rect.Zero
        var barSeen = false
        val s = scene(1200, 2670) {
            CompositionLocalProvider(LocalAppInsets provides insets(top = 140, bottom = 153, ime = 1000)) {
                NavShell(NavItem.DASHBOARD, {}, onBarBounds = { barSeen = true }) { Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.boundsInWindow() }) }
            }
        }
        try {
            settle(s)
            assertTrue(page.bottom <= 2670 - 1000 + 0.5f, "page ends above the keyboard: ${page.bottom}")
            assertTrue(!barSeen, "no bottom bar while the keyboard is open")
        } finally { s.close() }
    }

    // ---- the real values of the reference phone, as captured over adb (landscape, 3-button navigation on the right, cutout on the left)

    private val capturedLandscape = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(right = 153), cutout = Edges(left = 140), ime = Edges.NONE)
    private val capturedPortrait = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(bottom = 153), cutout = Edges(top = 140), ime = Edges.NONE)

    private fun px(e: androidx.compose.foundation.layout.WindowInsets) = Edges(e.getLeft(Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr), e.getTop(Density(1f)), e.getRight(Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr), e.getBottom(Density(1f)))

    @Test
    fun theCapturedLandscapeInsetsGiveLandscapeMargins() {
        val ins = capturedLandscape.toAppInsets()
        assertEquals(Edges(left = 140, top = 140, right = 153, bottom = 0), px(ins.safeDrawing))
        assertEquals(Edges(left = 140, right = 153), px(ins.bottomBar))
        assertEquals(Edges(left = 140), px(ins.cutout))
        // and not the portrait ones: top 140, bottom 153, left and right 0
        assertTrue(px(ins.safeDrawing) != px(capturedPortrait.toAppInsets().safeDrawing))
    }

    @Test
    fun aHalfTurnFlipsTheSidesWithoutChangingTheSize() {
        // a 180-degree turn of the landscape window: the same size (no configuration change of size), but the sides swap
        val flipped = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(left = 153), cutout = Edges(right = 140))
        val ins = flipped.toAppInsets()
        assertEquals(Edges(left = 153, top = 140, right = 140, bottom = 0), px(ins.safeDrawing))
        assertEquals(Edges(left = 153, right = 140), px(ins.bottomBar))
    }

    @Test
    fun theKeyboardCountsOnlyAtTheBottomAndHidesNothingElse() {
        val ins = capturedPortrait.copy(ime = Edges(bottom = 1000)).toAppInsets()
        assertEquals(1000, px(ins.safeDrawing).bottom)
        assertEquals(1000, px(ins.ime).bottom)
        assertEquals(153, px(ins.bottomBar).bottom)
        // landscape with the keyboard: the side insets stay
        val land = capturedLandscape.copy(ime = Edges(bottom = 500)).toAppInsets()
        assertEquals(Edges(left = 140, top = 140, right = 153, bottom = 500), px(land.safeDrawing))
    }

    @Test
    fun theWorkoutScreenUsesTheCutoutOnlyWhateverTheBarsDo() {
        // the bars hidden (workout) or shown again (back from the workout): the cutout inset is the same, so nothing on the workout screen moves
        val hidden = capturedLandscape.copy(statusBars = Edges.NONE, navigationBars = Edges.NONE)
        assertEquals(px(capturedLandscape.toAppInsets().cutout), px(hidden.toAppInsets().cutout))
        assertEquals(Edges(left = 140), px(hidden.toAppInsets().cutout))
    }

    @Test
    fun hiddenBarsCountAsZero() {
        val hidden = capturedLandscape.copy(statusBars = Edges.NONE, navigationBars = Edges.NONE).toAppInsets()
        assertEquals(Edges(left = 140), px(hidden.safeDrawing))
    }

    // ---- keeping the used insets equal to the window's: whatever the platform did in between

    @Test
    fun trackerFollowsTheWindowAtEveryMoment() {
        var window: RootInsets? = capturedPortrait
        val log = ArrayList<String>()
        val t = InsetsTracker({ window }, RootInsets.NONE) { reason, i -> log += "$reason ${i.describe(0)}" }
        assertTrue(t.sync("attach"))
        assertEquals(capturedPortrait, t.current)
        assertTrue(!t.sync("frame"), "no change, no work, no log line")
        // rotation: a callback was lost somewhere, but the next moment catches up
        window = capturedLandscape
        assertTrue(t.sync("frame"))
        assertEquals(capturedLandscape, t.current)
        // a half turn (flipped sides, same size)
        window = RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(left = 153), cutout = Edges(right = 140))
        assertTrue(t.sync("focus"))
        assertEquals(window, t.current)
        // the window has no insets for a moment (not attached): keep what we have
        window = null
        assertTrue(!t.sync("frame"))
        assertEquals(RootInsets(statusBars = Edges(top = 140), navigationBars = Edges(left = 153), cutout = Edges(right = 140)), t.current)
        // back from the background after a rotation elsewhere
        window = capturedPortrait
        assertTrue(t.sync("focus"))
        assertEquals(capturedPortrait, t.current)
        assertEquals(4, log.size)
        assertTrue(log.first().startsWith("attach rotation=0 status=[0,140,0,0]"))
    }

    @Test
    fun theLogLineHasAllValues() {
        assertEquals("rotation=1 status=[0,140,0,0] nav=[0,0,153,0] cutout=[140,0,0,0] ime=[0,0,0,0]", capturedLandscape.describe(1))
    }

    @Test
    fun nothingIsCutOffAtTheOwnersSize() {
        // 369x822 dp: the bar items and the page stay inside the window in portrait; the rail and the page in landscape
        var items = Rect.Zero
        val p = scene(1200, 2670) {
            CompositionLocalProvider(LocalAppInsets provides capturedPortrait.toAppInsets()) {
                NavShell(NavItem.DASHBOARD, {}, onBarBounds = { items = it }) { Box(Modifier.fillMaxSize()) }
            }
        }
        try {
            settle(p)
            assertTrue(items.left >= 0f && items.right <= 1200f, "bar items inside the width: ${items.left}..${items.right}")
            assertTrue(items.bottom <= 2670 - 153 + 0.5f, "bar items above the navigation bar: ${items.bottom}")
        } finally { p.close() }
        var page = Rect.Zero
        val l = scene(2670, 1200) {
            CompositionLocalProvider(LocalAppInsets provides capturedLandscape.toAppInsets()) {
                NavShell(NavItem.DASHBOARD, {}) { Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.boundsInWindow() }) }
            }
        }
        try {
            settle(l)
            assertTrue(page.left >= 140 + 208 * density - 1f, "page right of the rail, which starts after the cutout: ${page.left}")
            assertTrue(page.right <= 2670 - 153 + 0.5f, "page left of the navigation bar: ${page.right}")
            assertTrue(page.top >= 140f - 0.5f && page.bottom <= 1200f, "page inside the bars vertically: ${page.top}..${page.bottom}")
        } finally { l.close() }
    }

    // ---- screenshots of real screens with the simulated insets

    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    private fun shots(name: String, profile: UserProfile?, setup: (AppViewModel) -> Unit) {
        for (landscape in listOf(false, true)) {
            val host = TestHost()
            runBlocking { profile?.let { host.data.profile.save(it) } }
            val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            setup(vm)
            val ins = if (landscape) insets(left = 120, top = 60, right = 153) else insets(top = 140, bottom = 153)
            val s = scene(if (landscape) 2670 else 1200, if (landscape) 1200 else 2670) { CompositionLocalProvider(LocalAppInsets provides ins) { AppContent(vm, host) } }
            try {
                File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(settle(s))
            } finally { s.close() }
        }
    }

    @Test
    fun screenshotsWithSimulatedInsets() {
        shots("dashboard", sanne) { it.open(NavItem.DASHBOARD) }
        shots("instellingen-profiel", sanne) { it.openSettings(SettingsPage.PROFILE) }
        shots("onboarding-hartslag", null) { vm ->
            vm.onboardingDraft { ProfileDraft(name = "Sanne", birthYear = "1986", weightKg = "78", maxHr = "185") }
            vm.onboardingNext(); vm.onboardingNext(); vm.onboardingNext()
        }
        shots("wizard", sanne) { it.openWizard() }
    }
}
