package nl.ergobuddy

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Checks on the Compose Resources strings file. (The spoken coach lines are in the template table in :core.) */
class MotivationStringsTest {
    private val xml = File("../shared/src/commonMain/composeResources/values/strings.xml").readText()

    @Test
    fun noEscapedApostrophesOrDoublePercent() {
        assertTrue(!xml.contains("\\'") && !xml.contains("%%"), "Compose Resources does not support \\' or %%")
    }
}
