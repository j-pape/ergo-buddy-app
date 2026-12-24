package nl.ergobuddy.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/**
 * The window insets the screens react to. The app draws edge to edge (the backgrounds run to the screen edge); content and touch targets stay inside
 * these insets. Tests provide fixed values through [LocalAppInsets] to simulate a navigation bar, a status bar and a camera cutout.
 *
 * @property safeDrawing system bars, display cutout and keyboard together: for screens that fill the window
 * @property bottomBar navigation bar and cutout: for a bar that sits at the bottom edge and draws its own background behind them
 * @property cutout the display cutout only (the immersive workout screen: its system bars are hidden, and showing them must not move anything)
 * @property ime the on-screen keyboard
 */
class AppInsets(val safeDrawing: WindowInsets, val bottomBar: WindowInsets, val cutout: WindowInsets, val ime: WindowInsets)

val LocalAppInsets = compositionLocalOf<AppInsets?> { null }

/** The insets of the platform window, or the ones a test supplied. */
@Composable
fun appInsets(): AppInsets = LocalAppInsets.current ?: AppInsets(
    safeDrawing = WindowInsets.safeDrawing,
    bottomBar = WindowInsets.navigationBars.union(WindowInsets.displayCutout),
    cutout = WindowInsets.displayCutout,
    ime = WindowInsets.ime,
)

/** Pixel insets of one window edge each. */
data class Edges(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    /** Per side the larger value: how Compose combines (unions) insets. */
    fun union(o: Edges) = Edges(maxOf(left, o.left), maxOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))

    fun toInsets(): WindowInsets = WindowInsets(left, top, right, bottom)

    override fun toString() = "[$left,$top,$right,$bottom]"

    companion object { val NONE = Edges() }
}

/**
 * What the window currently reports, in pixels, read straight from the root window insets (not through Compose's own insets holder, which can go
 * stale after a rotation). Only visible bars count: a hidden status bar is 0, the display cutout stays.
 */
data class RootInsets(val statusBars: Edges = Edges.NONE, val navigationBars: Edges = Edges.NONE, val cutout: Edges = Edges.NONE, val ime: Edges = Edges.NONE) {
    /** The insets the screens use: the same definitions as Compose's `safeDrawing`, `navigationBars` + `displayCutout`, `displayCutout` and `ime`. */
    fun toAppInsets() = AppInsets(
        safeDrawing = statusBars.union(navigationBars).union(cutout).union(ime).toInsets(),
        bottomBar = navigationBars.union(cutout).toInsets(),
        cutout = cutout.toInsets(),
        ime = ime.toInsets(),
    )

    /** One line for the debug log (`AppInsets` tag). */
    fun describe(rotation: Int) = "rotation=$rotation status=$statusBars nav=$navigationBars cutout=$cutout ime=$ime"

    companion object { val NONE = RootInsets() }
}

/**
 * Keeps [current] equal to what [read] returns now. [sync] is called at every moment the insets may have changed (each frame, window focus, configuration
 * change, resume): a missed callback can therefore never leave old values in place for longer than one frame. [read] returns null when the window
 * has no insets yet (not attached); that leaves the current value alone.
 */
class InsetsTracker(
    private val read: () -> RootInsets?,
    initial: RootInsets = RootInsets.NONE,
    private val onApplied: (reason: String, insets: RootInsets) -> Unit = { _, _ -> },
) {
    var current: RootInsets = initial
        private set

    /** Returns true if the insets changed and were applied. */
    fun sync(reason: String): Boolean {
        val now = read() ?: return false
        if (now == current) return false
        current = now
        onApplied(reason, now)
        return true
    }
}
