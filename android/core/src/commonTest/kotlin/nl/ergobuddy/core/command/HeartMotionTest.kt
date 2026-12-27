package nl.ergobuddy.core.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeartMotionTest {
    @Test fun `a lost heart jumps and settles`() {
        assertTrue(HeartMotion.scale(HeartMotion.LOSS_MS / 2) > 1.3f)
        assertEquals(1f, HeartMotion.scale(HeartMotion.LOSS_MS))
        assertEquals(1f, HeartMotion.scale(-1))
        assertEquals(0f, HeartMotion.tilt(HeartMotion.LOSS_MS + 100))
        assertNull(HeartMotion.pieces(5_000))
    }
}
