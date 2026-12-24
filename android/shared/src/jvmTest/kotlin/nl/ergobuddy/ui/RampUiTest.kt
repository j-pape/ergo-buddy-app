package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import nl.ergobuddy.ui.components.FtpOfferCard
import nl.ergobuddy.ui.workout.StopDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class RampUiTest : ViewModelTestBase() {
    private fun UiHarness.has(prefix: String) = nodes().any { n -> texts(n).any { it.startsWith(prefix) } }

    @Test fun theRampResultCardExplainsTheNumberAsSeventyFivePercentOfTheBestMinute() {
        val h = UiHarness { FtpOfferCard(196, null, false, {}, rampBased = true) }
        try {
            h.frames(30)
            assertTrue(h.has("75 procent van je beste minuut"), "ramp wording")
            assertTrue(!h.has("Gemiddeld vermogen van de test maal 0,95"), "not the 20 minute wording")
        } finally { h.close() }
    }

    @Test fun theTwentyMinuteResultCardKeepsPointNineFive() {
        val h = UiHarness { FtpOfferCard(190, null, false, {}) }
        try {
            h.frames(30)
            assertTrue(h.has("Gemiddeld vermogen van de test maal 0,95"))
            assertTrue(!h.has("75 procent"))
        } finally { h.close() }
    }

    @Test fun theSaveCardAsksForConfirmationFarFromTheKnownFtpAndSavesOnlyAfterwards() {
        var saved: Int? = null
        val h = UiHarness { FtpOfferCard(300, 200, true, { saved = it }, rampBased = true) }
        try {
            h.frames(30)
            assertTrue(h.has("minder betrouwbaar"))
            h.click(assertNotNull(h.findText("Opslaan in profiel")))
            assertNull(saved, "not saved yet: 50 % away from the known FTP")
            assertTrue(h.has("Veel anders dan je huidige FTP"))
            h.click(assertNotNull(h.findText("Ja, opslaan")))
            assertEquals(300, saved)
        } finally { h.close() }
    }

    @Test fun theStopDialogDuringTheRampSaysTheResultIsLostAndOffersTheButton() {
        var ended = 0
        var stopped = 0
        val h = UiHarness { StopDialog(inRamp = true, onContinue = {}, onEndRamp = { ended++ }, onKeep = { stopped++ }, onDiscard = {}) }
        try {
            h.frames(30)
            assertTrue(h.has("Als je nu stopt, vervalt de uitkomst"))
            assertNotNull(h.findText("Bewaren zonder uitkomst"))
            h.click(assertNotNull(h.findText("Ik kan niet meer")))
            assertEquals(1, ended)
            assertEquals(0, stopped)
        } finally { h.close() }
    }

    @Test fun theStopDialogOutsideTheRampIsTheNormalOne() {
        val h = UiHarness { StopDialog(inRamp = false, onContinue = {}, onEndRamp = {}, onKeep = {}, onDiscard = {}) }
        try {
            h.frames(30)
            assertNull(h.findText("Ik kan niet meer"))
            assertNull(h.findText("Bewaren zonder uitkomst"))
            assertNotNull(h.findText("Bewaren"))
            assertNotNull(h.findText("Weggooien"))
        } finally { h.close() }
    }
}
