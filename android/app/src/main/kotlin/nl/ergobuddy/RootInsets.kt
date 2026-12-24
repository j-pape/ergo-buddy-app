package nl.ergobuddy

import android.content.pm.ApplicationInfo
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import nl.ergobuddy.ui.components.Edges
import nl.ergobuddy.ui.components.InsetsTracker
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.components.RootInsets

/** Reads the insets the window currently has from the root of the view hierarchy (the platform's own, always current value). */
internal fun readRootInsets(view: View): RootInsets? {
    val c = ViewCompat.getRootWindowInsets(view) ?: return null
    fun edges(type: Int) = c.getInsets(type).let { Edges(it.left, it.top, it.right, it.bottom) }
    return RootInsets(
        statusBars = edges(WindowInsetsCompat.Type.statusBars()),
        navigationBars = edges(WindowInsetsCompat.Type.navigationBars()),
        cutout = edges(WindowInsetsCompat.Type.displayCutout()),
        ime = edges(WindowInsetsCompat.Type.ime()),
    )
}

/**
 * Makes the screens use the window's real insets. Compose's own `WindowInsets` can stay on old values after a rotation (its listener skips updates while it
 * thinks an insets animation is prepared or running, and a rotation can end such an animation without the callback that resets that), which left the
 * portrait margins in landscape. Here the insets are read from the root window insets and compared at every moment they might have changed:
 * every frame (cheap: one comparison), when the window gains focus and after a configuration change. Debug builds log each change under `AppInsets`.
 */
@Composable
fun ProvideRootInsets(content: @Composable () -> Unit) {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val debuggable = view.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    var applied by remember { mutableStateOf(readRootInsets(view) ?: RootInsets.NONE) }
    val tracker = remember(view) {
        InsetsTracker(
            read = { readRootInsets(view) },
            initial = applied,
            onApplied = { reason, insets ->
                applied = insets
                if (debuggable) Log.d(TAG, "applied reason=$reason ${insets.describe(view.display?.rotation ?: -1)}")
            },
        )
    }
    DisposableEffect(view) {
        val preDraw = ViewTreeObserver.OnPreDrawListener { tracker.sync("frame"); true }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus -> if (hasFocus) tracker.sync("focus") }
        view.viewTreeObserver.addOnPreDrawListener(preDraw)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        tracker.sync("attach")
        onDispose {
            view.viewTreeObserver.takeIf { it.isAlive }?.let { it.removeOnPreDrawListener(preDraw); it.removeOnWindowFocusChangeListener(focus) }
        }
    }
    LaunchedEffect(configuration) { tracker.sync("configuration") }
    val insets = remember(applied) { applied.toAppInsets() }
    CompositionLocalProvider(LocalAppInsets provides insets, content = content)
}

private const val TAG = "AppInsets"
