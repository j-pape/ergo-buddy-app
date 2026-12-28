package nl.ergobuddy.core.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceNamesTest {
    private fun label(name: String?, kind: BleDeviceKind = BleDeviceKind.FTMS_ROWER) = DeviceNames.label(name, kind)

    @Test
    fun pm5NumberIsReadFromTheName() {
        for (name in listOf("PM5 430012345 Row", "PM5 430012345", "pm5  430012345  row", "  PM5 430012345 ")) {
            val l = label(name, BleDeviceKind.PM5)
            assertEquals(DeviceType.PM5, l.type, name)
            assertEquals("Concept2 PM5", l.title, name)
            assertEquals("430012345", l.number, name)
            assertNull(l.detailName, name)
        }
    }

    @Test
    fun pm5WithoutAReadableNumberShowsItsOwnName() {
        val l = label("PM5 Row", BleDeviceKind.PM5)
        assertEquals(DeviceType.PM5, l.type)
        assertNull(l.number)
        assertEquals("PM5 Row", l.detailName)
        assertEquals("PM5 12", label("PM5 12", BleDeviceKind.PM5).detailName, "a short digit run is not a monitor number")
    }

    @Test
    fun pm5WithAKindButNoNameHasNoNumberAndNoInventedName() {
        for (name in listOf(null, "", "   ")) {
            val l = label(name, BleDeviceKind.PM5)
            assertEquals(DeviceType.PM5, l.type)
            assertEquals("Concept2 PM5", l.title)
            assertNull(l.number)
            assertNull(l.detailName)
        }
    }

    @Test
    fun waterRowerShowsItsModelNameBelow() {
        for (name in listOf("S4 Comms 07", "s4 comms 07", "S4  COMMS 07", "S4Comms 07")) {
            val l = label(name)
            assertEquals(DeviceType.WATERROWER, l.type, name)
            assertEquals("WaterRower", l.title, name)
            assertNull(l.number, name)
            assertEquals(name.trim().replace(Regex("\\s+"), " "), l.detailName, name)
        }
        assertNull(label("WaterRower").detailName, "the title already says it")
    }

    @Test
    fun rp3NumberIsReadFromTheName() {
        for (name in listOf("RP3S-BLE_4172", "RP3S-BLE 4172", "rp3s-ble_4172", "RP3 4172", "RP3S-BLE_4172 ")) {
            val l = label(name)
            assertEquals(DeviceType.RP3, l.type, name)
            assertEquals("RP3", l.title, name)
            assertEquals("4172", l.number, name)
        }
        val without = label("RP3S-BLE")
        assertEquals(DeviceType.RP3, without.type)
        assertNull(without.number)
        assertEquals("RP3S-BLE", without.detailName)
    }

    @Test
    fun unknownMachinesKeepTheirOwnName() {
        val l = label("Technogym  SkillRow ")
        assertEquals(DeviceType.MACHINE, l.type)
        assertEquals("Technogym SkillRow", l.title)
        assertNull(l.number)
        assertNull(l.detailName)
    }

    @Test
    fun missingNamesGiveNoTitle() {
        for (name in listOf(null, "", "  ")) {
            val l = label(name)
            assertEquals(DeviceType.MACHINE, l.type)
            assertNull(l.title)
        }
    }

    @Test
    fun strapsAreDecidedByTheKindAndKeepTheirName() {
        val l = label("HRM600:315044", BleDeviceKind.HEART_RATE)
        assertEquals(DeviceType.STRAP, l.type)
        assertEquals("HRM600:315044", l.title)
        assertNull(label("PM5 430012345", BleDeviceKind.HEART_RATE).number, "a strap never gets a machine number")
        assertNull(label(null, BleDeviceKind.HEART_RATE).title)
    }

    @Test
    fun theNameOfAScannedAddressIsNotMistakenForANumber() {
        val l = label("AA:BB:CC:DD:EE:FF")
        assertEquals(DeviceType.MACHINE, l.type)
        assertEquals("AA:BB:CC:DD:EE:FF", l.title)
        assertNull(l.number)
    }
}
