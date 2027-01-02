package nl.ergobuddy.ui.devices

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.ble.DeviceLabel
import nl.ergobuddy.core.ble.DeviceNames
import nl.ergobuddy.core.ble.DeviceType
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import nl.ergobuddy.device.DeviceConnection
import nl.ergobuddy.device.KnownDevice
import nl.ergobuddy.device.ScannedDevice
import nl.ergobuddy.device.toKnown
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

enum class RowStatus { CONNECTED, CONNECTING, LOST, NEARBY, KNOWN, PHONE_KNOWN }

/**
 * One device in the list: connected or connecting ones first, then remembered ones, then the other devices found by the scan, then devices that are only
 * known to the phone. [detail] is the reason of a failed or lost connection.
 */
data class DeviceRowUi(
    val address: String,
    val name: String,
    val kind: BleDeviceKind,
    val status: RowStatus,
    val remembered: Boolean,
    val scanned: ScannedDevice?,
    val known: KnownDevice?,
    val detail: String? = null,
)

fun buildDeviceRows(
    connections: Map<String, DeviceConnection>,
    known: List<KnownDevice>,
    scanned: List<ScannedDevice>,
    phoneKnown: List<ScannedDevice> = emptyList(),
): List<DeviceRowUi> {
    fun statusOf(address: String, nearby: Boolean): RowStatus = when (connections[address]?.state) {
        is ErgConnState.Connected -> RowStatus.CONNECTED
        ErgConnState.Connecting, is ErgConnState.Reconnecting, ErgConnState.Scanning -> RowStatus.CONNECTING
        is ErgConnState.Lost, is ErgConnState.Failed -> RowStatus.LOST
        else -> if (nearby) RowStatus.NEARBY else RowStatus.KNOWN
    }
    fun detailOf(address: String): String? = when (val st = connections[address]?.state) {
        is ErgConnState.Lost -> st.reason
        is ErgConnState.Failed -> st.reason
        else -> null
    }
    val scannedByAddress = scanned.associateBy { it.address }
    val rows = LinkedHashMap<String, DeviceRowUi>()
    for (k in known) rows[k.address] = DeviceRowUi(k.address, k.name, k.kind, statusOf(k.address, k.address in scannedByAddress), true, scannedByAddress[k.address], k, detailOf(k.address))
    for (s in scanned) if (s.address !in rows) rows[s.address] = DeviceRowUi(s.address, s.name ?: s.address, s.kind, statusOf(s.address, true), false, s, null, detailOf(s.address))
    // connections of devices that are neither known nor scanned (just connected, the store is not updated yet)
    for ((a, c) in connections) if (a !in rows) rows[a] = DeviceRowUi(a, c.name, c.kind, statusOf(a, false), false, null, null, detailOf(a))
    // devices that only the phone knows: no duplicates with anything above (same address, or the same strap/rower under another address)
    for (p in phoneKnown) {
        val duplicate = p.address in rows || rows.values.any { it.kind == p.kind && it.name == (p.name ?: p.address) }
        if (!duplicate) rows[p.address] = DeviceRowUi(p.address, p.name ?: p.address, p.kind, RowStatus.PHONE_KNOWN, false, null, KnownDevice(p.address, p.name ?: p.address, p.kind, 0))
    }
    val order = { r: DeviceRowUi -> when (r.status) { RowStatus.CONNECTED -> 0; RowStatus.CONNECTING, RowStatus.LOST -> 1; RowStatus.NEARBY -> 2; RowStatus.KNOWN -> 3; RowStatus.PHONE_KNOWN -> 4 } }
    return rows.values.sortedWith(compareBy(order).thenByDescending { it.scanned?.rssi ?: Int.MIN_VALUE })
}

/** The sections of the device list. "Gevonden" = new devices the scan found, "Gekoppeld" = connected or remembered, plus devices only the phone knows. */
class DeviceSections(val found: List<DeviceRowUi>, val paired: List<DeviceRowUi>, val phoneKnown: List<DeviceRowUi>)

fun sectionsOf(rows: List<DeviceRowUi>) = DeviceSections(
    found = rows.filter { it.status == RowStatus.NEARBY && !it.remembered },
    paired = rows.filter { it.status != RowStatus.PHONE_KNOWN && !(it.status == RowStatus.NEARBY && !it.remembered) },
    phoneKnown = rows.filter { it.status == RowStatus.PHONE_KNOWN },
)

/** What the search area shows. */
enum class SearchPhase { IDLE, SEARCHING, SEARCHING_HINT, DONE_FOUND, DONE_NOTHING, TOO_FREQUENT, BLUETOOTH_OFF, NO_PERMISSION, FAILED }

