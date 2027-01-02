package nl.ergobuddy.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.storage.sync.DeviceInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.TotalDuration
import nl.ergobuddy.ui.components.formatTotalDuration
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.theme.contrastRatio
import nl.ergobuddy.ui.theme.onZoneColor
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class AppDecisionsTest : ViewModelTestBase() {
    // these tests render many scenes
    override val watchdogMs = 300_000L


    @Test
    fun theZoneTextIsReadableOnEveryZoneColour() {
        for ((i, c) in Palette.zones.withIndex()) {
            val ratio = contrastRatio(onZoneColor(c), c)
            assertTrue(ratio >= 4.5f, "zone ${i + 1}: contrast $ratio")
        }
        assertTrue(contrastRatio(onZoneColor(Palette.neutralArc), Palette.neutralArc) >= 4.5f, "the empty pill")
    }

    @Test
    fun shortTotalsAreShownInMinutes() {
        assertEquals(TotalDuration("0", true), formatTotalDuration(0))
        assertEquals(TotalDuration("1", true), formatTotalDuration(20))
        assertEquals(TotalDuration("12", true), formatTotalDuration(12 * 60 + 10))
        assertEquals(TotalDuration("59", true), formatTotalDuration(59 * 60 + 20))
        assertEquals(TotalDuration("1:00", false), formatTotalDuration(3600))
        assertEquals(TotalDuration("2:05", false), formatTotalDuration(2 * 3600 + 5 * 60))
    }

    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    private fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return out
    }

    @Test
    fun everySettingsPageCanBeReachedInLandscapeAtTheOwnersPhone() {
        // with the account, so that every page is there, also the one that only builds with the account feature have
        val host = TestHost()
        val accountScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        trackScope(accountScope)
        val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
        host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, accountScope)
        runBlocking { host.data.profile.save(sanne) }
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
        vm.openSettings(null)
        val w = ReferencePhone.LONG
        val h = ReferencePhone.SHORT
        val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY)) {
            ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.landscapeInsets.toAppInsets()) { nl.ergobuddy.ui.AppContent(vm, host) } }
        }
        try {
            var nanos = 0L
            fun frames(n: Int = 12) { nanos = scene.settle(nanos, steps = maxOf(3, n / 4), stepMs = 400, pauseMs = 25) }
            frames(30)
            val labels = mapOf(SettingsPage.PROFILE to "Profiel", SettingsPage.ZONES to "Zones", SettingsPage.POWER to "Watt of split", SettingsPage.LANGUAGE to "Taal", SettingsPage.DEVICES to "Apparaten", SettingsPage.ACCOUNT to "Account koppelen", SettingsPage.SHARE to "Deel de app", SettingsPage.PRIVACY to "Privacy", SettingsPage.ABOUT to "Over")
            for (page in SettingsPage.entries) {
                var tries = 0
                while (true) {
                    // the chip row is the topmost node with this text (page titles are lower on the screen)
                    // the semantics tree can be mid-update right after a click or a scroll: look again after a frame
                    val chip = (0..5).firstNotNullOfOrNull {
                        runCatching { nodes(scene).filter { n -> text(n)?.startsWith(labels.getValue(page)) == true && n.boundsInRoot.width > 0f }.minByOrNull { n -> n.boundsInRoot.top } }
                            .getOrElse { _ -> frames(2); null }
                    }
                    if (chip == null) {
                        // a chip that is completely outside the visible row is not in the semantics tree yet: scroll the row (its y is that of the first chip)
                        check(tries++ < 40) { "no chip for $page, also not after scrolling" }
                        val row = (0..5).firstNotNullOf {
                            runCatching { nodes(scene).filter { n -> labels.values.any { l -> text(n)?.startsWith(l) == true } && n.boundsInRoot.width > 0f }.minBy { n -> n.boundsInRoot.top }.boundsInRoot }.getOrElse { _ -> frames(2); null }
                        }
                        val at = Offset(w / 2f, row.center.y)
                        // back when a chip of a later page is in view (the row keeps its place from page to page), else onwards
                        val later = SettingsPage.entries.drop(page.ordinal + 1).mapNotNull { labels[it] }
                        val back = nodes(scene).any { n -> later.any { text(n)?.startsWith(it) == true } && n.boundsInRoot.width > 0f && kotlin.math.abs(n.boundsInRoot.center.y - row.center.y) < 10f }
                        scene.sendPointerEvent(PointerEventType.Move, at)
                        scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(if (back) -10f else 10f, 0f))
                        frames()
                        continue
                    }
                    val b = chip.boundsInRoot
                    if (b.left >= 0 && b.right <= w - 160) {
                        val c = b.center
                        scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y))
                        scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y))
                        scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
                        frames()
                        break
                    }
                    check(tries++ < 4) { "chip $page stays out of reach: bounds $b" }
                    // scroll the chip row sideways with the mouse wheel: towards the end when the chip is cut off on the right, back when it is on the left
                    val at = Offset(w / 2f, b.center.y)
                    val dx = if (b.right > w - 160) 400f else -400f
                    scene.sendPointerEvent(PointerEventType.Move, at)
                    scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(dx, 0f))
                    frames()
                }
                assertEquals(Screen.Tab(NavItem.SETTINGS, page), vm.screen.value, "page $page")
            }
        } finally {
            scene.close()
        }
    }
}
