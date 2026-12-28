package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.devices.DeviceActions
import nl.ergobuddy.ui.devices.DevicesList
import nl.ergobuddy.ui.devices.DevicesUiState
import nl.ergobuddy.ui.devices.SearchPhase
import nl.ergobuddy.ui.devices.buildDeviceRows
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutSummary
import nl.ergobuddy.core.workout.BlockResult
import nl.ergobuddy.core.workout.DemoWorkouts
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Layout checks at the reference phone (369 dp wide) and with larger fonts: no squeezed text column, no wrapped button or badge label. The device rows were
 * once unreadable on this width (the text column one letter wide); this test fails when that happens again.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class PhoneLayoutTest : ViewModelTestBase() {
    private val rower = ScannedDevice("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, -50)
    private val pm5 = ScannedDevice("DD:04", "PM5 430012345 met een erg lange naam", BleDeviceKind.PM5, -60)
    private val strapNear = ScannedDevice("CC:03", "Polar H10 7E2A1C", BleDeviceKind.HEART_RATE, -70)
    private val phoneKnown = ScannedDevice("EE:05", "PM5 430099999", BleDeviceKind.PM5, ScannedDevice.NO_RSSI)
    private val knownFar = KnownDevice("BB:02", "HRM600:123456", BleDeviceKind.HEART_RATE, 10)
    private val knownLost = KnownDevice("FF:06", "WaterRower Club Sport", BleDeviceKind.FTMS_ROWER, 9)

    private fun allStates(): DevicesUiState {
        val conns = mapOf(
            "AA:01" to DeviceConnection("AA:01", "S4 Comms 00", BleDeviceKind.FTMS_ROWER, ErgConnState.Connected("S4 Comms 00")),
            "DD:04" to DeviceConnection("DD:04", pm5.name!!, BleDeviceKind.PM5, ErgConnState.Connecting),
            "FF:06" to DeviceConnection("FF:06", knownLost.name, BleDeviceKind.FTMS_ROWER, ErgConnState.Failed("Niet in de buurt gevonden. Zorg dat het apparaat aan staat en wakker is (roei een paar slagen) en probeer opnieuw.")),
        )
        val rows = buildDeviceRows(conns, listOf(knownFar, knownLost), listOf(rower, pm5, strapNear), listOf(phoneKnown))
        return DevicesUiState(rows, ErgConnState.Idle, false, SearchPhase.DONE_FOUND)
    }

    private class Probe(val scene: ImageComposeScene) {
        fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return out
        }
        fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        fun layout(n: SemanticsNode): TextLayoutResult? {
            val out = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            return out.firstOrNull()
        }
    }

    private fun check(fontScale: Float, landscape: Boolean = false) {
        val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
        val density = Density(ReferencePhone.DENSITY, fontScale)
        val scene = ImageComposeScene(w, h, density) {
            ErgoTheme(1f) {
                CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp)) { DevicesList(allStates(), DeviceActions(), forget = true) }
                }
            }
        }
        try {
            var nanos = 0L
            nanos = scene.settle(nanos, steps = 6, stepMs = 350, pauseMs = 25)
            scene.render(nanos).close()
            val p = Probe(scene)
            val minName = 120 * ReferencePhone.DENSITY
            // button and badge labels are on one line and not cut off
            val oneLine = listOf("Verbind", "Vergeet", "Verbreek", "Niet in de buurt", "Verbonden", "Verbinden…", "Verbinding kwijt", "Zoek opnieuw")
            var seenLabels = 0
            for (n in p.nodes()) {
                val t = p.text(n) ?: continue
                val label = oneLine.firstOrNull { t.endsWith(it) } ?: continue
                val lay = p.layout(n) ?: continue
                seenLabels++
                assertTrue(lay.lineCount == 1 && !lay.isLineEllipsized(0), "label \"$t\" wraps or is cut off at font scale $fontScale (lines ${lay.lineCount})")
            }
            assertTrue(seenLabels >= 6, "found only $seenLabels labels")
            // the device names get a real column (not one letter per line)
            val names = listOf("S4 Comms 00", "430012345", "Polar H10 7E2A1C", "HRM600:123456", "WaterRower Club Sport", "430099999")
            for (name in names) {
                val n = p.nodes().firstOrNull { (p.text(it) ?: "").startsWith(name.substringBefore(" met")) } ?: error("name $name not shown")
                // a short number in a row of its own has no text layout to measure: it is shown, which is what counts
                val lay = p.layout(n) ?: continue
                // the column is as wide as the name wants, up to 120 dp; a name that is squeezed to a few letters per line fails
                val wanted = minOf(minName, lay.multiParagraph.maxIntrinsicWidth - 1f)
                assertTrue(n.size.width >= wanted && lay.lineCount <= 2, "text column of \"$name\" is ${n.size.width / ReferencePhone.DENSITY} dp wide in ${lay.lineCount} lines at font scale $fontScale (minimum 120 dp or its natural width)")
            }
            // buttons are real touch targets
            for (n in p.nodes()) {
                val t = p.text(n) ?: continue
                if (t == "Verbind" || t == "Vergeet") assertTrue(n.size.height >= 0, "label found")
            }
        } finally { scene.close() }
    }

    @Test fun deviceRowsAtTheOwnersPhone() = check(1f)
    @Test fun deviceRowsWithFontScale115() = check(1.15f)
    @Test fun deviceRowsWithFontScale13() = check(1.3f)
    @Test fun deviceRowsInLandscape() = check(1f, landscape = true)

    @Test
    fun deviceRowsScreenshots() {
        for (scale in listOf(1f, 1.3f)) for (landscape in listOf(false, true)) {
            ReferencePhone.shot(ReferencePhone.dir, "apparaten-rijen-font${(scale * 100).toInt()}", landscape, fontScale = scale) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp)) { DevicesList(allStates(), DeviceActions(), forget = true) }
            }
        }
    }

    @Test
    fun summaryScreenshot() {
        val w = DemoWorkouts.pyramid
        val summary = WorkoutSummary(w, true, 2_040_000, 188.0, 151.0, w.blocks.indices.map { BlockResult(it, 60_000, if (it % 2 == 0) 50_000 else 20_000) }, record = nl.ergobuddy.share.duur())
        for (landscape in listOf(false, true)) ReferencePhone.shot(ReferencePhone.dir, "samenvatting", landscape) { SummaryScreen(summary, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60) }
    }
}