/** After this long without any result the "row a few strokes" hint appears (the search goes on). */
const val SEARCH_HINT_AFTER_MS = 8_000L

/**
 * The phase of the search from the scan state. [completedScan] is true once a scan has run to its end in this session, [foundCount] the number of
 * recognised devices that are nearby.
 */
fun searchPhase(scan: ErgConnState, permissionsMissing: Boolean, scanElapsedMs: Long, foundCount: Int, completedScan: Boolean): SearchPhase = when {
    permissionsMissing || scan == ErgConnState.NoPermission -> SearchPhase.NO_PERMISSION
    scan == ErgConnState.BluetoothOff -> SearchPhase.BLUETOOTH_OFF
    scan is ErgConnState.ScanTooFrequent -> SearchPhase.TOO_FREQUENT
    scan is ErgConnState.Failed -> SearchPhase.FAILED
    scan == ErgConnState.Scanning -> if (foundCount == 0 && scanElapsedMs >= SEARCH_HINT_AFTER_MS) SearchPhase.SEARCHING_HINT else SearchPhase.SEARCHING
    completedScan -> if (foundCount > 0) SearchPhase.DONE_FOUND else SearchPhase.DONE_NOTHING
    else -> SearchPhase.IDLE
}

class DeviceActions(
    val onGrant: () -> Unit = {},
    val onScan: () -> Unit = {},
    val onConnect: (DeviceRowUi) -> Unit = {},
    val onDisconnect: (DeviceRowUi) -> Unit = {},
    val onForget: (DeviceRowUi) -> Unit = {},
)

class DevicesUiState(
    val rows: List<DeviceRowUi>,
    val scanState: ErgConnState,
    val permissionsMissing: Boolean,
    val phase: SearchPhase = SearchPhase.IDLE,
) {
    val sections: DeviceSections get() = sectionsOf(rows)
    val foundCount: Int get() = sections.found.size
}

/** How long a connection from the settings screen waits for a sleeping device before it gives up with a message. */
const val CONNECT_GIVE_UP_MS = 45_000L

/** Collects the device manager and the stored devices for a screen; scans when the screen opens (if allowed) and stops when it closes. */
@Composable
fun rememberDevices(host: AppHost, autoScan: Boolean = true, onForget: (String) -> Unit): Pair<DevicesUiState, DeviceActions> {
    val m = host.devices
    val scanState by m.scanState.collectAsState()
    val scanned by m.scanResults.collectAsState()
    val connections by m.connections.collectAsState()
    val entities by host.data.devices.observeAll().collectAsState(emptyList())
    var missing by remember { mutableStateOf(m.missingPermissions()) }
    var phoneKnown by remember { mutableStateOf(if (missing.isEmpty()) m.phoneKnownDevices() else emptyList()) }
    var elapsedMs by remember { mutableStateOf(0L) }
    var completed by remember { mutableStateOf(false) }
    LaunchedEffect(missing) { phoneKnown = if (missing.isEmpty()) m.phoneKnownDevices() else emptyList() }
    LaunchedEffect(autoScan) { if (autoScan && missing.isEmpty()) m.startScan() }
    LaunchedEffect(scanState) {
        if (scanState == ErgConnState.Scanning) {
            completed = false
            elapsedMs = 0
            while (true) { delay(250); elapsedMs += 250 }
        } else if (elapsedMs > 0 && scanState == ErgConnState.Idle) completed = true
    }
    DisposableEffect(Unit) { onDispose { m.stopScan() } }
    val grant = { host.requestBlePermissions { missing = m.missingPermissions(); if (missing.isEmpty()) m.startScan() } }
    val actions = DeviceActions(
        onGrant = grant,
        onScan = { if (missing.isNotEmpty()) grant() else if (scanState != ErgConnState.Scanning) m.startScan() },
        onConnect = { r -> r.scanned?.takeIf { it.seenNearby }?.let { m.connect(it) } ?: r.known?.let { m.connect(it, CONNECT_GIVE_UP_MS) } },
        onDisconnect = { r -> m.disconnect(r.address) },
        onForget = { r -> m.disconnect(r.address); onForget(r.address) },
    )
    val rows = buildDeviceRows(connections, entities.mapNotNull { it.toKnown() }, scanned, phoneKnown)
    val found = sectionsOf(rows).found.size
    val phase = searchPhase(scanState, missing.isNotEmpty(), elapsedMs, found, completed)
    return DevicesUiState(rows, scanState, missing.isNotEmpty(), phase) to actions
}

