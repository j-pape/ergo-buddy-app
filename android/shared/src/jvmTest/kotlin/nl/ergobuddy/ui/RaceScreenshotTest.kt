package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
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
    private val NOW = 5_000L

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

    /** A stroke clock whose rower is at [phase] of the stroke at the time [NOW]. */
    private fun clockAt(phase: Float, rate: Double = 24.0) = nl.ergobuddy.core.race.StrokeClock().also { it.onSample(0, 0, rate); it.onSample(NOW - (phase * 60_000.0 / rate).toLong(), 1, rate) }

    private val iphone = androidx.compose.foundation.layout.PaddingValues(start = 59.dp, top = 0.dp, end = 59.dp, bottom = 21.dp)

    private fun shot(name: String, state: RaceUiState, width: Int = 822, height: Int = 369, density: Float = 2f, fontScale: Float = 1f, insets: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ownPhase: Float = 0.45f, ownRate: Double = 24.0,
    ) {
        val scene = ImageComposeScene((width * density).toInt(), (height * density).toInt(), Density(density, fontScale)) {
            ErgoTheme(1f) { RaceScreen(state, soloLanes(state).map { if (it.you) it.copy(strokes = clockAt(ownPhase, ownRate)) else it }, onToggleVoice = {}, onStop = {}, now = { NOW }, insets = insets) }
        }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    private fun groupShot(name: String, boats: Int, w: Int = 822, h: Int = 369, insets: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        val course = RaceCourse.M2000
        val eng = rowed(course, null, 235.0) { it.courseMetres >= 1220 }
        val state = ui(course, eng, opponent = RaceOpponent(RaceOpponent.NONE), ghost = false, trend = 0.3)
        val me = boats / 2
        val lanes = (0 until boats).map { i ->
            nl.ergobuddy.ui.race.RaceLane(
                "b$i", if (i == me) "JIJ" else "Roeier ${i + 1}", 1250.0 - i * 9.0, you = i == me,
                colour = nl.ergobuddy.ui.race.RaceBoatColours[i % 8], strokes = clockAt(((i * 0.17f) + 0.05f) % 1f),
            )
        }
        val scene = ImageComposeScene((w * 2), (h * 2), Density(2f)) { ErgoTheme(1f) { RaceScreen(state, lanes, onToggleVoice = {}, onStop = {}, now = { NOW }, insets = insets) } }
        try { File(dir, "$name.png").writeBytes(scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }) } finally { scene.close() }
    }

    @Test fun groupLanes() {
        groupShot("groep-6", 6)
        groupShot("groep-20", 20)
        groupShot("groep-20-700x330", 20, 700, 330)
        groupShot("groep-6-700x330", 6, 700, 330)
        groupShot("groep-12-700x330", 12, 700, 330)
        groupShot("groep-6-iphone", 6, 852, 393, iphone)
        groupShot("groep-12-iphone", 12, 852, 393, iphone)
        groupShot("groep-20-iphone", 20, 852, 393, iphone)
    }

    @Test fun againstATargetTime() {
        val twoK = RaceCourse.M2000
        val ghost = ghostFor(twoK, 462_000)
        val mid = rowed(twoK, ghost, 215.0) { it.courseMetres >= 1220 }
        shot("streeftijd", ui(twoK, mid, opponent = RaceOpponent(RaceOpponent.TARGET, 462_000)))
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
            val alone = rowed(twoK, null, 235.0) { it.courseMetres >= 1220 }
            shot("solo-zonder-tegenstander-$tag", ui(twoK, alone, opponent = RaceOpponent(RaceOpponent.NONE), ghost = false, trend = null), w, h)
            shot("solo-zonder-tegenstander-zonder-band-$tag", ui(twoK, alone, opponent = RaceOpponent(RaceOpponent.NONE), ghost = false, trend = null, hr = false), w, h)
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

    private fun resultUi(course: RaceCourse, complete: Boolean, record: Boolean, first: Boolean, gap: Boolean, splits: List<Long>?) = RaceResultUi(
        game = RaceGame(course.id, complete, gap, if (complete) 457_800 else null, if (complete) (if (course.isBroken) 339_000 else 457_800) else null, splits.orEmpty(), emptyList(), if (complete) null else 12_040),
        startedAtMs = 1_798_000_000_000, scoredMs = if (complete) (if (course.isBroken) 339_000 else 457_800) else null, newRecord = record, firstTime = first,
        best = if (first) null else nl.ergobuddy.core.race.RaceBest("2000", 462_000, 1_790_000_000_000, "x"), againstBestMs = if (complete && !first) -4_200 else null, splitsMs = splits,
        avgSplitSec = 114, avgSpm = 28, avgHeartRate = 168, stoppedAtMetres = if (complete) null else 1204, saved = false, saveFailed = false,
    )

    @Test fun resultScreens() {
        val splits = listOf(113_900L, 114_600L, 115_200L, 114_100L)
        val cases = listOf(
            Triple("resultaat-record", RaceCourse.M2000, resultUi(RaceCourse.M2000, true, true, false, false, splits)),
            Triple("resultaat-eerste", RaceCourse.M2000, resultUi(RaceCourse.M2000, true, true, true, false, splits)),
            Triple("resultaat-gat", RaceCourse.M2000, resultUi(RaceCourse.M2000, true, false, false, true, splits)),
            Triple("resultaat-gestopt", RaceCourse.M2000, resultUi(RaceCourse.M2000, false, false, false, false, null)),
            Triple("resultaat-broken", RaceCourse.BROKEN_2000, resultUi(RaceCourse.BROKEN_2000, true, false, false, false, listOf(228_000L, 118_000L, 111_000L))),
        )
        for ((landscape, size) in listOf(true to (822 to 369), false to (390 to 780), true to (700 to 330))) {
            for ((name, course, r) in cases) {
                val tag = if (size.first == 390) "staand" else "${size.first}x${size.second}"
                val scene = ImageComposeScene((size.first * 2), (size.second * 2), Density(2f)) {
                    ErgoTheme(1f) {
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg).padding(16.dp)) {
                            nl.ergobuddy.ui.race.RaceResultScreen(course, r, landscape, 60, {}, {}, onAgain = {})
                        }
                    }
                }
                try {
                    val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                    File(dir, "$name-$tag.png").writeBytes(bytes)
                } finally { scene.close() }
            }
        }
    }

    @Test fun soloAgainstTheGhostOnAnIphone() {
        val twoK = RaceCourse.M2000
        val mid = rowed(twoK, ghostFor(twoK, 462_000), 235.0) { it.courseMetres >= 1220 }
        shot("solo-spook-iphone", ui(twoK, mid), 852, 393, insets = iphone)
    }

    /** One whole stroke of the own rower in eight frames, at 20 and at 32 strokes a minute: the frames of the movement, from the app. */
    @Test fun oneWholeStrokeAt20And32() {
        val twoK = RaceCourse.M2000
        val mid = rowed(twoK, ghostFor(twoK, 462_000), 235.0) { it.courseMetres >= 1220 }
        for (rate in listOf(20.0, 32.0)) for (i in 0 until 8) {
            shot("slag-${rate.toInt()}-${i + 1}", ui(twoK, mid), 700, 330, ownPhase = i / 8f, ownRate = rate)
        }
    }

    /** What drawing 20 rowers costs: the whole group screen drawn again and again, as a frame of the race is. On a desktop with software drawing, so only a measure to compare with. */
    @Test fun timePerFrameWithTwentyRowers() {
        val course = RaceCourse.M2000
        val eng = rowed(course, null, 235.0) { it.courseMetres >= 1220 }
        val state = ui(course, eng, opponent = RaceOpponent(RaceOpponent.NONE), ghost = false, trend = 0.3)
        fun lanes(withFigures: Boolean) = (0 until 20).map { i ->
            nl.ergobuddy.ui.race.RaceLane("b$i", "Roeier ${i + 1}", 1250.0 - i * 9.0, you = i == 10, colour = nl.ergobuddy.ui.race.RaceBoatColours[i % 8], strokes = if (withFigures) clockAt(((i * 0.17f) + 0.05f) % 1f) else null)
        }
        var t = 5_000L
        val scene = ImageComposeScene(1644, 738, Density(2f)) { ErgoTheme(1f) { RaceScreen(state, lanes(true), onToggleVoice = {}, onStop = {}, now = { t }) } }
        try {
            var nanos = scene.settle()
            val frames = 120
            val from = System.nanoTime()
            repeat(frames) { t += 16; scene.render(nanos).close(); nanos += 16_000_000 }
            val perFrame = (System.nanoTime() - from) / 1e6 / frames
            println("race screen with 20 rowers: $perFrame ms a frame (software drawing on the build machine)")
            File(dir, "tijd-per-beeld.txt").writeText("20 rowers, whole screen at 822x369 dp, 2x: ${"%.1f".replace("%.1f", perFrame.toString().take(5))} ms a frame\n")
            assertTrue(perFrame < 120.0, "$perFrame ms a frame")
        } finally { scene.close() }
    }
}
