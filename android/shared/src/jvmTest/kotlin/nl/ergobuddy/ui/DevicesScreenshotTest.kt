package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.devices.DeviceActions
import nl.ergobuddy.ui.devices.DeviceRowUi
import nl.ergobuddy.ui.devices.DeviceRows
import nl.ergobuddy.ui.devices.RowStatus
import nl.ergobuddy.ui.theme.Palette
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test

/** Pictures of the device rows with their friendly names and icons: two PM5s under each other, a long name, and large text. The numbers are invented. */
class DevicesScreenshotTest : ViewModelTestBase() {
    private fun row(address: String, name: String, kind: BleDeviceKind, status: RowStatus, remembered: Boolean = false) = DeviceRowUi(address, name, kind, status, remembered, null, null)

    private val found = listOf(
        row("AA:01", "PM5 430012345 Row", BleDeviceKind.PM5, RowStatus.NEARBY),
        row("AA:02", "PM5 430012389 Row", BleDeviceKind.PM5, RowStatus.NEARBY),
        row("AA:03", "RP3S-BLE_4172", BleDeviceKind.FTMS_ROWER, RowStatus.NEARBY),
        row("AA:04", "Technogym SkillRow Premium Edition", BleDeviceKind.FTMS_ROWER, RowStatus.NEARBY),
    )
    private val paired = listOf(
        row("BB:01", "PM5 430247615 Row", BleDeviceKind.PM5, RowStatus.CONNECTED, true),
        row("BB:02", "S4 Comms 07", BleDeviceKind.FTMS_ROWER, RowStatus.KNOWN, true),
        row("BB:03", "HRM600:315044", BleDeviceKind.HEART_RATE, RowStatus.KNOWN, true),
    )

    private fun page(landscape: Boolean, rows: List<List<DeviceRowUi>>): @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(Palette.bg).windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing).padding(horizontal = 16.dp, vertical = 14.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                Txt("Apparaten", 26, weight = FontWeight.Bold)
                Muted("Gekoppelde roeiers en hartslagbanden.", size = 13)
                for (list in rows) DeviceRows(list, DeviceActions(), forget = true)
            }
        }
    }

    @Test
    fun deviceRowsOnThePhone() {
        for (landscape in listOf(false, true)) {
            ReferencePhone.shot(ReferencePhone.dir, "devices-found", landscape, content = page(landscape, listOf(found)))
            ReferencePhone.shot(ReferencePhone.dir, "devices-paired", landscape, content = page(landscape, listOf(paired)))
        }
        ReferencePhone.shot(ReferencePhone.dir, "devices-large-text", false, fontScale = 2f, content = page(false, listOf(listOf(found[0], found[3], paired[1]))))
        ReferencePhone.shot(ReferencePhone.dir, "devices-large-text", true, fontScale = 2f, content = page(true, listOf(listOf(found[0], found[3], paired[1]))))
    }
}