/** The search area: an animated indicator, what is going on and the one search button (busy and not tappable while searching). */
@Composable
fun SearchHeader(state: DevicesUiState, actions: DeviceActions) {
    val phase = state.phase
    val busy = phase == SearchPhase.SEARCHING || phase == SearchPhase.SEARCHING_HINT
    val title = when (phase) {
        SearchPhase.IDLE -> stringResource(Res.string.dev_search_idle)
        SearchPhase.SEARCHING, SearchPhase.SEARCHING_HINT -> stringResource(Res.string.dev_searching)
        SearchPhase.DONE_FOUND -> stringResource(Res.string.dev_search_done)
        SearchPhase.DONE_NOTHING -> stringResource(Res.string.dev_search_done)
        SearchPhase.TOO_FREQUENT -> stringResource(Res.string.dev_too_frequent_title)
        SearchPhase.BLUETOOTH_OFF -> stringResource(Res.string.dev_bt_off_title)
        SearchPhase.NO_PERMISSION -> stringResource(Res.string.dev_need_permission_title)
        SearchPhase.FAILED -> stringResource(Res.string.dev_search_failed)
    }
    val sub = when (phase) {
        SearchPhase.IDLE -> stringResource(Res.string.dev_search_idle_sub)
        SearchPhase.SEARCHING, SearchPhase.SEARCHING_HINT -> stringResource(Res.string.dev_search_sub)
        SearchPhase.DONE_FOUND -> stringResource(Res.string.dev_found_count, state.foundCount)
        SearchPhase.DONE_NOTHING -> stringResource(Res.string.dev_none_sub)
        SearchPhase.TOO_FREQUENT -> ((state.scanState as? ErgConnState.ScanTooFrequent)?.retryAfterSec ?: 30).let { counted(it, Res.string.dev_too_frequent_one, Res.string.dev_too_frequent, it) }
        SearchPhase.BLUETOOTH_OFF -> stringResource(Res.string.dev_bt_off)
        SearchPhase.NO_PERMISSION -> stringResource(if (nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS) Res.string.dev_need_permission_ios else Res.string.dev_need_permission)
        SearchPhase.FAILED -> (state.scanState as? ErgConnState.Failed)?.reason.orEmpty()
    }
    val bad = phase == SearchPhase.TOO_FREQUENT || phase == SearchPhase.BLUETOOTH_OFF || phase == SearchPhase.FAILED
    Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(14.dp), border = if (busy) BorderStroke(2.dp, Palette.low) else null) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= WIDE_ROW
            val button: @Composable () -> Unit = {
                when {
                    busy -> PillButton(stringResource(Res.string.dev_search_busy), {}, enabled = false, busy = true, height = 48.dp)
                    phase == SearchPhase.NO_PERMISSION -> PillButton(stringResource(Res.string.dev_permissions), actions.onGrant, height = 48.dp)
                    phase == SearchPhase.IDLE -> PillButton(stringResource(Res.string.dev_search), actions.onScan, icon = Glyph.REFRESH, height = 48.dp)
                    else -> PillButton(stringResource(Res.string.dev_rescan), actions.onScan, style = ButtonStyle.OUTLINE, icon = Glyph.REFRESH, height = 48.dp)
                }
            }
            val texts: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Txt(title, 15, weight = FontWeight.Bold, color = if (bad) Palette.high else Palette.ink)
                    Muted(sub, size = 12)
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SearchPulse(active = busy, size = 56.dp, color = if (bad) Palette.high else Palette.low)
                    texts(Modifier.weight(1f))
                    button()
                }
            } else {
                // narrow: the text gets the full width next to the indicator, the button goes below it
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SearchPulse(active = busy, size = 56.dp, color = if (bad) Palette.high else Palette.low)
                        texts(Modifier.weight(1f))
                    }
                    button()
                }
            }
        }
    }
}

/** The hint after about 8 s without a result (the search continues). */
@Composable
fun SearchHint() {
    Card(color = Palette.softLow, radius = 16.dp, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Txt(stringResource(Res.string.dev_hint_wake), 13, weight = FontWeight.Medium, color = Palette.ink)
        Muted(stringResource(Res.string.dev_hint_pm5), Modifier.padding(top = 4.dp), size = 12)
        Muted(stringResource(Res.string.dev_hint_rp3), Modifier.padding(top = 4.dp), size = 12)
        Muted(stringResource(Res.string.dev_hint_strap), Modifier.padding(top = 4.dp), size = 12)
    }
}

