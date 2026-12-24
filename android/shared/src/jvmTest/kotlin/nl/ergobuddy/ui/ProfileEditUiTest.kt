package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.settings.ProfilePage
import nl.ergobuddy.ui.theme.ErgoTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Interaction test on the real profile page in the headless Compose Desktop scene: open the FTP editor, type, save. It finds nodes through the
 * semantics tree and sends pointer and key events to the scene (no extra test dependency).
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class ProfileEditUiTest : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, createdAt = 1, onboardingDone = true)

    private fun page(shown: UserProfile = profile, onSave: ((UserProfile) -> UserProfile) -> Unit): UiHarness = UiHarness {
        // these tests type watts; typing a split is in WattOrSplitTest
        androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.components.LocalPowerDisplay provides nl.ergobuddy.ui.components.PowerDisplayControl(nl.ergobuddy.core.present.PowerDisplay.WATT)) {
            ProfilePage(shown, 2026, landscape = false, onSave = onSave, onFtpTest = {}, onBack = {})
        }
    }

    private fun typeInto(h: UiHarness, text: String) {
        val field = assertNotNull(h.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null }, "the dialog has an input field")
        h.click(field)
        h.type(text)
        val now = h.nodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text }
        assertEquals(text, now, "the field shows what was typed; focused=${h.nodes().filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }.map { it.config.getOrNull(SemanticsProperties.Focused) }}")
    }

    @Test
    fun typingTwoHundredInTheFtpEditorSavesTwoHundred() {
        var saved: UserProfile? = null
        val h = page { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("Of typ je FTP in"), "the FTP card offers typing the FTP"))
            typeInto(h, "200")
            assertNull(h.nodes().firstOrNull { h.texts(it).any { t -> t.startsWith("Kies een waarde tussen 40 en 800") } }, "no error for 200")
            h.click(assertNotNull(h.findText("Opslaan")))
            assertEquals(200, saved?.ftpW)
            assertNull(saved?.ftpTestedAt)
        } finally { h.close() }
    }

    @Test
    fun anOutOfRangeFtpShowsTheErrorAndCannotBeSaved() {
        var saved: UserProfile? = null
        val h = page { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("Of typ je FTP in")))
            typeInto(h, "900")
            assertNotNull(h.nodes().firstOrNull { h.texts(it).any { t -> t.startsWith("Kies een waarde tussen 40 en 800") } }, "error shown for 900")
            h.findText("Opslaan")?.let { h.click(it) }
            assertNull(saved, "nothing is saved")
        } finally { h.close() }
    }

    @Test
    fun typingInANumberEditorReplacesTheOldValue() {
        var saved: UserProfile? = null
        val h = page { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("184 cm")))
            val field = assertNotNull(h.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null })
            h.click(field)
            h.type("190")
            assertEquals("190", h.nodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text }, "the old 184 is replaced, not extended")
            h.click(assertNotNull(h.findText("Opslaan")))
            assertEquals(190, saved?.heightCm)
        } finally { h.close() }
    }

    @Test
    fun theHeightCanBeCleared() {
        var saved: UserProfile? = null
        val h = page { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("184 cm")))
            val field = assertNotNull(h.nodes().firstOrNull { it.config.getOrNull(SemanticsActions.SetText) != null })
            field.config.getOrNull(SemanticsActions.SetText)!!.action!!.invoke(AnnotatedString(""))
            h.frames(10)
            h.click(assertNotNull(h.findText("Opslaan")))
            assertNotNull(saved)
            assertNull(saved?.heightCm)
        } finally { h.close() }
    }

    @Test
    fun withoutAHeightThePageSaysSoAndOneCanBeFilledIn() {
        var saved: UserProfile? = null
        val none = profile.copy(heightCm = null)
        val h = page(none) { change -> saved = change(none) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("niet ingevuld")))
            typeInto(h, "186")
            h.click(assertNotNull(h.findText("Opslaan")))
            assertEquals(186, saved?.heightCm)
        } finally { h.close() }
    }

    @Test
    fun theWeightEditorAcceptsADecimalCommaAndRejectsNonsense() {
        var saved: UserProfile? = null
        val h = page { change -> saved = change(profile) }
        try {
            h.frames(40)
            h.click(assertNotNull(h.findText("78 kg")))
            h.click(assertNotNull(h.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null }))
            h.type("781")
            assertTrue(h.nodes().any { h.texts(it).any { t -> t.startsWith("Kies een waarde tussen 30 en 250") } })
        } finally { h.close() }
        val h2 = page { change -> saved = change(profile) }
        try {
            h2.frames(40)
            h2.click(assertNotNull(h2.findText("78 kg")))
            h2.click(assertNotNull(h2.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null }))
            h2.type("80,5")
            assertEquals("80,5", h2.nodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text })
            h2.click(assertNotNull(h2.findText("Opslaan")))
            assertEquals(80.5, saved?.weightKg)
        } finally { h2.close() }
    }
}
