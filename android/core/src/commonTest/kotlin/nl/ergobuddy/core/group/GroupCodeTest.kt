package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GroupCodeTest {
    @Test
    fun aTypedPastedOrOpenedCodeIsRead() {
        listOf(
            "ABCD2345", "abcd 2345", " abcd-2345 ", "https://ergo-buddy.nl/groep#ABCD2345", "ergo-buddy.nl/groep#abcd2345",
            "https://www.ergo-buddy.nl/groep/#ABCD2345",
        ).forEach { assertEquals("ABCD2345", GroupCode.parse(it), it) }
        assertEquals("ABCD 2345", GroupCode.spaced("ABCD2345"))
    }

    @Test
    fun anythingElseIsRefused() {
        listOf(
            "", "ABCD234", "ABCD23456", "ABCD234O", "https://example.com/groep#ABCD2345", "https://ergo-buddy.nl/w/ABCD2345",
            "https://ergo-buddy.nl.example.com/groep#ABCD2345",
        ).forEach { assertNull(GroupCode.parse(it), it) }
    }

    @Test
    fun aCodeOfDigitsIsReadAndSpacedLikeTheOldOnes() {
        listOf("23456789", "2345 6789", " 2345-6789 ", "https://ergo-buddy.nl/groep#23456789").forEach { assertEquals("23456789", GroupCode.parse(it), it) }
        assertEquals("2345 6789", GroupCode.spaced("23456789"))
        // a digit code with a digit that is not in the alphabet (0 and 1) is no code
        assertNull(GroupCode.parse("23456781"))
        assertNull(GroupCode.parse("2345 678"))
    }
}
