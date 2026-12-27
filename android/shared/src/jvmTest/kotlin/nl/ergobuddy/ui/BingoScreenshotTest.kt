package nl.ergobuddy.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.bingo.BingoEngine
import nl.ergobuddy.core.bingo.BingoRound
import nl.ergobuddy.core.bingo.BingoAttempt
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.bingo.BingoFlash
import nl.ergobuddy.ui.bingo.BingoResultScreen
import nl.ergobuddy.ui.bingo.BingoResultUi
import nl.ergobuddy.ui.bingo.BingoScreen
import nl.ergobuddy.ui.bingo.BingoUi
import nl.ergobuddy.ui.bingo.BingoUiPhase
import nl.ergobuddy.ui.bingo.BingoPage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/** The states of the Bingo screens at 700x330 dp and at 200 % text; PNGs go to `bingo/`. */
@OptIn(ExperimentalComposeUiApi::class)
class BingoScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "bingo").apply { mkdirs() }
    private val go = 100_000L
    private val targets = List(5) { BingoTarget(132 - it * 2, 24 + it) }
    private fun watts(split: Int) = 2.80 / (split / 500.0).pow(3.0)

    private fun engine(): BingoEngine = BingoEngine(BingoLevel.MEDIUM, targets).also { it.start(go) }
    private var count = 0

    private fun ui(e: BingoEngine, t: Long, phase: BingoUiPhase = BingoUiPhase.PLAYING, countdown: Int? = null, flash: BingoFlash? = null, hr: Int? = 172, bar: Float? = 0.9f): BingoUi {
        val st = e.state(t)
        return BingoUi(
            phase, countdown, st, BingoLevel.MEDIUM, hr, if (hr == null) null else 5, if (hr == null) null else bar, ErgLabel.PM5, ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, false, flash, 11, 24, null,
        )
    }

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

    private fun stroke(e: BingoEngine, t: Long, split: Int, spm: Int) { e.onSample(WorkoutSample(t, watts(split), spm.toDouble(), 150.0, null, ++count)) }

    private fun round(name: String, split: Int, spm: Int, fontScale: Float = 1f, streak: Int = 0, hr: Int? = 172, bar: Float = 0.9f) {
        count = 0
        val e = engine()
        e.onSample(WorkoutSample(go - 1000, 100.0, 20.0, null, null, 0))
        val t = targets[0]
        var time = go + 20_000
        repeat(streak) { stroke(e, time, t.splitSec, t.spm); time += 2000 }
        stroke(e, time, split, spm)
        val at = go + 48_000
        e.tick(at)
        val flash = if (streak > 0 && split == t.splitSec && spm == t.spm) BingoFlash(1, true, streak + 1, streak + 1, 0) else null
        val u = ui(e, at, flash = flash?.copy(atMs = time), hr = hr, bar = bar)
        val nowMs = time + 400
        shot("$name-700x330", 700, 330, fontScale) { BingoScreen(u, now = { nowMs }, onStop = {}, onUseDemo = {}, onRetry = {}) }
    }

    @Test fun roundStates() {
        round("ronde-meer-kracht", 135, 24)
        round("ronde-veel-minder-kracht", 126, 24)
        round("ronde-sneller", 132, 21)
        round("ronde-rustiger", 132, 28)
        round("ronde-beide", 138, 21)
        round("reeks-3", 132, 24, streak = 2)
        round("reeks-6", 132, 24, streak = 5)
        round("ronde-zonder-band", 135, 22, hr = null)
        round("ronde-meer-kracht-tekst200", 135, 24, fontScale = 2f)
        val e = engine()
        val before = ui(e, go - 3000, BingoUiPhase.COUNTDOWN, countdown = 3).copy(explain = true)
        val plain = ui(e, go - 3000, BingoUiPhase.COUNTDOWN, countdown = 8)
        shot("aftellen-doel-700x330", 700, 330) { BingoScreen(plain, now = { go - 3000 }, onStop = {}, onUseDemo = {}, onRetry = {}) }
        shot("aftellen-700x330", 700, 330) { BingoScreen(before, now = { go - 3000 }, onStop = {}, onUseDemo = {}, onRetry = {}) }
    }

    @Test fun restStates() {
        val e = engine()
        e.onSample(WorkoutSample(go - 1000, 100.0, 20.0, null, null, 0))
        val t = targets[0]
        repeat(3) { stroke(e, go + 20_000L + it * 2000, t.splitSec, t.spm) }
        val restStart = go + 120_000
        e.tick(restStart)
        for ((name, sec) in listOf("rust-stand" to 3.0, "tombola-split-begin" to 8.4, "tombola-split-midden" to 10.2, "tombola-split-eind" to 12.9, "tombola-slagen-begin" to 14.4, "tombola-slagen-midden" to 16.2, "tombola-slagen-eind" to 18.9, "nieuw-doel" to 23.0, "nieuw-doel-laatste" to 28.0)) {
            val at = restStart + (sec * 1000).toLong()
            e.tick(at)
            val u = ui(e, at)
            shot("$name-700x330", 700, 330) { BingoScreen(u, now = { at }, onStop = {}, onUseDemo = {}, onRetry = {}) }
        }
    }

    @Test fun pageAndResult() {
        val attempt = BingoAttempt(BingoLevel.MEDIUM, targets, List(5) { BingoRound(it + 1, 8 + it * 3, 55, 6 + it, 3 + it % 3, false) })
        val prev = BingoAttempt(BingoLevel.MEDIUM, targets, List(5) { BingoRound(it + 1, 7 + it * 2, 55, 5, 2, false) })
        val result = BingoResultUi(attempt, 0, newRecord = true, previous = prev, best = prev, saved = false, saveFailed = false)
        shot("eind-solo-700x330", 700, 330) { BingoResultScreen(result, {}, {}, onAgain = {}) }
        shot("eind-solo-iphone-852x393", 852, 393) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(start = 59.dp, end = 59.dp, bottom = 21.dp)) { BingoResultScreen(result, {}, {}, onAgain = {}) } }
        shot("eind-solo-tekst200", 700, 330, 2f) { BingoResultScreen(result, {}, {}, onAgain = {}) }
        shot("start-700x330", 700, 330) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().padding(16.dp)) { BingoPage(BingoLevel.HARD, prev, true, {}, {}, {}) }
        }
    }
}
