package nl.ergobuddy.core.language

import nl.ergobuddy.core.climb.ClimbModel
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.voice.CommandWord
import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.voice.commandOrderText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LanguageTest {
    @Test
    fun aDutchPhoneGetsDutchAndEveryOtherEnglish() {
        for (tag in listOf("nl", "nl-NL", "nl-BE", "nl_NL", "NL")) assertEquals(Language.DUTCH, LanguageChoice.PHONE.language(tag), tag)
        for (tag in listOf("en", "en-GB", "en-NL", "de-DE", "fr-BE", "", null)) assertEquals(Language.ENGLISH, LanguageChoice.PHONE.language(tag), "$tag")
    }

    @Test
    fun aChosenLanguageDoesNotFollowThePhone() {
        assertEquals(Language.DUTCH, LanguageChoice.DUTCH.language("de-DE"))
        assertEquals(Language.ENGLISH, LanguageChoice.ENGLISH.language("nl-NL"))
    }

    @Test
    fun whoAlreadyHasAProfileStaysDutch() {
        assertEquals(LanguageChoice.DUTCH, LanguageChoice.atFirstStart(hasProfile = true))
        assertEquals(LanguageChoice.PHONE, LanguageChoice.atFirstStart(hasProfile = false))
        assertEquals(LanguageChoice.ENGLISH, LanguageChoice.parse("ENGLISH"))
        assertNull(LanguageChoice.parse(null))
        assertNull(LanguageChoice.parse("FRENCH"))
    }

    @Test
    fun englishOrdinals() {
        val expected = mapOf(
            1 to "1st", 2 to "2nd", 3 to "3rd", 4 to "4th", 10 to "10th", 11 to "11th", 12 to "12th", 13 to "13th", 14 to "14th", 20 to "20th", 21 to "21st",
            22 to "22nd", 23 to "23rd", 101 to "101st", 111 to "111th", 112 to "112th", 113 to "113th", 121 to "121st",
        )
        for ((n, text) in expected) assertEquals(text, ordinalText(n, Language.ENGLISH))
        for (n in expected.keys) assertEquals("$n", ordinalText(n, Language.DUTCH))
    }

    @Test
    fun thousandsAndDecimals() {
        assertEquals("3.940", wholeNumberText(3940, Language.DUTCH))
        assertEquals("3,940", wholeNumberText(3940, Language.ENGLISH))
        assertEquals("1,234,567", wholeNumberText(1_234_567, Language.ENGLISH))
        assertEquals("946", wholeNumberText(946, Language.ENGLISH))
        assertEquals("−1,200", wholeNumberText(-1200, Language.ENGLISH))
        assertEquals("6.9", decimalText(69, Language.ENGLISH))
    }

    @Test
    fun englishHasTheSingularAtExactlyOneOnly() {
        fun plural(amount: Double, language: Language) = EnergyComparisons.word(amount, language).plural
        assertFalse(plural(0.5, Language.ENGLISH), "almost 1")
        assertFalse(plural(1.0, Language.ENGLISH), "1")
        assertFalse(plural(1.2, Language.ENGLISH), "more than 1")
        assertTrue(plural(1.5, Language.ENGLISH), "about 1.5")
        assertTrue(plural(1.9, Language.ENGLISH), "almost 2")
        assertTrue(plural(3.0, Language.ENGLISH))
        // Dutch as before
        assertFalse(plural(1.5, Language.DUTCH), "ongeveer 1,5 uur")
        assertTrue(plural(2.0, Language.DUTCH))
    }

    @Test
    fun englishNamesEveryBuiltInWorkoutAndBlock() {
        val dutch = contentTexts(Language.DUTCH)
        val english = contentTexts(Language.ENGLISH)
        assertEquals(emptySet(), dutch.workouts.keys - english.workouts.keys)
        assertEquals(emptySet(), english.workouts.keys - dutch.workouts.keys)
        assertEquals(emptySet(), dutch.blocks.keys - english.blocks.keys)
        for ((id, text) in dutch.workouts) {
            assertTrue(english.workouts.getValue(id).name.isNotBlank(), id)
            assertEquals(text.description.isBlank(), english.workouts.getValue(id).description.isBlank(), "description of $id")
        }
    }

    @Test
    fun aStoredRampStepShowsInEnglishAndStaysDutch() {
        val stored = RampProtocol.stepName(3, 150)
        val english = ContentNames.of(Language.ENGLISH)
        assertEquals("Step 3 · 150 W", english.blockName(RampProtocol.WORKOUT_ID, stored))
        assertEquals("Warm-up", english.workoutName(RampProtocol.WORKOUT_ID, RampProtocol.warmup.name))
        assertEquals("Stap 3 · 150 W", stored)
        assertEquals("Stap 3 · 150 W", ContentNames.of(Language.DUTCH).blockName(RampProtocol.WORKOUT_ID, stored))
    }

    @Test
    fun roseberryToppingIsShownLowerButCountsWhereTheVaalserbergDoes() {
        val english = ClimbModel.shownTops(Language.ENGLISH)
        assertEquals("Roseberry Topping" to 320, english[0].let { it.name to it.metres })
        assertEquals("Mount Olympus", english[4].name)
        assertEquals("Mount Teide", english[5].name)
        assertEquals(ClimbModel.TOPS.drop(1).map { it.metres }, english.drop(1).map { it.metres })
        assertEquals(322, ClimbModel.TOPS[0].metres)
        assertEquals(0, ClimbModel.topsPassed(321.0))
        assertEquals(ClimbModel.TOPS, ClimbModel.shownTops(Language.DUTCH))
    }

    @Test
    fun theCoachHasNoEnglishYetButCommandoShowsItsOrders() {
        assertTrue(VoicePack.isSpoken(Language.DUTCH))
        assertFalse(VoicePack.isSpoken(Language.ENGLISH))
        assertEquals("Command: quicker and harder!", commandOrderText(Language.ENGLISH, CommandWord.FASTER_AND_STRONGER, true))
        assertEquals("Lighter!", commandOrderText(Language.ENGLISH, CommandWord.SOFTER, false))
        assertEquals("Command: hold it there!", commandOrderText(Language.ENGLISH, CommandWord.HOLD, true))
        assertNull(commandOrderText(Language.ENGLISH, CommandWord.STOP, false))
        assertEquals("Commando: sneller!", commandOrderText(Language.DUTCH, CommandWord.FASTER, true))
    }
}
