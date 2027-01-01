package nl.ergobuddy.core.language

import kotlin.test.Test
import kotlin.test.assertEquals

class DecimalTextTest {
    @Test
    fun aDutchNumberHasAComma() {
        assertEquals("6,9", decimalText(69, Language.DUTCH))
        assertEquals("0,4", decimalText(4, Language.DUTCH))
        assertEquals("120,0", decimalText(1200, Language.DUTCH))
    }
}
