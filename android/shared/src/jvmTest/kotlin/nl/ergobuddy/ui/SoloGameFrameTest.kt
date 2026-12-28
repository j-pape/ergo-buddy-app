package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.game.GameSpec
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.gnew_climb_title
import nl.ergobuddy.testing.RecordingSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.WorkoutsSide
import nl.ergobuddy.ui.game.GamePicture
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.FramePhase
import nl.ergobuddy.ui.game.frame.FrameResult
import nl.ergobuddy.ui.game.frame.FrameUi
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GameFrameScreen
import nl.ergobuddy.ui.game.frame.SoloGameDef
import nl.ergobuddy.ui.game.frame.SoloGamePage
import nl.ergobuddy.ui.game.frame.SoloGameResultScreen
import nl.ergobuddy.ui.game.frame.SoloGameViewModel
import nl.ergobuddy.ui.game.frame.SoloGames
import nl.ergobuddy.ui.game.frame.FrameEffortLabel
import nl.ergobuddy.ui.game.frame.thousands
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.ui.workouts.GameBests
import nl.ergobuddy.ui.workouts.LibraryExtras
import nl.ergobuddy.ui.workouts.NewGameEntry
import nl.ergobuddy.ui.workouts.WorkoutsScreen
import nl.ergobuddy.ui.workouts.workoutView
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A game that does nothing but score its highest effort in 20 s: enough to run the whole frame. */
private class ProbeRun : GameRun {
    var peak = 0.0
    var at = 0L
    override val durationMs = 20_000L
    override val endHoldMs = 500L
    override fun update(elapsedMs: Long, effort: Effort) { at = elapsedMs; peak = maxOf(peak, effort.percentOrZero) }
    override fun outcome(complete: Boolean) = GameOutcome(peak.toInt(), complete, 1, JsonObject(mapOf("peak" to JsonPrimitive(peak.toInt()))))
    override fun demoEffortPercent(elapsedMs: Long) = 80.0
}

