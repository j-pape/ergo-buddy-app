package nl.ergobuddy.ui

import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.onboarding.ProfileDraft.DraftField
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileDraftTest {
    private val ok = ProfileDraft(name = "Sanne", birthYear = "1986", weightKg = "78,5", ftpKnown = true)

    @Test fun aNewUserStartsOnNotYet() {
        assertFalse(ProfileDraft().ftpKnown)
        assertTrue(ProfileDraft(name = "Sanne", birthYear = "1986", weightKg = "78,5").powerErrors().isEmpty())
    }

    @Test fun validAboutHasNoErrors() = assertTrue(ok.aboutErrors(2026).isEmpty())

    @Test fun aboutErrors() {
        // the name is optional
        assertEquals(setOf(DraftField.BIRTH_YEAR, DraftField.WEIGHT), ProfileDraft().aboutErrors(2026))
        assertEquals(setOf(DraftField.BIRTH_YEAR), ok.copy(birthYear = "2024").aboutErrors(2026))
        assertEquals(setOf(DraftField.WEIGHT), ok.copy(weightKg = "7").aboutErrors(2026))
    }

    @Test fun aProfileWithoutANameIsValidAndStoresAnEmptyName() {
        val blank = ok.copy(name = "  ")
        assertTrue(blank.aboutErrors(2026).isEmpty())
        assertEquals("", blank.toProfile(2026, 0).name)
    }

    @Test fun decimalCommaIsAccepted() = assertEquals(78.5, ok.toProfile(2026, 0).weightKg)

    /** Not asked in the introduction, and never made up. */
    @Test fun aNewProfileHasNoHeight() = assertNull(ok.toProfile(2026, 0).heightCm)

    @Test fun heartRules() {
        assertTrue(ok.heartErrors().isEmpty())
        assertEquals(setOf(DraftField.MAX_HR), ok.copy(maxHr = "99").heartErrors())
        assertEquals(setOf(DraftField.REST_HR), ok.copy(restHr = "20").heartErrors())
        assertEquals(setOf(DraftField.REST_HR), ok.copy(maxHr = "150", restHr = "150").heartErrors())
    }

    @Test fun maxHrFallsBackToTheEstimate() {
        assertEquals(180, ok.effectiveMaxHr(2026))
        assertTrue(ok.maxHrIsEstimate())
        assertEquals(185, ok.copy(maxHr = "185").effectiveMaxHr(2026))
        assertEquals(listOf(111, 130, 148, 167), ok.copy(maxHr = "185").hrZones(2026)!!.lowerBounds)
        assertNull(ProfileDraft().hrZones(2026))
    }

    @Test fun ftpRules() {
        assertEquals(setOf(DraftField.FTP), ok.powerErrors())
        assertTrue(ok.copy(ftpKnown = false).powerErrors().isEmpty())
        assertTrue(ok.copy(ftp = "200").powerErrors().isEmpty())
        assertEquals(setOf(DraftField.FTP), ok.copy(ftp = "5").powerErrors())
    }

    @Test fun previewFtpUsesTheEstimateUntilTyped() {
        assertEquals(125, ok.copy(sex = Sex.VROUW, ftpKnown = false).previewFtp())
        assertEquals(210, ok.copy(ftp = "210").previewFtp())
    }

    @Test fun skippedFtpIsNotStored() = assertNull(ok.copy(ftpKnown = false, ftp = "250").toProfile(2026, 0).ftpW)
}
