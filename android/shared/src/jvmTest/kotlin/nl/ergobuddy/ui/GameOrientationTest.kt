package nl.ergobuddy.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.game.GameOrientation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The phone stays in landscape on the result of a game and is freed only when the screen is left. */
@OptIn(ExperimentalComposeUiApi::class)
class GameOrientationTest : ViewModelTestBase() {
    @Test fun theResultStaysInLandscapeAndLeavingFreesTheScreen() {
        val host = TestHost()
        var playing by mutableStateOf(true)
        val scene = ImageComposeScene(300, 200, Density(1f)) { GameOrientation(host, playing) }
        var nanos = scene.settle(steps = 3)
        assertEquals(listOf("landscape"), host.orientationCalls)
        assertEquals(listOf(true), host.activeCalls)
        // the game is over: the result comes, the screen is no longer kept on and immersive, but it is NOT freed and NOT released "until upright"
        playing = false
        nanos = scene.settle(nanos, steps = 3)
        assertTrue(host.orientationCalls.none { it == "free" || it == "until upright" }, "${host.orientationCalls}")
        assertEquals(false, host.activeCalls.last())
        // leaving the screen (save, discard, back, the group ended) frees it
        scene.close()
        assertEquals("free", host.orientationCalls.last(), "${host.orientationCalls}")
        assertEquals(false, host.activeCalls.last())
    }

    @Test fun aNewGameInTheSameScreenDoesNotTurnThePhoneInBetween() {
        val host = TestHost()
        var playing by mutableStateOf(true)
        val scene = ImageComposeScene(300, 200, Density(1f)) { GameOrientation(host, playing) }
        var nanos = scene.settle(steps = 2)
        playing = false
        nanos = scene.settle(nanos, steps = 2)
        playing = true
        scene.settle(nanos, steps = 2)
        assertTrue(host.orientationCalls.none { it == "free" }, "no moment in which the phone is freed: ${host.orientationCalls}")
        assertEquals(listOf(true, false, true), host.activeCalls)
        scene.close()
        assertEquals("free", host.orientationCalls.last())
    }
}
