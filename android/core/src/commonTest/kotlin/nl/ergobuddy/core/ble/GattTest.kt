package nl.ergobuddy.core.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GattTest {
    private val a = GattStep.Read("a")
    private val b = GattStep.Notify("b")
    private val c = GattStep.Write("c", byteArrayOf(1))

    @Test
    fun runsOneStepAtATime() {
        val started = ArrayList<String>()
        var drained = 0
        val q = GattQueue(start = { started.add(it.uuid); true }, onDrained = { drained++ })
        q.enqueueAll(listOf(a, b, c), 0)
        assertEquals(listOf("a"), started)
        // a callback of the wrong kind or uuid is ignored
        assertFalse(q.complete(GattStepKind.WRITE, "a", true, 1))
        assertFalse(q.complete(GattStepKind.READ, "zzz", true, 1))
        assertTrue(q.complete(GattStepKind.READ, "a", true, 1))
        assertEquals(listOf("a", "b"), started)
        assertTrue(q.complete(GattStepKind.NOTIFY, "b", true, 2))
        assertTrue(q.complete(GattStepKind.WRITE, "c", true, 3))
        assertEquals(1, drained)
        assertTrue(q.isIdle)
    }

    @Test
    fun timeoutCountsAsFailedAndMovesOn() {
        val failed = ArrayList<String>()
        val started = ArrayList<String>()
        val q = GattQueue(start = { started.add(it.uuid); true }, timeoutMs = 5000, onFailed = { s, why -> failed.add("${s.uuid}:$why") })
        q.enqueueAll(listOf(a, b), 0)
        q.tick(4999)
        assertEquals(listOf("a"), started)
        q.tick(5000)
        assertEquals(listOf("a:no response"), failed)
        assertEquals(listOf("a", "b"), started)
    }

    @Test
    fun stepThatCannotStartIsSkipped() {
        val failed = ArrayList<String>()
        val q = GattQueue(start = { it.uuid != "a" }, onFailed = { s, why -> failed.add("${s.uuid}:$why") })
        q.enqueueAll(listOf(a, b), 0)
        assertEquals(listOf("a:could not start"), failed)
        assertEquals("b", q.inFlight!!.uuid)
    }

    @Test
    fun clearForgetsEverything() {
        val q = GattQueue(start = { true })
        q.enqueueAll(listOf(a, b), 0)
        q.clear()
        assertTrue(q.isIdle)
        assertFalse(q.complete(GattStepKind.READ, "a", true, 1))
    }

    @Test
    fun ftmsPlanOnlyEnablesNotifications() {
        val plan = GattPlans.ftms { it == GattPlans.ROWER_DATA }
        assertEquals(listOf<GattStep>(GattStep.Notify(GattPlans.ROWER_DATA)), plan.steps)
        assertTrue(plan.steps.none { it is GattStep.Write })
        assertEquals(SetupError.NO_ROWER_DATA, GattPlans.ftms { false }.error)
    }

    @Test
    fun pm5Plan() {
        val all = setOf(GattPlans.PM5_MULTIPLEXED, GattPlans.PM5_FIRMWARE, GattPlans.PM5_SAMPLE_RATE)
        val plan = GattPlans.pm5 { it in all }
        assertEquals(listOf("read", "write", "read", "notify"), plan.steps.map { it.kind.name.lowercase() })
        assertFalse(plan.forceCurve)
        assertEquals(SetupError.NOT_PM5, GattPlans.pm5 { false }.error)
    }

    @Test
    fun heartRatePlan() {
        assertEquals(listOf<GattStep>(GattStep.Notify(GattPlans.HEART_RATE_MEASUREMENT)), GattPlans.heartRate { true }.steps)
        assertEquals(SetupError.NO_HEART_RATE, GattPlans.heartRate { false }.error)
    }
}
