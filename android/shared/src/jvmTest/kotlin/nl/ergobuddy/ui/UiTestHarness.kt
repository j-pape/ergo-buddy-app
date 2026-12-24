package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import nl.ergobuddy.ui.theme.ErgoTheme

/** Headless Compose Desktop scene with helpers to find nodes by text, click and type (semantics tree plus pointer and key events); no extra test dependency. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
internal class UiHarness(width: Int = 1200, height: Int = 2400, fontScale: Float = 1f, density: Float = 2f, content: @androidx.compose.runtime.Composable () -> Unit) {
    val scene = ImageComposeScene(width, height, Density(density, fontScale)) { ErgoTheme(1f) { content() } }
    private var nanos = 0L

    /** About [n] tenths of a second of animation time, in renders of four tenths each. */
    fun frames(n: Int = 25) { nanos = scene.settle(nanos, steps = maxOf(4, n / 4), stepMs = 400, pauseMs = 20) }

    fun nodes(): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return out
    }

    fun texts(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()

    fun findText(text: String): SemanticsNode? = nodes().firstOrNull { texts(it).any { t -> t == text } }

    fun click(n: SemanticsNode) {
        val c = n.boundsInRoot.center
        scene.sendPointerEvent(PointerEventType.Move, Offset(c.x, c.y))
        scene.sendPointerEvent(PointerEventType.Press, Offset(c.x, c.y))
        scene.sendPointerEvent(PointerEventType.Release, Offset(c.x, c.y))
        frames()
    }

    fun type(text: String) {
        val dummy = object : java.awt.Component() {}
        for (ch in text) {
            val e = java.awt.event.KeyEvent(dummy, java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, ch)
            // toComposeEvent is internal to Compose; its JVM method is public: call it and the (name-mangled) send method by reflection
            val compose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java).invoke(null, e)
            ImageComposeScene::class.java.getMethod("sendKeyEvent-ZmokQxo", Any::class.java).invoke(scene, compose)
        }
        frames()
    }

    fun close() = scene.close()
}

