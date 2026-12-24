package nl.ergobuddy.ios

import nl.ergobuddy.core.ble.GattPlans
import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.erg.ErgConnState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Kotlin side of the Bluetooth bridge, with a fake backend instead of CoreBluetooth. They compile on Linux (`:shared:compileTestKotlinIosSimulatorArm64`) and run in a
 * simulator on a Mac (`:shared:iosSimulatorArm64Test`); they have not been run yet.
 */
class IosBleTest {
    private val backend = FakeBleBackend()

    @BeforeTest fun install() { BleBridge.backend = backend }
    @AfterTest fun uninstall() { BleBridge.backend = null }

    private val address = "11111111-2222-3333-4444-555555555555"

    @Test fun aScanKeepsOnlyRecognisedDevices() {
        val scanner = IosScanner(clock = { 1_000L })
        scanner.start(30_000)
        assertTrue(backend.scanning, "the scan did not start")
        assertEquals(ErgConnState.Scanning, scanner.state.value)
        IosBle.found(address, "S4 Comms", -50, listOf(GattPlans.ROWER_DATA.replace("2ad1", "1826"))) // the FTMS service
        IosBle.found("other", "Some speaker", -40, listOf("0000110b-0000-1000-8000-00805f9b34fb"))
        IosBle.found("strap", "Polar H10 7E2A1C", -60, listOf("0000180d-0000-1000-8000-00805f9b34fb"))
        val kinds = scanner.results.value.associate { it.address to it.kind }
        assertEquals(mapOf(address to BleDeviceKind.FTMS_ROWER, "strap" to BleDeviceKind.HEART_RATE), kinds)
        scanner.stop()
        assertEquals(false, backend.scanning)
    }

    @Test fun aDeniedPermissionBlocksTheScanAndTheConnection() {
        backend.authorization = 2
        val scanner = IosScanner(clock = { 1_000L })
        scanner.start(30_000)
        assertEquals(ErgConnState.NoPermission, scanner.state.value)
        assertEquals(false, backend.scanning)
    }

    @Test fun bluetoothSwitchedOffIsReported() {
        backend.state = 4
        val scanner = IosScanner(clock = { 1_000L })
        scanner.start(30_000)
        assertEquals(ErgConnState.BluetoothOff, scanner.state.value)
    }

    @Test fun aWaterRowerConnectsThroughTheSetupPlan() {
        val source = IosErgometerSource(address, "S4 Comms", ErgDeviceKind.FTMS_ROWER)
        source.connect()
        assertEquals(listOf(address), backend.connects)
        assertEquals(ErgConnState.Connecting, source.state.value)
        // CoreBluetooth reports the characteristics: the plan asks for notifications on the rower data
        IosBle.ready(address, listOf(GattPlans.ROWER_DATA))
        assertTrue(backend.operations.any { it.first == 2 && it.second == GattPlans.ROWER_DATA }, "no notification requested: ${backend.operations}")
        IosBle.opDone(address, 2, GattPlans.ROWER_DATA, true, 0)
        assertTrue(source.state.value is ErgConnState.Connected, "state ${source.state.value}")
        source.disconnect()
        assertEquals(listOf(address), backend.cancels)
        assertEquals(ErgConnState.Idle, source.state.value)
    }

    @Test fun aLostLinkIsRequestedAgainAtOnce() {
        val source = IosErgometerSource(address, "S4 Comms", ErgDeviceKind.FTMS_ROWER)
        source.connect()
        IosBle.ready(address, listOf(GattPlans.ROWER_DATA))
        IosBle.opDone(address, 2, GattPlans.ROWER_DATA, true, 0)
        IosBle.down(address, 1L, 0, 0)
        assertTrue(source.state.value is ErgConnState.Reconnecting, "state ${source.state.value}")
        assertEquals(listOf(address, address), backend.connects, "the connect request must be made again at once, not after a timer")
        source.disconnect()
    }

    @Test fun aStrapThatLacksTheHeartRateServiceFails() {
        val strap = IosHeartRateSource("strap", "Polar H10")
        strap.connect()
        IosBle.ready("strap", listOf("00002a00-0000-1000-8000-00805f9b34fb"))
        assertTrue(strap.state.value is ErgConnState.Failed, "state ${strap.state.value}")
    }
}
