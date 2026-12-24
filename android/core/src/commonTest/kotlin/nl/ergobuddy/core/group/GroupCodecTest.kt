package nl.ergobuddy.core.group

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GroupCodecTest {
    private val samples = listOf(
        GroupMessage.Presence(5, "Sanne", 1_000, ReadyChecks(true, true, false, true), null, 0),
        GroupMessage.Presence(1L shl 40, "Zoë 🚣", 0, ReadyChecks(), 99, 7),
        GroupMessage.Start(2, 123_456, testWorkout.fingerprint),
        GroupMessage.Start(3, null, 0),
        GroupMessage.Score(9, 4, 240_000, 230_000, 200_000, true),
        GroupMessage.Remove(4, id("abc-_9")),
        GroupMessage.End(4, 5),
        GroupMessage.Ping(1, 2),
        GroupMessage.Pong(1, 2, 3, 4),
    )

    @Test
    fun everyMessageSurvivesTheBytes() {
        samples.forEach {
            val bytes = GroupCodec.encode(it)
            assertEquals(it, GroupCodec.decode(bytes))
            assertEquals(true, bytes.size <= 64, "compact: ${bytes.size}")
        }
    }

    @Test
    fun truncatedExtendedAndUnknownAreRejected() {
        samples.forEach {
            val bytes = GroupCodec.encode(it)
            for (size in 0 until bytes.size) assertNull(GroupCodec.decode(bytes.copyOf(size)), "$it cut to $size")
            assertNull(GroupCodec.decode(bytes + 0))
        }
        assertNull(GroupCodec.decode(byteArrayOf(2, 7, 0, 0)), "newer version")
        assertNull(GroupCodec.decode(byteArrayOf(1, 99, 0)))
        assertNull(GroupCodec.decode(ByteArray(GroupCodec.MAX_BYTES + 1)))
    }

    @Test
    fun valuesOutsideTheirBoundsAreRejected() {
        fun rejected(m: GroupMessage) = assertNull(GroupCodec.decode(GroupCodec.encode(m)), "$m")
        rejected(GroupMessage.Score(1, GroupConfig.MAX_BLOCKS, 1, 1, 1, false))
        rejected(GroupMessage.Score(1, 0, 1_000, 2_000, 0, false))
        rejected(GroupMessage.Score(1, 0, 2_000, 1_000, 1_500, false))
        rejected(GroupMessage.Presence(1, "a".repeat(21), 0, ReadyChecks(), null, 0))
        rejected(GroupMessage.Presence(1, "a\nb", 0, ReadyChecks(), null, 0))
        rejected(GroupMessage.Presence(1, "  ", 0, ReadyChecks(), null, 0))
    }

    @Test
    fun randomBytesNeverCrash() {
        val random = Random(1)
        repeat(20_000) {
            val bytes = ByteArray(random.nextInt(2, 60)).also(random::nextBytes)
            bytes[0] = 1
            bytes[1] = random.nextInt(1, 8).toByte()
            GroupCodec.decode(bytes)
        }
    }

    @Test
    fun namesArePlainText() {
        assertEquals("Mark", GroupCodec.cleanName("  Mark\u202E\u0000\n "))
        assertEquals("<b>x</b>", GroupCodec.cleanName("<b>x</b>"), "shown as text, never interpreted")
        assertEquals(20, assertNotNull(GroupCodec.cleanName("x".repeat(50))).length)
        assertEquals("x".repeat(19), GroupCodec.cleanName("x".repeat(19) + "🚣"), "no half character")
        assertNull(GroupCodec.cleanName("\u200B\t"))
    }
}