/** Nothing found after the whole search: what to try. */
@Composable
fun NothingFoundCard() {
    Card(radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Txt(stringResource(Res.string.dev_none_title), 16, weight = FontWeight.Bold)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((i, step) in listOf(Res.string.dev_step_wake, Res.string.dev_step_apps, Res.string.dev_step_near, Res.string.dev_step_again).withIndex()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("${i + 1}.", 13, weight = FontWeight.Bold, color = Palette.low)
                    Txt(stringResource(step), 13, Modifier.weight(1f))
                }
            }
            // the tips for one machine or band, as a small group below the general steps
            Muted(stringResource(Res.string.dev_step_pm5), Modifier.padding(top = 4.dp), size = 12)
            Muted(stringResource(Res.string.dev_step_rp3), size = 12)
            Muted(stringResource(Res.string.dev_step_strap), size = 12)
            Muted(stringResource(Res.string.dev_step_garmin), size = 12)
        }
    }
}

@Composable
private fun SectionHeading(text: String) = Muted(text, Modifier.padding(top = 6.dp), size = 11)

/**
 * The whole device area of a screen (settings and onboarding): the search header with its hints, then "Gevonden" (new devices from the scan, directly
 * in view), "Gekoppeld" (hidden when empty), devices only known to the phone, and the demo fallback.
 */
@Composable
fun DevicesList(state: DevicesUiState, actions: DeviceActions, forget: Boolean, showDemo: Boolean = true, showSearch: Boolean = true) {
    val sections = state.sections
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showSearch) SearchHeader(state, actions)
        if (showSearch && state.phase == SearchPhase.SEARCHING_HINT) SearchHint()
        if (showSearch && state.phase == SearchPhase.DONE_NOTHING) NothingFoundCard()
        if (sections.found.isNotEmpty()) {
            SectionHeading(stringResource(Res.string.dev_heading_found))
            DeviceRows(sections.found, actions, forget = false)
        }
        if (sections.paired.isNotEmpty()) {
            SectionHeading(stringResource(Res.string.dev_paired))
            DeviceRows(sections.paired, actions, forget = forget)
        }
        if (sections.phoneKnown.isNotEmpty()) {
            SectionHeading(stringResource(Res.string.dev_heading_phone))
            DeviceRows(sections.phoneKnown, actions, forget = false)
        }
        if (showDemo) DemoDeviceRow()
    }
}

/** The icon of a device type (48 dp, a drawing per type on a soft tile). Decorative: the name next to it says what it is. */
@Composable
fun DeviceIcon(type: DeviceType, size: Dp = 48.dp) {
    val vector: ImageVector = when (type) {
        DeviceType.PM5 -> DeviceIcons.Pm5
        DeviceType.WATERROWER -> DeviceIcons.WaterRower
        DeviceType.RP3 -> DeviceIcons.Rp3
        DeviceType.MACHINE -> DeviceIcons.General
        DeviceType.STRAP -> DeviceIcons.Strap
    }
    Image(rememberVectorPainter(vector), contentDescription = null, modifier = Modifier.size(size))
}

/** The title of a device: its type name or its own name; a generic word when the device has no name. */
@Composable
fun deviceTitle(label: DeviceLabel): String = label.title ?: stringResource(if (label.type == DeviceType.STRAP) Res.string.dev_title_strap else Res.string.dev_title_machine)

/** What a screen reader says for a device: the name and the number digit by digit, so "430012345" is not read as a big number. */
@Composable
fun deviceSpoken(label: DeviceLabel): String {
    val title = deviceTitle(label)
    return label.number?.let { stringResource(Res.string.dev_desc_number, title, it.toList().joinToString(" ")) } ?: title
}

/** The line under the title: "Nummer 430012345 · Bluetooth", "S4 Comms 07 · Bluetooth", "Roeimachine · Bluetooth" or "Hartslagband · Bluetooth". The number is bold and larger so it can be read from a distance. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DeviceSubline(label: DeviceLabel) {
    when {
        label.number != null -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Muted(stringResource(Res.string.dev_number_word), size = 13)
            Txt(label.number!!, 15, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.dev_via_bluetooth), size = 13)
        }
        label.detailName != null -> Muted(stringResource(Res.string.dev_sub_named, label.detailName!!), size = 13)
        else -> Muted(stringResource(if (label.type == DeviceType.STRAP) Res.string.dev_sub_hr else Res.string.dev_sub_machine), size = 13)
    }
}

/** Rows are laid out on one line only when the screen is wide enough for icon, text, badge and buttons together. */
private val WIDE_ROW = 600.dp

