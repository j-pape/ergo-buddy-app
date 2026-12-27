package nl.ergobuddy.core.command

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SergeantMotionTest {
    private fun pose(mood: CommandMood, since: Long, clock: Long = 1_000, still: Boolean = false) =
        FloatArray(SergeantMotion.SIZE).also { SergeantMotion.pose(mood, since, clock, still, it) }

    @Test fun `he calls with the megaphone and then waits`() {
        val calling = pose(CommandMood.ORDER, 500)
        assertTrue(calling[SergeantMotion.MOUTH] > 0.3f)
        assertEquals(1f, calling[SergeantMotion.MEGAPHONE])
        val waiting = pose(CommandMood.ORDER, SergeantMotion.CALL_MS + 500)
        assertEquals(0f, waiting[SergeantMotion.MOUTH], 0.001f)
        assertTrue(waiting[SergeantMotion.HAND_Y] > calling[SergeantMotion.HAND_Y])
    }

    @Test fun `every verdict has its own face`() {
        assertEquals(1f, pose(CommandMood.DONE, 2_000)[SergeantMotion.THUMB])
        assertEquals(0f, pose(CommandMood.HEARD, 2_000)[SergeantMotion.THUMB])
        assertTrue(pose(CommandMood.HEARD, 300)[SergeantMotion.HEAD_Y] > 3f)
        assertEquals(1f, pose(CommandMood.FOOLED, 2_000)[SergeantMotion.TEARS])
        assertEquals(-1f, pose(CommandMood.MISSED, 2_000)[SergeantMotion.SMILE])
    }

    @Test fun `laughing he bends his knees and slaps one`() {
        val heights = (0L..900L step 30).map { pose(CommandMood.FOOLED, 2_000 + it)[SergeantMotion.HAND_Y] }
        assertTrue(heights.max() > 195f && heights.min() < 185f, "$heights")
        assertTrue(pose(CommandMood.FOOLED, 2_000)[SergeantMotion.CROUCH] > 0f)
        assertEquals(0f, pose(CommandMood.ORDER, 500)[SergeantMotion.CROUCH])
    }

    @Test fun `in rest he blinks and blows his whistle`() {
        assertEquals(1f, pose(CommandMood.MEASURING, 0, SergeantMotion.BLINK_EVERY_MS)[SergeantMotion.LIDS])
        assertEquals(0f, pose(CommandMood.MEASURING, 0, 1_000)[SergeantMotion.LIDS])
        val blowing = SergeantMotion.WHISTLE_EVERY_MS - SergeantMotion.WHISTLE_MS / 2
        assertEquals(1f, pose(CommandMood.MEASURING, 0, blowing)[SergeantMotion.WHISTLE])
    }

    @Test fun `still means nothing moves by itself`() {
        for (mood in CommandMood.entries) {
            val a = pose(mood, 100, 100, still = true)
            val b = pose(mood, 7_900, 8_200, still = true)
            assertTrue(a.contentEquals(b), mood.name)
        }
    }

    @Test fun `changes of mood move and never jump`() {
        val animator = SergeantAnimator()
        var clock = 0L
        val last = FloatArray(SergeantMotion.SIZE)
        animator.update(CommandMood.MEASURING, 0, clock, false).copyInto(last)
        for (mood in listOf(CommandMood.ORDER, CommandMood.DONE, CommandMood.ORDER, CommandMood.FOOLED, CommandMood.MEASURING)) {
            val since = clock
            repeat(150) {
                clock += 16
                val now = animator.update(mood, since, clock, false)
                assertTrue(abs(now[SergeantMotion.HAND_Y] - last[SergeantMotion.HAND_Y]) < 9f, "$mood hand ${now[SergeantMotion.HAND_Y]}")
                assertTrue(abs(now[SergeantMotion.LAUGH] - last[SergeantMotion.LAUGH]) < 0.15f, "$mood laugh")
                assertTrue(abs(now[SergeantMotion.HEAD_Y] - last[SergeantMotion.HEAD_Y]) < 3f, "$mood head")
                now.copyInto(last)
            }
        }
    }

    @Test fun `the meters have the normal in the middle`() {
        assertEquals(0f, CommandMeters.rate(24.0, 24.0))
        assertEquals(1f, CommandMeters.rate(40.0, 24.0))
        assertTrue(CommandMeters.rate(27.0, 24.0)!! in 0.3f..0.6f)
        assertTrue(CommandMeters.power(1.25 * 200, 200.0)!! in 0.5f..0.7f)
        assertTrue(CommandMeters.power(0.85 * 200, 200.0)!! in -0.4f..-0.3f)
        assertNull(CommandMeters.power(null, 200.0))
        assertNull(CommandMeters.rate(24.0, null))
    }
}
