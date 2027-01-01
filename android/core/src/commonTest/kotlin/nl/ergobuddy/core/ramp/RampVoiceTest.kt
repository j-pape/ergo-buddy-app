package nl.ergobuddy.core.ramp

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RampVoiceTest {
    private val clips = VoiceTemplates.of(Language.DUTCH).requiredClips().keys

    @Test fun aStepIsSpokenWithItsNumberAndWatts() {
        val u = VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.StepStart(7, 150, spoken = true))!!
        assertEquals("Stap zeven honderdvijftig watt.", u.text)
        assertTrue(u.clipIds!!.all { it in clips }, "every piece has a recorded clip")
    }

    @Test fun aSkippedStepIsSilent() = assertNull(VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.StepStart(2, 100, spoken = false)))

    @Test fun theOtherCuesAreShortSentencesWithClips() {
        val cues = listOf(RampCue.Warning, RampCue.Easier, RampCue.RampEnded(RampEndReason.BUTTON), RampCue.RampEnded(RampEndReason.NO_DATA), RampCue.RampEnded(RampEndReason.LINK_LOST), RampCue.CooldownStart)
        for (c in cues) {
            val u = VoiceTemplates.of(Language.DUTCH).composeRamp(c)!!
            assertTrue(u.text.length < 60, u.text)
            assertTrue(u.clipIds!!.all { it in clips }, u.text)
        }
        assertEquals("De verbinding viel weg. Je FTP kan hoger zijn.", VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.RampEnded(RampEndReason.LINK_LOST))!!.text)
        assertEquals("De verbinding viel weg. Er is geen uitkomst.", VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.RampEnded(RampEndReason.NO_DATA))!!.text)
        assertEquals("Roei nu rustig uit.", VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.CooldownStart)!!.text)
    }

    @Test fun stepsAboveTheNumberClipsFallBackToTheDeviceVoiceForTheWholeSentence() {
        val u = VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.StepStart(5, 480, spoken = true))!!
        assertNull(u.clipIds)
    }
}
