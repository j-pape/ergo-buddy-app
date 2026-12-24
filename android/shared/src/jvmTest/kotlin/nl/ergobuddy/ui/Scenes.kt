package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene

/**
 * Brings a headless scene to rest before it is looked at: [steps] renders that each move the animation clock by [stepMs] (4 s in all by default, so
 * that enter animations are over), with a short real pause for data that arrives from another thread (the database). Rendering is the expensive part
 * of the screenshot tests, so few big steps instead of many small ones. Returns the animation time to continue from.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun ImageComposeScene.settle(fromNanos: Long = 0, steps: Int = 8, stepMs: Long = 500, pauseMs: Long = 30): Long {
    var nanos = fromNanos
    repeat(steps) {
        render(nanos).close()
        nanos += stepMs * 1_000_000
        Thread.sleep(pauseMs)
    }
    return nanos
}
