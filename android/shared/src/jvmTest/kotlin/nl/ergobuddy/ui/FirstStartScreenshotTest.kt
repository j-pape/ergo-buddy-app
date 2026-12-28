package nl.ergobuddy.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.OnboardingState
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayControl
import nl.ergobuddy.ui.onboarding.ConnectedDevices
import nl.ergobuddy.ui.onboarding.OnboardingActions
import nl.ergobuddy.ui.onboarding.OnboardingScreen
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a first-time user sees: the FTP step, the last screen with and without a connected rower, and the rower labels of the workout screen. */
@OptIn(ExperimentalComposeUiApi::class)
class FirstStartScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "eerste-start").apply { mkdirs() }

    private class Phone(val name: String, val wDp: Int, val hDp: Int, val density: Float)

    private val phones = listOf(Phone("referentie", 369, 822, 3.25f), Phone("klein", 320, 568, 3f))
    private val draft = ProfileDraft(name = "Sanne", birthYear = "1986", sex = Sex.VROUW, weightKg = "78", maxHr = "185", restHr = "52")

    private fun scene(p: Phone, landscape: Boolean, fontScale: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit): UiHarness {
        val w = if (landscape) p.hDp else p.wDp
        val h = if (landscape) p.wDp else p.hDp
        return UiHarness((w * p.density).toInt(), (h * p.density).toInt(), fontScale, p.density) { content() }
    }

    private fun UiHarness.png(name: String) {
        val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        File(dir, "$name.png").writeBytes(bytes)
        assertTrue(bytes.size > 5_000, name)
    }

    private fun onboarding(step: OnboardingStep, d: ProfileDraft, connected: ConnectedDevices = ConnectedDevices()): @androidx.compose.runtime.Composable () -> Unit = {
        OnboardingScreen(OnboardingState(step, d), 2026, OnboardingActions(), connected = connected)
    }

    @Test fun theNameMayStayEmptyAndTheLastPageDoesNotGreetWithoutOne() {
        val blank = draft.copy(name = "")
        for (p in phones) for (landscape in listOf(false, true)) {
            val tag = if (landscape) "liggend" else "staand"
            val about = scene(p, landscape, content = onboarding(OnboardingStep.ABOUT, blank))
            try {
                about.frames()
                about.png("naam-leeg-over-jou-${p.name}-$tag")
                assertNotNull(about.findText("Naam of bijnaam (mag leeg blijven)"))
            } finally { about.close() }
            val done = scene(p, landscape, content = onboarding(OnboardingStep.DONE, blank))
            try {
                done.frames()
                done.png("naam-leeg-klaar-${p.name}-$tag")
                assertNotNull(done.findText("Je bent klaar!"))
                assertNull(done.findText("Je bent klaar, !"))
            } finally { done.close() }
        }
    }

    @Test fun theFtpStepOpensOnNotYetAndTheFieldComesWithKnown() {
        for (p in phones) for (landscape in listOf(false, true)) {
            val tag = if (landscape) "liggend" else "staand"
            val h = scene(p, landscape, content = onboarding(OnboardingStep.POWER, draft))
            try {
                h.frames()
                h.png("ftp-nog-niet-${p.name}-$tag")
                assertNotNull(h.findText("Zonder FTP"))
                assertNotNull(h.findText("Tot je FTP bekend is, rekent de app met een schatting. Je doelen passen daarbij."))
                assertNull(h.findText("Mijn FTP"), "no field for a new user")
            } finally { h.close() }
            val known = scene(p, landscape, content = onboarding(OnboardingStep.POWER, draft.copy(ftpKnown = true)))
            try {
                known.frames()
                known.png("ftp-ik-ken-mijn-ftp-${p.name}-$tag")
            } finally { known.close() }
        }
    }

    @Test fun theLastScreenShowsWhatIsConnected() {
        val cases = mapOf(
            "niets" to ConnectedDevices(),
            "roeier-en-band" to ConnectedDevices("PM5 430012345", "Polar H10"),
            "alleen-roeier" to ConnectedDevices("Roeimachine (FTMS)", null),
        )
        for (p in phones) for (landscape in listOf(false, true)) for ((name, c) in cases) {
            val tag = if (landscape) "liggend" else "staand"
            val h = scene(p, landscape, content = onboarding(OnboardingStep.DONE, draft, c))
            try {
                h.frames()
                h.png("klaar-$name-${p.name}-$tag")
                val shown = listOfNotNull(c.rower, c.strap).joinToString(" · ").ifEmpty { "Nog niet gekoppeld" }
                assertNotNull(h.findText(shown), "the device line says $shown")
                assertNull(h.findText("Demo-roeimachine"), "no demo rower that is not there")
            } finally { h.close() }
        }
    }

    private fun workout(label: ErgLabel): WorkoutUiState {
        val engine = WorkoutEngine(DemoWorkouts.pyramid, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..60) last = engine.onSample(WorkoutSample(t * 1000L, 218.0, 24.0, 150.0, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(DemoWorkouts.pyramid, last, ergLabel = label)
    }

    @Test fun theWorkoutScreenSaysRoeimachineAndHartslagbandOnASmallPhone() {
        for (p in phones) for ((label, name) in mapOf(ErgLabel.FTMS to "Roeimachine", ErgLabel.PM5 to "Concept2 PM5", ErgLabel.DEMO to "Demo-roeimachine")) {
            val h = scene(p, true) { CompositionLocalProvider(LocalPowerDisplay provides PowerDisplayControl(PowerDisplay.SPLIT)) { WorkoutScreen(workout(label)) } }
            try {
                h.frames()
                h.png("workout-${label.name.lowercase()}-${p.name}")
                val row = h.nodes().firstOrNull { n -> h.texts(n).any { it.trim().startsWith(name) } }
                assertNotNull(row, "the label $name")
                assertNotNull(h.nodes().firstOrNull { n -> h.texts(n).any { it.contains("Hartslagband") } }, "Hartslagband in the status row")
                assertNull(h.nodes().firstOrNull { n -> h.texts(n).any { it.contains("Waterrower") || it.contains("Hartband") } })
            } finally { h.close() }
        }
    }

    @Test fun theAboutStepExplainsWhatWeightAndSexAreFor() {
        val text = "Leeftijd helpt bij een schatting van je maximale hartslag. Met je gewicht en geslacht schatten we je FTP, zolang je die nog niet weet."
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.3f)) {
            val tag = (if (landscape) "liggend" else "staand") + if (fontScale > 1f) "-130procent" else ""
            val h = scene(p, landscape, fontScale, onboarding(OnboardingStep.ABOUT, draft))
            try {
                h.frames()
                h.png("over-jou-${p.name}-$tag")
                val node = assertNotNull(h.nodes().firstOrNull { n -> h.texts(n).any { it == text } }, "the explanation is on the page: ${p.name} $tag")
                val widthPx = ((if (landscape) p.hDp else p.wDp) * p.density).toInt()
                assertTrue(node.size.width in 1..widthPx, "${p.name} $tag: the text is ${node.size.width} px wide on a $widthPx px screen")
            } finally { h.close() }
        }
    }
}