/** Never wraps: a label that does not fit is a layout bug (tests check this). */
@Composable
private fun StatusBadge(r: DeviceRowUi) {
    when (r.status) {
        RowStatus.CONNECTED -> Badge("✓ " + stringResource(Res.string.dev_connected), bg = Palette.softIn, fg = Palette.good)
        RowStatus.CONNECTING -> Row(Modifier.clip(CircleShape).background(Palette.softLow).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BusySpinner(13.dp, Palette.low)
            Txt(stringResource(Res.string.dev_connecting), 11, weight = FontWeight.Medium, color = Palette.low, maxLines = 1)
        }
        RowStatus.LOST -> Badge(stringResource(Res.string.dev_lost), bg = Palette.softHigh, fg = Palette.high)
        RowStatus.KNOWN -> Badge(stringResource(Res.string.dev_not_nearby))
        RowStatus.NEARBY, RowStatus.PHONE_KNOWN -> Unit
    }
}

/** The buttons of a row; every touch target is at least 48 dp high. */
@Composable
private fun RowActions(r: DeviceRowUi, actions: DeviceActions, forget: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        when (r.status) {
            RowStatus.LOST -> PillButton(stringResource(Res.string.dev_connect), { actions.onConnect(r) }, height = 48.dp)
            RowStatus.NEARBY -> PillButton(stringResource(Res.string.dev_connect), { actions.onConnect(r) }, height = 48.dp)
            RowStatus.KNOWN, RowStatus.PHONE_KNOWN -> PillButton(stringResource(Res.string.dev_connect), { actions.onConnect(r) }, style = ButtonStyle.OUTLINE, height = 48.dp)
            RowStatus.CONNECTED, RowStatus.CONNECTING -> Unit
        }
        if (forget && r.remembered) Box(Modifier.heightIn(min = 48.dp).noIndicationClick { actions.onForget(r) }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Txt(stringResource(Res.string.dev_forget), 13, weight = FontWeight.Bold, color = Palette.high, maxLines = 1)
        } else if (!forget && r.status == RowStatus.CONNECTED) Box(Modifier.heightIn(min = 48.dp).noIndicationClick { actions.onDisconnect(r) }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Txt(stringResource(Res.string.dev_disconnect), 12, weight = FontWeight.Medium, color = Palette.mute, maxLines = 1)
        }
    }
}

@Composable
private fun RowTexts(r: DeviceRowUi, label: DeviceLabel) {
    DeviceSubline(label)
    if (r.status == RowStatus.PHONE_KNOWN) Muted(stringResource(Res.string.dev_phone_known), size = 11)
    r.detail?.takeIf { r.status == RowStatus.LOST }?.let { Txt(it, 11, color = Palette.high) }
}

/**
 * The device rows as in designs 05 and 16: a card per device with its state and the matching button. [forget] shows "Vergeet" on remembered devices.
 * On a narrow screen (a phone) the row is stacked: icon, name and status on the first line, the detail text over the full width below it, the buttons on
 * their own line; on a wide screen everything sits on one line.
 */
@Composable
fun DeviceRows(rows: List<DeviceRowUi>, actions: DeviceActions, forget: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (r in rows) {
            val label = remember(r.name, r.kind) { DeviceNames.label(r.name, r.kind) }
            val spoken = deviceSpoken(label)
            Card(radius = 18.dp, border = if (r.status == RowStatus.CONNECTED) BorderStroke(2.dp, Palette.good) else null, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= WIDE_ROW) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DeviceIcon(label.type)
                            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = spoken }) { Txt(deviceTitle(label), 16, weight = FontWeight.Bold); RowTexts(r, label) }
                            StatusBadge(r)
                            RowActions(r, actions, forget)
                        }
                    } else {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DeviceIcon(label.type)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }) { Txt(deviceTitle(label), 16, weight = FontWeight.Bold); RowTexts(r, label) }
                                    Box(Modifier.padding(top = 4.dp)) { StatusBadge(r) }
                                }
                            }
                            if (r.status != RowStatus.CONNECTING) {
                                // 48 dp icon + 12 dp spacing: the button starts under the title. A row that has only a text action (Vergeten, Loskoppelen) has 8 dp of touch padding around it, so that starts 8 dp earlier
                                val pill = r.status != RowStatus.CONNECTED
                                Box(Modifier.padding(start = if (pill) 60.dp else 52.dp)) { RowActions(r, actions, forget) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The always-available demo ergometer, shown below the real devices as the fallback. */
@Composable
fun DemoDeviceRow() {
    Card(color = Palette.field, radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlyphIcon(Glyph.ROWER, 24.dp, Palette.mute)
            Column(Modifier.weight(1f)) {
                Txt(stringResource(Res.string.dev_demo_name), 15, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.dev_fallback), size = 12)
            }
        }
    }
}
