package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayControl
import nl.ergobuddy.ui.settings.ProfilePage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Watt or split: one remembered setting, display only. The gauge, the profile and the settings change the same one. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class WattOrSplitTest : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    // ---- the profile: the FTP typed or kept as a split

    private fun profilePage(display: PowerDisplay, onSave: ((UserProfile) -> UserProfile) -> Unit): UiHarness = UiHarness {
        CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(display)) {
            ProfilePage(profile, 2026, landscape = false, onSave = onSave, onFtpTest = {}, onBack = {})
        }
    }

    private fun typeInto(h: UiHarness, text: String) {
        val field = assertNotNull(h.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null }, "the dialog has an input field")
        h.click(field)
        h.type(text)
    }

    @Test
    fun theFtpIsShownAsASplitWithTheWattsBesideIt() {
        val h = profilePage(PowerDisplay.SPLIT) { }
        try {
            h.frames(40)
            assertNotNull(h.findText(Pace.splitSec(200.0)!!.let { nl.ergobuddy.core.present.formatClock(it) }), "the split of the FTP")
            assertNotNull(h.findText("200 W"), "the watts stay in view")
        } finally { h.close() }
    }

    @Test
    fun openingAndSavingTheFtpAsASplitWithoutEditingDoesNotChangeTheStoredWatts() {
        var saved: UserProfile? = null
        var calls = 0
        val h = profilePage(PowerDisplay.SPLIT) { change -> calls++; saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText(nl.ergobuddy.core.present.formatClock(Pace.splitSec(200.0)!!))))
            h.click(assertNotNull(h.findText("Opslaan")))
            // either nothing is saved, or the very same watts: the rounded split on show never replaces them
            assertEquals(200, (saved ?: profile).ftpW)
            assertEquals(0, calls, "an unchanged text saves nothing")
        } finally { h.close() }
    }

    @Test
    fun anFtpTypedAsASplitIsStoredAsWatts() {
        var saved: UserProfile? = null
        val h = profilePage(PowerDisplay.SPLIT) { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText(nl.ergobuddy.core.present.formatClock(Pace.splitSec(200.0)!!))))
            typeInto(h, "2:05")
            h.click(assertNotNull(h.findText("Opslaan")))
            assertEquals(Pace.watts(125.0), saved?.ftpW)
        } finally { h.close() }
    }

    @Test
    fun aSplitOutsideTheLimitsCannotBeSaved() {
        var saved: UserProfile? = null
        val h = profilePage(PowerDisplay.SPLIT) { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText(nl.ergobuddy.core.present.formatClock(Pace.splitSec(200.0)!!))))
            typeInto(h, "0:30")
            h.findText("Opslaan")?.let { h.click(it) }
            assertNull(saved)
        } finally { h.close() }
    }

    // ---- the gauge: a double tap on the big number, and an action for TalkBack

    private fun powerState(): WorkoutUiState {
        val workout = DemoWorkouts.pyramid
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        engine.start(0)
        var last = engine.tick(0)
        val until = workout.blocks.take(1).sumOf { it.durationSec } + 152
        for (t in 1..until) last = engine.onSample(WorkoutSample(t * 1000L, 218.0, 25.0, 164.0, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(workout, last)
    }

    private class Gauge(ui: WorkoutUiState, display: PowerDisplay) {
        var shown = display
        val switched = ArrayList<PowerDisplay>()
        val scene = ImageComposeScene(2400, 1080, Density(2.625f)) {
            ErgoTheme(1f) {
                CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(shown) { switched += it }) { WorkoutScreen(ui) }
            }
        }
        var nanos = 0L
        fun settle() { nanos = scene.settle(nanos, steps = 3, stepMs = 300, pauseMs = 10) }
        fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return out
        }
        fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        fun tap(c: Offset, at: Long) {
            scene.sendPointerEvent(PointerEventType.Move, c, timeMillis = at)
            scene.sendPointerEvent(PointerEventType.Press, c, timeMillis = at)
            scene.sendPointerEvent(PointerEventType.Release, c, timeMillis = at + 40)
        }
    }

    private fun gauge(display: PowerDisplay, body: (Gauge) -> Unit) {
        val g = Gauge(powerState(), display)
        try { g.settle(); body(g) } finally { g.scene.close() }
    }

    @Test
    fun theGaugeShowsTheSplitAsTheBigNumberAndTheWattsInTheTile() = gauge(PowerDisplay.SPLIT) { g ->
        val texts = g.nodes().mapNotNull(g::text)
        val split = nl.ergobuddy.core.present.formatSplit(Pace.splitFromWatts(218.0)!!)
        assertTrue(texts.any { it.startsWith(split) && "/500m" in it }, "the big number is the split: $texts")
        assertTrue(texts.any { it.startsWith("218") && it.trim().endsWith("W") && !it.contains("/500m") }, "the watts are in the tile: $texts")
    }

    @Test
    fun theGaugeShowsWattsAsTheBigNumberByDefault() = gauge(PowerDisplay.WATT) { g ->
        val texts = g.nodes().mapNotNull(g::text)
        assertTrue(texts.any { it.startsWith("218") && it.contains("W") }, "the big number is watts: $texts")
    }

    @Test
    fun aTapAnywhereOnTheGaugeSwitchesAndANervousSecondTapDoesNot() = gauge(PowerDisplay.WATT) { g ->
        // somewhere on the card that is not the number: next to the arc
        val number = g.nodes().first { n -> g.text(n)?.startsWith("218") == true && g.text(n)!!.contains("W") }
        val c = Offset(number.boundsInRoot.center.x - 300f, number.boundsInRoot.center.y - 150f)
        g.tap(c, 1_000)
        g.settle()
        assertEquals(listOf(PowerDisplay.SPLIT), g.switched, "one tap switches")
        g.tap(c, 1_120)
        g.settle()
        assertEquals(listOf(PowerDisplay.SPLIT), g.switched, "a second tap within half a second is ignored")
        Thread.sleep(600)
        g.tap(c, 3_000)
        g.settle()
        assertEquals(listOf(PowerDisplay.SPLIT, PowerDisplay.SPLIT), g.switched, "after the pause a tap switches again (the test's setting is not updated by the click)")
    }

    @Test
    fun aTapOutsideTheGaugeCardDoesNothing() = gauge(PowerDisplay.WATT) { g ->
        // on the thermometer, right of the card
        val thermometer = g.nodes().first { n -> g.text(n) == "Zone 4" }
        g.tap(thermometer.boundsInRoot.center, 1_000)
        g.settle()
        assertTrue(g.switched.isEmpty())
    }

    @Test
    fun talkBackGetsAnActionWithItsOwnName() = gauge(PowerDisplay.WATT) { g ->
        val node = g.nodes().first { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Wissel tussen watt en split" }
        node.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
        assertEquals(listOf(PowerDisplay.SPLIT), g.switched)
    }

    // ---- the setting itself

    @Test
    fun theSettingIsRememberedOnTheDeviceAndWipedWithAllData() {
        val host = TestHost()
        runBlocking { host.data.profile.save(profile) }
        val vm = track(AppViewModel(host.data, AppEnv(host)))
        runBlocking { withTimeout(5_000) { while (vm.profile.value == ProfileLoad.Loading) kotlinx.coroutines.delay(10) } }
        assertEquals(PowerDisplay.SPLIT, vm.powerDisplay.value, "split until the rower chooses, also for an existing user without a stored choice")
        vm.setPowerDisplay(PowerDisplay.WATT)
        assertEquals(PowerDisplay.WATT, vm.powerDisplay.value, "at once")
        runBlocking { withTimeout(5_000) { while (host.data.powerDisplayMarker() != "WATT") kotlinx.coroutines.delay(10) } }
        val again = track(AppViewModel(host.data, AppEnv(host)))
        assertEquals(PowerDisplay.WATT, again.powerDisplay.value, "the next start reads it back")
        vm.wipeAll(exportFirst = false, host = host)
        // the wipe is over when the profile is gone
        runBlocking { withTimeout(10_000) { while (vm.profile.value != ProfileLoad.None) kotlinx.coroutines.delay(10) } }
        runBlocking { withTimeout(10_000) { while (vm.powerDisplay.value != PowerDisplay.SPLIT) kotlinx.coroutines.delay(10) } }
        assertNull(host.data.powerDisplayMarker(), "the marker is gone")
        assertEquals(PowerDisplay.SPLIT, vm.powerDisplay.value, "all data wiped: back to split")
        assertFalse(runBlocking { host.data.exportJson(1, "x") }.contains("WATT"), "a device setting is not part of the export")
    }
}
