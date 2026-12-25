package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.components.Edges
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.RootInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The whole introduction as a tester does it, on the reference phone: every field is typed into and every button tapped where it is on the screen,
 * with and without the keyboard, upright and on its side, up to the largest font size.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class OnboardingWalkTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L

    private inner class Walk(val landscape: Boolean, val fontScale: Float, val keyboard: Boolean) {
        private val label = "${if (landscape) "landscape" else "portrait"} font $fontScale ${if (keyboard) "with" else "without"} keyboard"
        private val w = if (landscape) ReferencePhone.LONG else ReferencePhone.SHORT
        private val h = if (landscape) ReferencePhone.SHORT else ReferencePhone.LONG
        // the keyboard of a phone this size; upright about a third of the screen, on its side half of it
        private val keys = if (landscape) 620 else 1000
        private val plain = ReferencePhone.insets(landscape)
        // the keyboard is up on the steps with fields only
        private var insets: RootInsets by mutableStateOf(plain)
        private val usable: Int get() = h - maxOf(insets.navigationBars.bottom, insets.ime.bottom)
        private val host = TestHost()
        private var nanos = 0L
        lateinit var vm: AppViewModel
        private lateinit var scene: ImageComposeScene

        fun run() {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            trackScope(scope)
            val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
            host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, scope)
            vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20)
            val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
            trackCloseable(AutoCloseable { owner.viewModelStore.clear() })
            scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
                ErgoTheme(1f) {
                    CompositionLocalProvider(LocalAppInsets provides insets.toAppInsets(), LocalViewModelStoreOwner provides owner) { AppContent(vm, host) }
                }
            }
            try {
                settle()
                tap("Aan de slag")
                at(OnboardingStep.ABOUT)
                tap("Volgende")
                at(OnboardingStep.ABOUT)
                visible("Vul je naam, je geboortejaar en je gewicht in.")
                type("Thomas", "1990")
                tap("Volgende")
                visible("Vul je gewicht in.")
                typeAt(2, "81")
                picture("about")
                tap("Volgende")
                at(OnboardingStep.HEART)
                typeAt(0, "190")
                picture("heart")
                tap("Volgende")
                at(OnboardingStep.POWER)
                // a new user starts on "Nog niet": Klaar works at once; the field comes with "Ik ken mijn FTP"
                reachable("Ik ken mijn FTP")
                tap("Ik ken mijn FTP")
                tap("Klaar")
                visible("Vul je FTP in.")
                typeAt(0, "230")
                node("Sla over — ik weet mijn FTP nog niet", clickable = true)
                picture("power")
                tap("Klaar")
                at(OnboardingStep.DEVICES)
                tap("Volgende")
                at(OnboardingStep.DONE)
                reachable("Doe de FTP-test")
                tap("Naar het hoofdscherm")
                val end = System.currentTimeMillis() + 10_000
                while ((vm.profile.value as? ProfileLoad.Loaded)?.profile?.onboardingDone != true) { check(System.currentTimeMillis() < end) { "$label: not finished" }; settle() }
            } finally { scene.close() }
        }

        private fun settle() { nanos = scene.settle(nanos, steps = 4) }

        private fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return out
        }

        private fun texts(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        private fun whole(n: SemanticsNode) = n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1 && n.size.height > 0 && n.size.width > 0

        /** The node with [text], wholly on the screen and above the keyboard. */
        private fun node(text: String, clickable: Boolean): SemanticsNode {
            val n = nodes().firstOrNull { text in texts(it) } ?: error("$label: no \"$text\" among ${nodes().flatMap(::texts)}")
            check(whole(n) && n.boundsInRoot.bottom <= usable) { "$label: \"$text\" is not wholly visible: ${n.boundsInRoot}, size ${n.size}, usable down to $usable" }
            return n
        }

        private fun visible(text: String) { node(text, clickable = false) }

        private fun tap(text: String) {
            val c = node(text, clickable = true).boundsInRoot.center
            val at = Offset(c.x, c.y)
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.sendPointerEvent(PointerEventType.Release, at)
            settle()
        }

        private fun at(step: OnboardingStep) {
            assertEquals(step, vm.onboarding.value.step, label)
            val typing = step == OnboardingStep.ABOUT || step == OnboardingStep.HEART || step == OnboardingStep.POWER
            insets = if (keyboard && typing) plain.copy(ime = Edges(bottom = keys)) else plain
            settle()
        }

        /** For what is extra on a step: it may be below the fold, but scrolling must bring it up. */
        private fun reachable(text: String) {
            repeat(12) {
                val n = nodes().firstOrNull { text in texts(it) }
                if (n != null && whole(n) && n.boundsInRoot.bottom <= usable) return
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(w * 0.75f, usable * 0.6f), scrollDelta = Offset(0f, 5f))
                // the left pane of a landscape step scrolls on its own
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(w * 0.25f, usable * 0.6f), scrollDelta = Offset(0f, 5f))
                settle()
            }
            node(text, clickable = false)
        }

        private fun fields() = nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }

        /** Types into the field as a user does: focus (which scrolls it into view), then the text; the field must be wholly visible then. */
        private fun typeAt(index: Int, text: String) {
            fields()[index].config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
            settle()
            // Android brings a focused field into view; where this scene does not, a thumb does: up to the top of the pane, then down until it is there
            fun seen() = fields()[index].let { whole(it) && it.boundsInRoot.bottom <= usable }
            var tries = 0
            while (!seen() && tries < 40) {
                val down = tries >= 20
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(w * 0.3f, usable * if (landscape) 0.45f else 0.5f), scrollDelta = Offset(0f, if (down) 1f else -3f))
                settle()
                tries++
            }
            val field = fields()[index]
            check(seen()) { "$label: field $index cannot be seen while typing: ${field.boundsInRoot}, size ${field.size}, usable down to $usable" }
            field.config.getOrNull(SemanticsActions.SetText)!!.action!!.invoke(AnnotatedString(text))
            settle()
        }

        private fun type(vararg values: String) = values.forEachIndexed { i, v -> typeAt(i, v) }

        private fun picture(step: String) {
            if (fontScale != 1.3f || !keyboard) return
            val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "first-install").apply { mkdirs() }
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "toetsenbord-$step${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
        }
    }

    private fun walk(landscape: Boolean, keyboard: Boolean) = listOf(1f, 1.15f, 1.3f).forEach { Walk(landscape, it, keyboard).run() }

    @Test fun portrait() = walk(landscape = false, keyboard = false)
    @Test fun portraitWithKeyboard() = walk(landscape = false, keyboard = true)
    @Test fun landscape() = walk(landscape = true, keyboard = false)
    @Test fun landscapeWithKeyboard() = walk(landscape = true, keyboard = true)
}
