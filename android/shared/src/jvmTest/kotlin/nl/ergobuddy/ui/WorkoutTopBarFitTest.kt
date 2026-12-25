package nl.ergobuddy.ui

import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.workout.DESIGN_H
import nl.ergobuddy.ui.workout.DESIGN_W
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The line "nog 33:00 · van 34:00" under the big time of the top bar stands whole inside the bar, on every phone size. */
class WorkoutTopBarFitTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private fun state(): WorkoutUiState {
        val engine = WorkoutEngine(DemoWorkouts.pyramid, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..60) last = engine.onSample(WorkoutSample(t * 1000L, 218.0, 24.0, 150.0, distanceM = t * 4.0, strokeCount = t))
        return WorkoutUiState(DemoWorkouts.pyramid, last)
    }

    @Test fun theTotalLineIsNotCutOff() {
        // width px, height px, density: the reference phone, a small one, and two other shapes of landscape screen
        for ((w, h, d) in listOf(Triple(2670, 1200, 3.25f), Triple(1704, 960, 3f), Triple(1280, 600, 2f), Triple(1920, 1080, 2.75f), Triple(1600, 720, 2.5f), Triple(1136, 640, 2f))) {
            val harness = UiHarness(w, h, 1f, d) { WorkoutScreen(state()) }
            try {
                harness.frames()
                val line = assertNotNull(harness.nodes().firstOrNull { n -> harness.texts(n).any { it.startsWith("nog ") } }, "no total line at $w x $h")
                val scale = minOf(w / DESIGN_W, h / DESIGN_H)
                val originY = (h - DESIGN_H * scale) / 2f
                val cardBottom = originY + (8f + 110f) * scale
                val b = line.boundsInRoot
                // and the letters themselves are drawn whole: the last row of the line box has no cut-off strokes (checked on the rendered picture)
                val bytes = harness.scene.render(harness.scene.settle()).use { img -> img.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.use { it.bytes } }
                val bmp = org.jetbrains.skia.Bitmap.makeFromImage(org.jetbrains.skia.Image.makeFromEncoded(bytes))
                fun inkInRow(y: Int) = (b.left.toInt() until b.right.toInt()).count { x -> (bmp.getColor(x, y) and 0xFF) < 200 && ((bmp.getColor(x, y) shr 8) and 0xFF) < 230 }
                // only the tail of a "g" may touch the last row; letters that are cut off give a hundred dark pixels there (the strokes of whole words)
                assertTrue(inkInRow(b.bottom.toInt() - 1) < 25, "$w x $h: letters are cut off at the bottom of the line (${inkInRow(b.bottom.toInt() - 1)} dark pixels in its last row)")
                assertTrue(b.bottom <= cardBottom + 1f, "$w x $h: the line ends at ${b.bottom}, the bar at $cardBottom")
                assertTrue(line.size.height <= 26f * scale + 1f, "$w x $h: the line is ${line.size.height} px high, its room is ${26f * scale}")
            } finally { harness.close() }
        }
    }
}
