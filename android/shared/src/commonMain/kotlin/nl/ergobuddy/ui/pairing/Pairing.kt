package nl.ergobuddy.ui.pairing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.AdaptiveBox
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.GlyphIcon
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Title
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.devices.CONNECT_GIVE_UP_MS
import nl.ergobuddy.ui.devices.DevicesList
import nl.ergobuddy.ui.devices.rememberDevices
import nl.ergobuddy.ui.components.noIndicationClick
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** Seconds a connected workout waits before it starts by itself (the progress bar of screen 24); "Start nu" does not wait. */
const val AUTO_START_MS = 4_000L

/** What the pairing screen shows next to the device list. */
enum class PairPhase { SEARCHING, CONNECTED }

/** Pure rule: the workout may start once a real rower (not a strap alone) is connected. */
fun rowerConnected(connections: Map<String, nl.ergobuddy.device.DeviceConnection>): Boolean =
    connections.values.any { it.kind != BleDeviceKind.HEART_RATE && it.state is ErgConnState.Connected }

/**
 * The pairing screen before a workout that starts without a connected rower (V9, designs 23 and 24): it searches by itself (the remembered rower first),
 * shows what it finds, starts the workout by itself a few seconds after the rower is connected, and offers a quiet "Doorgaan met demo".
 */
@Composable
fun PairingScreen(
    host: AppHost,
    workoutName: String,
    workoutMinutes: Int,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onDemo: () -> Unit,
    onForget: (String) -> Unit = {},
) {
    val (state, actions) = rememberDevices(host, onForget = onForget)
    val connections by host.devices.connections.collectAsState()
    val connected = rowerConnected(connections)
    // the remembered rower (and strap) first: connect them right away, the scan runs next to it
    LaunchedEffect(Unit) {
        val known = host.devices.knownDevices()
        if (!rowerConnected(host.devices.connections.value)) known.firstOrNull { it.kind != BleDeviceKind.HEART_RATE }?.let { host.devices.connect(it, CONNECT_GIVE_UP_MS) }
        if (host.devices.heartRateSource() == null) known.firstOrNull { it.kind == BleDeviceKind.HEART_RATE }?.let { host.devices.connect(it, CONNECT_GIVE_UP_MS) }
    }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(connected) {
        progress = 0f
        if (!connected) return@LaunchedEffect
        val steps = 40
        repeat(steps) { delay(AUTO_START_MS / steps); progress = (it + 1f) / steps }
        onStart()
    }
    AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
        val ins = appInsets()
        Column(
            Modifier.fillMaxSize().padding(ins.safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White).noIndicationClick(onBack), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.CHEVRON_LEFT, 18.dp, Palette.ink)
                }
                Column {
                    Title(stringResource(Res.string.pair_title), size = 24)
                    Muted(stringResource(Res.string.pair_sub, workoutName, workoutMinutes), size = 13)
                }
            }
            val devices: @Composable (Modifier) -> Unit = { m ->
                Column(m.verticalScroll(rememberScrollState())) { DevicesList(state, actions, forget = false, showDemo = false, showSearch = !connected) }
            }
            val start: @Composable (Modifier) -> Unit = { m ->
                Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (connected) {
                        nl.ergobuddy.ui.components.Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                            Txt(stringResource(Res.string.pair_starting), 16, weight = FontWeight.Bold)
                            Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(10.dp).clip(CircleShape).background(Palette.chip)) {
                                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(Palette.good))
                            }
                            Muted(stringResource(Res.string.pair_starting_sub), size = 13)
                        }
                        PillButton(stringResource(Res.string.pair_start_now), onStart, Modifier.fillMaxWidth(), style = ButtonStyle.PRIMARY, icon = Glyph.PLAY, height = 56.dp)
                    } else {
                        PillButton(stringResource(Res.string.pair_start), {}, Modifier.fillMaxWidth(), style = ButtonStyle.PRIMARY, enabled = false, height = 56.dp)
                        Muted(stringResource(Res.string.pair_connect_first), size = 13, align = TextAlign.Center)
                    }
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).noIndicationClick(onDemo).padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Txt(stringResource(Res.string.pair_demo), 15, weight = FontWeight.Bold, color = Palette.subtle, decoration = TextDecoration.Underline)
                    }
                }
            }
            if (landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    devices(Modifier.weight(1f).fillMaxHeight())
                    start(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                devices(Modifier.weight(1f).fillMaxWidth())
                start(Modifier.fillMaxWidth())
            }
        }
    }
}
