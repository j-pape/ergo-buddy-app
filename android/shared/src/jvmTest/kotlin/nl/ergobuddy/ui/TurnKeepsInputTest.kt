package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.AdaptiveBox
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.theme.ErgoTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Turning the phone between portrait and landscape must not lose what the user typed, picked or has open. Each screen is filled in, turned to landscape and
 * back, and what the user can see of its state (the text of every field, every selected or switched element, the texts of an open dialog) must be the same.
 * Every screen that holds input is walked here; a new one belongs in this list.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class TurnKeepsInputTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L

    private val portrait = IntSize(ReferencePhone.SHORT, ReferencePhone.LONG)
    private val landscape = IntSize(ReferencePhone.LONG, ReferencePhone.SHORT)

    private val sanne = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, ftpTestedAt = 1_794_000_000_000L,
        createdAt = 1, onboardingDone = true,
    )

    /** A screen in a scene that can be turned. */
    private inner class Screen(content: @Composable () -> Unit) {
        private var nanos = 0L
        private var size by mutableStateOf(portrait)
        private var ime by mutableStateOf(0)
        private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        // the scene is as large as the long side in both directions; the screen is a box of the size of the phone, which is "turned" by changing that size
        private val scene: ImageComposeScene = ImageComposeScene(landscape.width, landscape.width, Density(ReferencePhone.DENSITY)) {
            ErgoTheme(1f) {
                CompositionLocalProvider(LocalAppInsets provides ReferencePhone.portraitInsets.copy(ime = nl.ergobuddy.ui.components.Edges(bottom = ime)).toAppInsets(), LocalViewModelStoreOwner provides owner) {
                    with(LocalDensity.current) { Box(Modifier.size(size.width.toDp(), size.height.toDp())) { content() } }
                }
            }
        }

        init {
            trackCloseable(AutoCloseable { scene.close(); owner.viewModelStore.clear() })
            settle()
        }

        fun settle() { nanos = scene.settle(nanos, steps = 4) }

        fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return out
        }

        private fun texts(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        private fun allTexts(n: SemanticsNode): List<String> = texts(n) + n.children.flatMap(::allTexts)
        fun fields() = nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
        fun shows(text: String) = nodes().any { text in texts(it) }

        /** Types [values] into the fields in order; a field that filters the text (a number) keeps what it accepts. */
        fun type(vararg values: String) {
            values.forEachIndexed { i, v ->
                val field = fields().getOrNull(i) ?: return@forEachIndexed // a page may have fewer fields than values given
                field.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
                settle()
                fields()[i].config.getOrNull(SemanticsActions.SetText)!!.action!!.invoke(AnnotatedString(v))
                settle()
            }
        }

        /** The page shows its fields only after an edit button; tap it when there are none yet. */
        fun edit(vararg buttons: String) {
            if (fields().isNotEmpty()) return
            for (b in buttons) if (shows(b)) { tap(b); if (fields().isNotEmpty()) return }
            error("no fields and no edit button among ${nodes().flatMap(::texts)}")
        }

        fun tap(text: String) {
            val n = nodes().firstOrNull { text in texts(it) && it.boundsInRoot.width > 0 } ?: error("no \"$text\" among ${nodes().flatMap(::texts)}")
            val c = n.boundsInRoot.center
            val at = Offset(c.x, c.y)
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.sendPointerEvent(PointerEventType.Release, at)
            settle()
        }

        /** What the user can see of the state: field texts, selected and switched elements. */
        fun state(): List<String> = buildList {
            for (n in nodes()) {
                n.config.getOrNull(SemanticsProperties.EditableText)?.let { add("field: ${it.text}") }
                if (n.config.getOrNull(SemanticsProperties.Selected) == true) add("selected: ${allTexts(n)}")
                n.config.getOrNull(SemanticsProperties.ToggleableState)?.let { add("switch: ${allTexts(n)} = $it") }
            }
        }.sorted()

        /** Turns [times] times without waiting for the screen to settle in between; with [keyboard] the keyboard is up, as while typing. */
        fun turnFast(times: Int, keyboard: Boolean = false) {
            ime = if (keyboard) 1000 else 0
            repeat(times) { i -> size = if (i % 2 == 0) landscape else portrait; scene.render(nanos).close(); nanos += 16_000_000L }
            size = portrait; ime = 0; settle()
        }

        /** Turns to landscape and back; the state and the open dialog [keeps] must be the same each time. */
        fun turnAndCheck(what: String, keeps: List<String> = emptyList()) {
            val before = state()
            assertTrue(before.isNotEmpty() || keeps.isNotEmpty(), "$what: nothing to compare, the screen holds no input")
            for (text in keeps) assertTrue(shows(text), "$what: \"$text\" is not shown before turning")
            size = landscape; settle()
            assertEquals(before, state(), "$what: state lost when turned to landscape")
            for (text in keeps) assertTrue(shows(text), "$what: \"$text\" is gone in landscape")
            size = portrait; settle()
            assertEquals(before, state(), "$what: state lost when turned back to portrait")
            for (text in keeps) assertTrue(shows(text), "$what: \"$text\" is gone in portrait")
        }
    }

    private fun app(profile: UserProfile? = sanne, setup: (AppViewModel, TestHost) -> Unit = { _, _ -> }): Pair<Screen, AppViewModel> {
        val host = TestHost()
        if (profile != null) runBlocking { host.data.profile.save(profile) }
        val vm = track(AppViewModel(host.data, AppEnv(host)))
        runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
        setup(vm, host)
        return Screen { AppContent(vm, host) } to vm
    }

    @Test fun groupEntryKeepsTheCodeAndTheName() {
        val context = GroupContext("Sanne", true, emptyList(), 1_798_000_000_000) { 60 }
        val screen = Screen { AdaptiveBox { l -> GroupPage(GroupUiState(GroupStep.Start), context, GroupActions(), l) } }
        screen.type("abcd 12", "Roeiers")
        screen.turnAndCheck("group entry")
    }

    @Test fun wipeDialogStaysOpen() {
        val (screen, vm) = app { vm, _ -> vm.openSettings(SettingsPage.PRIVACY) }
        screen.settle()
        vm.askWipe(true); screen.settle()
        screen.turnAndCheck("wipe dialog", keeps = listOf("Alle gegevens wissen?"))
    }

    @Test fun planWizardKeepsTheChoices() {
        val (screen, vm) = app { vm, _ -> vm.openWizard() }
        screen.settle()
        screen.tap("Fitter worden")
        screen.tap("Volgende")
        screen.turnAndCheck("plan wizard, second question", keeps = listOf("Stap 2 van 5"))
    }

    @Test fun onboardingKeepsTheFields() {
        val (screen, _) = app(profile = null)
        screen.tap("Aan de slag")
        screen.tap("Volgende") // a first tap on an empty form only shows what is missing
        screen.type("Thomas", "1990", "81")
        screen.turnAndCheck("onboarding, about you")
    }

    @Test fun accountPageKeepsTheCode() {
        val (screen, vm) = app { vm, host ->
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            trackScope(scope)
            val api = nl.ergobuddy.account.HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
            host.account = nl.ergobuddy.account.AccountController(host.data, api, nl.ergobuddy.storage.sync.DeviceInfo("test", "android", "1"), host::nowMs, scope)
            vm.openSettings(SettingsPage.ACCOUNT)
        }
        screen.settle()
        screen.edit("Account koppelen")
        screen.type("jouw@example.nl")
        screen.turnAndCheck("account link")
    }

    @Test fun stopDialogStaysOpen() {
        val (screen, vm) = app { vm, _ -> vm.startWorkout(null) }
        screen.settle()
        screen.tap("Stoppen")
        screen.turnAndCheck("stop dialog", keeps = listOf("Workout stoppen?"))
    }

    /** The same screens turned over and over, and fast: no settling between the turns, and with the keyboard up. */
    @Test fun turningManyTimesKeepsTheGroupEntry() = repeat(20) { round ->
        val context = GroupContext("Sanne", true, emptyList(), 1_798_000_000_000) { 60 }
        val group = Screen { AdaptiveBox { l -> GroupPage(GroupUiState(GroupStep.Start), context, GroupActions(), l) } }
        group.type("code$round", "Roeiers")
        group.turnAndCheck("group entry, round $round")
        group.turnFast(6, keyboard = true)
        group.turnAndCheck("group entry after fast turns, round $round")
    }

    @Test fun turningManyTimesKeepsTheAccountCode() = repeat(20) { round ->
        val (screen, _) = app { vm, host ->
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            trackScope(scope)
            val api = nl.ergobuddy.account.HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
            host.account = nl.ergobuddy.account.AccountController(host.data, api, nl.ergobuddy.storage.sync.DeviceInfo("test", "android", "1"), host::nowMs, scope)
            vm.openSettings(SettingsPage.ACCOUNT)
        }
        screen.settle()
        screen.edit("Account koppelen")
        screen.type("jouw$round@example.nl")
        screen.turnAndCheck("account link, round $round")
        screen.turnFast(6, keyboard = true)
        screen.turnAndCheck("account link after fast turns with keyboard, round $round")
    }

    private fun accountApp(): Pair<Screen, AppViewModel> = app { vm, host ->
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        trackScope(scope)
        val api = nl.ergobuddy.account.HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
        host.account = nl.ergobuddy.account.AccountController(host.data, api, nl.ergobuddy.storage.sync.DeviceInfo("test", "android", "1"), host::nowMs, scope)
        vm.openSettings(SettingsPage.ACCOUNT)
    }

    @Test fun anOldLinkCodeDoesNotComeBackAfterLeavingThePage() {
        val (screen, vm) = accountApp()
        screen.settle(); screen.edit("Account koppelen"); screen.type("oudecode1")
        vm.openSettings(SettingsPage.ZONES); screen.settle()
        vm.openSettings(SettingsPage.ACCOUNT); screen.settle()
        assertEquals(listOf("field: "), screen.state(), "the code comes back after leaving the page")
    }

    @Test fun anOldLinkCodeDoesNotComeBackAfterLeavingTheTabs() {
        val (screen, vm) = accountApp()
        screen.settle(); screen.edit("Account koppelen"); screen.type("oudecode2")
        vm.startWorkout(null); screen.settle()
        vm.open(NavItem.DASHBOARD); screen.settle()
        vm.openSettings(SettingsPage.ACCOUNT); screen.settle()
        assertEquals(listOf("field: "), screen.state(), "the code comes back after a workout")
    }

    @Test fun aUsedLinkCodeIsRemovedWhenTheAccountIsLinked() {
        val held = nl.ergobuddy.ui.components.HeldState()
        held.values[nl.ergobuddy.ui.account.ACCOUNT_CODE_KEY] = "gebruikt"
        var state by mutableStateOf(nl.ergobuddy.account.AccountUiState())
        val screen = Screen {
            CompositionLocalProvider(nl.ergobuddy.ui.components.LocalHeldState provides held) {
                AdaptiveBox { l -> nl.ergobuddy.ui.account.AccountPage(state, nl.ergobuddy.ui.account.AccountActions({}, {}, {}, {}), l, { 0 }, {}) }
            }
        }
        screen.settle()
        assertEquals("gebruikt", held.values[nl.ergobuddy.ui.account.ACCOUNT_CODE_KEY])
        state = state.copy(status = nl.ergobuddy.storage.AccountStatus(state = nl.ergobuddy.storage.AccountStatus.State.LINKED, accountName = "Sanne"))
        screen.settle()
        assertEquals(null, held.values[nl.ergobuddy.ui.account.ACCOUNT_CODE_KEY], "a used code stays in the kept state")
    }
}
