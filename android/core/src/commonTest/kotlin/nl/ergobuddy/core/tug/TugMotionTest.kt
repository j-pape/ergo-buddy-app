package nl.ergobuddy.core.tug

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TugMotionTest {
    private val j = FloatArray(TugMotion.JOINTS)

    private fun length(a: Int, b: Int) = hypot((j[a] - j[b]).toDouble(), (j[a + 1] - j[b + 1]).toDouble())

    private fun pose(pull: Double, strain: Double = 0.5, ease: Double = 0.0, fall: Double = 0.0, far: Double = TugMotion.STANCE_FAR, near: Double = TugMotion.STANCE_NEAR) =
        TugMotion.pose(pull, strain, ease, fall, far, 0.0, near, 0.0, TugMotion.ROPE_HEIGHT, j)

    @Test fun `the bones keep their length in every pose`() {
        for (step in 0..100) {
            for (fall in listOf(0.0, 0.5, 1.0)) {
                pose(TugMotion.pull(step / 100.0), fall = fall, far = -8.0 + step * 0.2, near = 6.0 + step * 0.2)
                assertEquals(TugMotion.THIGH, length(TugMotion.HIP, TugMotion.KNEE_NEAR), 0.01)
                assertEquals(TugMotion.SHIN, length(TugMotion.KNEE_NEAR, TugMotion.FOOT_NEAR), 0.01)
                assertEquals(TugMotion.THIGH, length(TugMotion.HIP, TugMotion.KNEE_FAR), 0.01)
                assertEquals(TugMotion.TORSO, length(TugMotion.HIP, TugMotion.SHOULDER), 0.01)
                assertEquals(TugMotion.UPPER, length(TugMotion.SHOULDER, TugMotion.ELBOW), 0.01)
            }
        }
    }

    @Test fun `braced the figure leans back with the rope just above the hips and bent knees`() {
        for (step in 0..50) {
            pose(TugMotion.pull(step / 50.0))
            assertTrue(j[TugMotion.SHOULDER] < j[TugMotion.HIP], "shoulders behind the hips")
            assertTrue(j[TugMotion.FOOT_NEAR] > j[TugMotion.HIP] + 10, "heels ahead of the hips")
            val above = j[TugMotion.HIP + 1] - j[TugMotion.HAND + 1]
            assertTrue(above in 3f..14f, "rope $above above the hip")
            assertEquals(-TugMotion.ROPE_HEIGHT.toFloat(), j[TugMotion.HAND + 1], 0.01f)
            assertEquals(TugMotion.FORE, length(TugMotion.ELBOW, TugMotion.HAND), 0.6)
            assertTrue(length(TugMotion.HIP, TugMotion.FOOT_NEAR) < TugMotion.THIGH + TugMotion.SHIN - 0.2, "knee bent")
        }
    }

    @Test fun `a pull jerks the rope in and lays the back further back`() {
        pose(0.0)
        val hand = j[TugMotion.HAND]
        val shoulder = j[TugMotion.SHOULDER]
        pose(1.0)
        assertTrue(j[TugMotion.HAND] < hand - 8)
        assertTrue(j[TugMotion.SHOULDER] < shoulder - 4)
        assertEquals(0.0, TugMotion.pull(0.0), 1e-9)
        assertEquals(1.0, TugMotion.pull(0.35), 1e-9)
        assertEquals(TugMotion.pull(0.2), TugMotion.pull(3.2), 1e-9)
    }

    @Test fun `a new stroke starts the drive and without a rate the figure comes to rest`() {
        val stroke = TugStroke()
        stroke.advance(0.1, 4, 24)
        assertEquals(1.0, stroke.phase)
        stroke.advance(0.1, 5, 24)
        assertEquals(0.0, stroke.phase)
        stroke.advance(0.5, 5, 24)
        assertEquals(0.2, stroke.phase, 1e-9)
        repeat(100) { stroke.advance(0.1, 5, 0) }
        assertEquals(1.0, stroke.phase)
    }

    @Test fun `feet stand still while the body stands or moves a little`() {
        val feet = TugFooting(1.0)
        feet.advance(0.02, 100.0, 1.0)
        val far = feet.world(0)
        val near = feet.world(1)
        for (n in 0 until 200) feet.advance(0.02, 100.0 + if (n % 2 == 0) 4.0 else -4.0, 1.0)
        assertEquals(far, feet.world(0))
        assertEquals(near, feet.world(1))
        assertTrue(!feet.slipping)
    }

    @Test fun `a team that wins rope steps back one foot at a time and does not slide`() {
        val feet = TugFooting(1.0)
        var body = 100.0
        feet.advance(0.02, body, 1.0)
        var stepped = 0
        var last = doubleArrayOf(feet.world(0), feet.world(1))
        repeat(300) {
            body -= 0.2
            feet.advance(0.02, body, 1.0)
            assertTrue(!feet.slipping)
            assertTrue(feet.lift(0) == 0.0 || feet.lift(1) == 0.0, "both feet in the air")
            for (i in 0..1) if (feet.world(i) != last[i]) stepped++
            last = doubleArrayOf(feet.world(0), feet.world(1))
        }
        assertTrue(stepped in 6..30, "$stepped steps")
        assertTrue(abs(feet.footAt(1, body) - TugMotion.STANCE_NEAR) < 12)
    }

    @Test fun `a team that is pulled slides with its heels, on both sides`() {
        for (forward in listOf(1.0, -1.0)) {
            val feet = TugFooting(forward)
            var body = 200.0
            feet.advance(0.02, body, 0.6)
            var slid = false
            repeat(100) {
                body += forward * 0.5
                feet.advance(0.02, body, 0.6)
                slid = slid || feet.slipping
            }
            assertTrue(slid)
            assertTrue(abs(feet.footAt(1, body) - TugMotion.STANCE_NEAR) <= 8.0)
        }
    }
}
