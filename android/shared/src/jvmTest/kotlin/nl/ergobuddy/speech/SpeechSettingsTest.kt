package nl.ergobuddy.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SpeechSettingsTest {
    @Test
    fun defaultsAreSlowerThanNormalAndNormalPitch() {
        val s = SpeechSettings()
        assertEquals(0.9f, s.rate)
        assertEquals(1.0f, s.pitch)
        assertEquals(VoiceKind.RECORDED, s.voice)
        assertEquals(0, s.gapMs)
    }

    @Test
    fun absurdValuesAreRejected() {
        assertFailsWith<IllegalArgumentException> { SpeechSettings(rate = 2.7f) }
        assertFailsWith<IllegalArgumentException> { SpeechSettings(rate = 0.0f) }
    }
}
