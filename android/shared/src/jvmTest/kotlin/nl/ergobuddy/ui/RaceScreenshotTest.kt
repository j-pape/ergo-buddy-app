package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceEngine
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceState
import nl.ergobuddy.core.race.RaceStatus
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.race.RacePhase
import nl.ergobuddy.ui.race.RaceResultUi
import nl.ergobuddy.ui.race.RaceScreen
import nl.ergobuddy.ui.race.RaceUiState
import nl.ergobuddy.ui.race.soloLanes
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every state of the solo race screen, rendered at the reference phone, a smaller landscape screen and 700x330 dp; PNGs go to `race/`. */
@OptIn(ExperimentalComposeUiApi::class)
class RaceScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "race").apply { mkdirs() }

    private val go = 10_000L

    /** A rower at [watts] (a lower power in an easy leg) until [stop] says so. */
    private fun rowed(course: RaceCourse, ghost: RaceTrack?, watts: Double, stop: (RaceState) -> Boolean): RaceEngine {
        val engine = RaceEngine(course, ghost)
        engine.start(go)
        var t = go
        var strokes = 0
        var state = engine.tick(t)
        while (!stop(state) && state.status == RaceStatus.RUNNING && t < go + 3_000_000) {
            t += 1000
            if ((t / 1000) % 2 == 0L) strokes++
            state = engine.onSample(WorkoutSample(t, if (state.inEasyLeg) watts * 0.4 else watts, 28.0, 150.0, null, strokes))
            state = engine.tick(t)
        }
        return engine
    }

    private fun ui(
        course: RaceCourse, engine: RaceEngine, phase: RacePhase = RacePhase.RACING, opponent: RaceOpponent = RaceOpponent(RaceOpponent.GHOST, 460_000),
        hr: Boolean = true, trend: Double? = 0.3, countdown: Int? = null, ghost: Boolean = true,
    ) = RaceUiState(
        course, phase, countdown, engine.tick(engine.track.lastElapsedMs + go).let { it }, opponent, ghost, trend, if (hr) 168 else null, if (hr) 5 else null, hr, ErgLabel.PM5,
        ConnectionDot.CONNECTED, if (hr) ConnectionDot.CONNECTED else null, true, false, null,
    )

    private fun shot(name: String, state: RaceUiState, width: Int = 822, height: Int = 369, density: Float = 2f, fontScale: Float = 1f) {
        val scene = ImageComposeScene((width * density).toInt(), (height * density).toInt(), Density(density, fontScale)) {
            ErgoTheme(1f) { RaceScreen(state, soloLanes(state), onToggleVoice = {}, onStop = {}) }
        }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    private fun ghostFor(course: RaceCourse, ms: Long) = RaceTrack.constantPace(course, ms)

    @Test fun everyStateOnThreeScreens() {
        val sizes = listOf(Triple("telefoon", 822, 369), Triple("700x330", 700, 330), Triple("klein", 568, 320))
        for ((tag, w, h) in sizes) {
            val twoK = RaceCourse.M2000
            val ghost = ghostFor(twoK, 462_000)
            // the countdown, before the first stroke
            val idle = RaceEngine(twoK, ghost)
            shot("start-$tag", ui(twoK, idle, RacePhase.COUNTDOWN, countdown = 3), w, h)
            shot("wachten-$tag", ui(twoK, idle, RacePhase.WAITING), w, h)
            // racing, ahead of the ghost
            val mid = rowed(twoK, ghost, 235.0) { it.courseMetres >= 1220 }
            shot("solo-spook-$tag", ui(twoK, mid), w, h)
            shot("solo-zonder-band-$tag", ui(twoK, mid, hr = false), w, h)
            shot("solo-zonder-tegenstander-$tag", ui(twoK, mid, opponent = RaceOpponent(RaceOpponent.NONE), ghost = false, trend = null), w, h)
            // the last metres, a little behind
            val sprint = rowed(twoK, ghost, 215.0) { it.remainingMetres <= 120 }
            shot("eindsprint-$tag", ui(twoK, sprint, trend = -0.4), w, h)
            // the finish
            val done = rowed(twoK, ghost, 235.0) { false }
            shot("finish-$tag", ui(twoK, done), w, h)
            // the broken 2k: the easy leg and the last hard leg
            val broken = RaceCourse.BROKEN_2000
            val bGhost = ghostFor(broken, 330_000)
            val easy = rowed(broken, bGhost, 240.0) { it.leg == 1 && it.legMetres >= 180 }
            shot("broken-uitroeien-$tag", ui(broken, easy, opponent = RaceOpponent(RaceOpponent.GHOST, 330_000)), w, h)
            val last = rowed(broken, bGhost, 240.0) { it.leg == 2 && it.legMetres >= 380 }
            shot("broken-laatste-$tag", ui(broken, last, opponent = RaceOpponent(RaceOpponent.GHOST, 330_000)), w, h)
            // a short race: the finish line is in view from the start
            val fiveHundred = RaceCourse.M500
            val sprintRace = rowed(fiveHundred, ghostFor(fiveHundred, 105_000), 300.0) { it.courseMetres >= 140 }
            shot("500m-$tag", ui(fiveHundred, sprintRace, opponent = RaceOpponent(RaceOpponent.TARGET, 105_000)), w, h)
            // 200 % text on the phone: the screen follows the screen, not the text size
            if (tag == "telefoon") shot("solo-spook-200procent-$tag", ui(twoK, mid), w, h, fontScale = 2f)
        }
    }

    @Suppress("unused") private fun unused(@Suppress("UNUSED_PARAMETER") a: RaceGame?, @Suppress("UNUSED_PARAMETER") b: RaceResultUi?) {}
}