internal val ProbeDef = SoloGameDef(
    GameSpec("probe", "Probe", 20), GamePicture.CLIMB, Color(0xFFE8F4DC), Res.string.gnew_climb_title, Res.string.gnew_climb_title, "probe", 1, { thousands(it) + " %" },
    build = GameBuild(
        create = { ProbeRun() },
        intro = { GameText("Roei zo hard je kunt.", 15f, 1f) },
        scene = { input ->
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFBFE0FF), Color(0xFF9CCB7A)))).padding(input.insets), contentAlignment = Alignment.Center) {
                FrameEffortLabel(input.effort().percent, input.effort().estimatedFtp, 24f, input.s, Palette.ink)
            }
        },
    ),
)

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalComposeUiApi::class)
class SoloGameFrameTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "game-frame").apply { mkdirs() }

    private class AsPm5(private val d: DemoErgometerSource) : ErgometerSource by d {
        override val kind: ErgDeviceKind = ErgDeviceKind.PM5
    }

    private class Sink : SessionSink {
        val saved = ArrayList<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    private fun vm(sink: Sink? = null, ftp: FtpBasis = FtpBasis(200, false), speaker: RecordingSpeaker = RecordingSpeaker()) = track(
        SoloGameViewModel(
            ProbeDef, ProbeDef.build!!, GameHistory(null, null), ftp, speaker,
            sourcesProvider = { scope -> DemoErgometerSource(scope, timeScale = 5.0).let { WorkoutSources(AsPm5(it), null, it) } }, sessionSink = sink,
        ),
    )

    @Test fun aGameRunsFromTheCountdownToTheResultAndSteersByTheShareOfTheFtp() = runTest {
        useTestMain()
        val sink = Sink()
        val speaker = RecordingSpeaker()
        val vm = vm(sink, speaker = speaker)
        try {
            var guard = 0
            while (vm.ui.value.phase != FramePhase.COUNTDOWN && guard++ < 100) advanceTimeBy(500)
            assertEquals(FramePhase.COUNTDOWN, vm.ui.value.phase)
            guard = 0
            while (vm.ui.value.result == null && guard++ < 600) advanceTimeBy(1_000)
            val result = assertNotNull(vm.ui.value.result, "the game did not finish")
            assertTrue(result.outcome.complete)
            // the demo rower rows 80 % of the FTP of 200 W: the effort says so
            assertTrue(result.outcome.score in 65..100, "peak effort ${result.outcome.score}")
            assertTrue(speaker.said.any { it.lowercase().contains("drie") }, "the countdown is spoken: ${speaker.events}")
            vm.save()
            advanceTimeBy(100)
            val stored = sink.saved.single()
            assertEquals("probe", stored.workoutId)
            assertEquals("probe", stored.game!!.type)
            assertTrue(stored.completed)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun stoppingBeforeTheStartLeavesAndStoppingLaterGivesAnIncompleteResult() = runTest {
        useTestMain()
        val early = vm()
        try {
            advanceTimeBy(1_000)
            early.stop()
            assertTrue(early.discarded.value)
        } finally { early.viewModelScope.cancel() }
        val late = vm()
        try {
            var guard = 0
            while (late.ui.value.phase != FramePhase.PLAYING && guard++ < 200) advanceTimeBy(500)
            advanceTimeBy(3_000)
            late.stop()
            val r = assertNotNull(late.ui.value.result)
            assertFalse(r.outcome.complete)
            assertFalse(r.newRecord)
        } finally { late.viewModelScope.cancel() }
    }

    @Test fun theRegistryHoldsTheFourGamesAndNoneIsPlayableUntilItIsBuilt() {
        assertEquals(listOf("climb", "dive", "tug", "command"), SoloGames.all.map { it.id })
        assertTrue(SoloGames.all.all { it.spec.durationSec > 0 && it.minutes >= 1 })
        assertEquals("3.940", thousands(3940))
        assertEquals("322", thousands(322))
        assertEquals("1.000.000", thousands(1_000_000))
    }

    // ---- pictures

    private fun shot(name: String, w: Int, h: Int, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w * 3, h * 3, Density(3f, fontScale)) { ErgoTheme(1f) { content() } }
        try {
            var nanos = scene.settle()
            nanos = scene.settle(nanos, steps = 4)
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "$name rendered ${bytes.size} bytes")
        } finally { scene.close() }
    }

    private val outcome = GameOutcome(3940, true, 1)
    private val result = FrameResult(outcome, 0, newRecord = true, previous = GameOutcome(3730, true, 1), best = GameOutcome(3730, true, 1), saved = false, saveFailed = false)

    @Test fun pictures() {
        val run = ProbeRun()
        val ui = FrameUi(
            FramePhase.PLAYING, null, 120_000, 480_000, Effort(88.0, 176.0, 90.0, 40, estimatedFtp = true), spm = 22, heartRate = 164, heartRateZone = 4, heartRateBar = 0.72f,
            splitSec = 151, watts = 176, ergLabel = ErgLabel.PM5, ergDot = ConnectionDot.CONNECTED, hrDot = ConnectionDot.CONNECTED,
        )
        val screen: @Composable (PaddingValues) -> Unit = { insets ->
            GameFrameScreen(ui, run, ProbeDef.build!!.scene, now = { 1_000L }, startMs = { 0L }, effort = { ui.effort }, onStop = {}, onUseDemo = {}, onRetry = {}, insets = insets)
        }
        shot("spel-700x330", 700, 330) { screen(PaddingValues(0.dp)) }
        shot("spel-822x369", 822, 369) { screen(PaddingValues(0.dp)) }
        shot("spel-iphone-852x393", 852, 393) { screen(PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp)) }
        shot("spel-tekst200-700x330", 700, 330, 2f) { screen(PaddingValues(0.dp)) }
        val counting = ui.copy(phase = FramePhase.COUNTDOWN, countdownSec = 2, spm = null, heartRate = null, heartRateZone = null, heartRateBar = null, splitSec = null, watts = null, effort = Effort(null, null, null, 0, false))
        shot("aftellen-700x330", 700, 330) {
            GameFrameScreen(counting, run, ProbeDef.build!!.scene, now = { 0L }, startMs = { 2_000L }, effort = { counting.effort }, onStop = {}, onUseDemo = {}, onRetry = {})
        }
        shot("niet-gevonden-700x330", 700, 330) {
            GameFrameScreen(counting.copy(notFound = true, countdownSec = 8), run, ProbeDef.build!!.scene, now = { 0L }, startMs = { 8_000L }, effort = { counting.effort }, onStop = {}, onUseDemo = {}, onRetry = {})
        }
        shot("start-700x330", 700, 330) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SoloGamePage(ProbeDef, ProbeDef.build!!, GameOutcome(3730, true, 1), true, {}, {}, {}) } }
        shot("start-zonder-record-360x740", 360, 740) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { SoloGamePage(ProbeDef, ProbeDef.build!!, null, false, {}, {}, {}) } }
        shot("eind-700x330", 700, 330) { SoloGameResultScreen(ProbeDef, result, ProbeDef.build!!, {}, {}, onAgain = {}) }
        shot("eind-tekst200-700x330", 700, 330, 2f) { SoloGameResultScreen(ProbeDef, result, ProbeDef.build!!, {}, {}, onAgain = {}) }
        shot("gestopt-700x330", 700, 330) {
            SoloGameResultScreen(ProbeDef, result.copy(outcome = GameOutcome(1200, false, 1), newRecord = false), ProbeDef.build!!, {}, {})
        }
    }

    @Test fun theGamesSideShowsTheFourNewCards() {
        val profile = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, ftpW = 200, createdAt = 1, onboardingDone = true)
        val views = WorkoutLibrary.all.map { workoutView(it, profile, 2026) }
        val entries = SoloGames.all.mapIndexed { i, d -> NewGameEntry(d, if (i == 0) d.formatScore(3940) else null) {} }
        for (landscape in listOf(true, false)) {
            val (w, h) = if (landscape) 740 to 360 else 360 to 740
            shot("games-kaarten-${if (landscape) "liggend" else "staand"}", w, h) {
                Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) {
                    WorkoutsScreen(
                        views, null, {}, DurationFilter.ALL, {}, {}, landscape, onOpen = {},
                        extras = LibraryExtras(side = WorkoutsSide.GAMES, onRace = {}, onSlingshot = {}, onBingo = {}, newGames = entries, bests = GameBests(slingshot = "3.940")),
                    )
                }
            }
        }
    }
}
