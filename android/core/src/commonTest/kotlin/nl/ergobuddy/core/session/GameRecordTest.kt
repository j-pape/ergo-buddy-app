package nl.ergobuddy.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GameRecordTest {
    @Test fun aTypeAndAVersionMakeAGameRecordAndTheTextStaysAsItIs() {
        val text = """{"type":"race","v":1,"course":"2000","times":[1,2,3]}"""
        val r = GameRecord.parse(text)!!
        assertEquals("race", r.type)
        assertEquals(1, r.version)
        assertEquals(text, r.json)
    }

    @Test fun anyOtherTypeIsKeptToo() {
        assertNotNull(GameRecord.parse("""{"type":"slingshot","v":7,"x":{"y":[null]}}"""))
        assertNotNull(GameRecord.parse("""{"type":"bingo-2","v":1}"""))
    }

    @Test fun whatIsNotAGameRecordIsRefused() {
        for (bad in listOf(
            "", "null", "[]", "{}", """{"type":"race"}""", """{"v":1}""", """{"type":"race","v":0}""", """{"type":"race","v":"1"}""", """{"type":1,"v":1}""",
            """{"type":"Race","v":1}""", """{"type":"","v":1}""", """{"type":"race","v":1""", """{"type":"a-very-long-type-name-that-is-too-long","v":1}""",
        )) assertNull(GameRecord.parse(bad), bad)
        assertNull(GameRecord.parse("""{"type":"race","v":1,"pad":"${"x".repeat(GameRecord.MAX_CHARS)}"}"""))
    }
}
