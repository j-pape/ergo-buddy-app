package nl.ergobuddy.core.profile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfileInputTest {
    @Test fun ftp() {
        assertEquals(200, ProfileInput.ftpW("200"))
        assertEquals(200, ProfileInput.ftpW("  200 "), "spaces are ignored, like when saving")
        assertEquals(40, ProfileInput.ftpW("40"))
        assertEquals(800, ProfileInput.ftpW("800"))
        assertNull(ProfileInput.ftpW("39"))
        assertNull(ProfileInput.ftpW("801"))
        assertNull(ProfileInput.ftpW(""))
        assertNull(ProfileInput.ftpW("  "))
        assertNull(ProfileInput.ftpW("abc"))
        assertNull(ProfileInput.ftpW("200.5"))
        assertNull(ProfileInput.ftpW("-200"))
    }

    @Test fun weightAcceptsADecimalCommaAndPoint() {
        assertEquals(78.5, ProfileInput.weightKg("78,5"))
        assertEquals(78.5, ProfileInput.weightKg(" 78.5 "))
        assertEquals(78.0, ProfileInput.weightKg("78"))
        assertEquals(30.0, ProfileInput.weightKg("30"))
        assertEquals(250.0, ProfileInput.weightKg("250"))
        assertNull(ProfileInput.weightKg("29,9"))
        assertNull(ProfileInput.weightKg("250,1"))
        assertNull(ProfileInput.weightKg(""))
        assertNull(ProfileInput.weightKg("kilo"))
        assertNull(ProfileInput.weightKg("NaN"))
        assertNull(ProfileInput.weightKg("Infinity"))
        assertNull(ProfileInput.weightKg("7,8,5"))
    }

    @Test fun height() {
        assertEquals(184, ProfileInput.heightCm("184"))
        assertEquals(100, ProfileInput.heightCm("100"))
        assertEquals(230, ProfileInput.heightCm("230"))
        assertNull(ProfileInput.heightCm("99"))
        assertNull(ProfileInput.heightCm("231"))
        assertNull(ProfileInput.heightCm(""))
        assertNull(ProfileInput.heightCm("1,84"))
        assertNull(ProfileInput.heightCm("x"))
    }

    @Test fun birthYearDependsOnTheCurrentYear() {
        assertEquals(1986, ProfileInput.birthYear("1986", 2026))
        assertEquals(1926, ProfileInput.birthYear("1926", 2026))
        assertEquals(2018, ProfileInput.birthYear("2018", 2026))
        assertNull(ProfileInput.birthYear("1925", 2026))
        assertNull(ProfileInput.birthYear("2019", 2026))
        assertNull(ProfileInput.birthYear("", 2026))
        assertNull(ProfileInput.birthYear("negentien", 2026))
    }

    @Test fun maxHr() {
        assertEquals(185, ProfileInput.maxHr("185"))
        assertEquals(120, ProfileInput.maxHr("120"))
        assertEquals(230, ProfileInput.maxHr("230"))
        assertNull(ProfileInput.maxHr("119"))
        assertNull(ProfileInput.maxHr("231"))
        assertNull(ProfileInput.maxHr(""))
        assertNull(ProfileInput.maxHr("hoog"))
    }

    @Test fun restHrMustStayBelowTheMaximum() {
        assertEquals(52, ProfileInput.restHr("52", 185))
        assertEquals(30, ProfileInput.restHr("30", 185))
        assertEquals(120, ProfileInput.restHr("120", 185))
        assertNull(ProfileInput.restHr("29", 185))
        assertNull(ProfileInput.restHr("121", 185))
        assertNull(ProfileInput.restHr("120", 120), "equal to the maximum is not below it")
        assertEquals(119, ProfileInput.restHr("119", 120))
        assertEquals(60, ProfileInput.restHr("60", null), "without a known maximum only the range counts")
        assertNull(ProfileInput.restHr("", 185))
        assertNull(ProfileInput.restHr("rust", 185))
    }

    @Test fun zoneBoundsInARange() {
        assertEquals(60, ProfileInput.inRange("60", 50..70))
        assertEquals(50, ProfileInput.inRange("50", 50..70))
        assertEquals(70, ProfileInput.inRange(" 70", 50..70))
        assertNull(ProfileInput.inRange("49", 50..70))
        assertNull(ProfileInput.inRange("71", 50..70))
        assertNull(ProfileInput.inRange("", 50..70))
        assertNull(ProfileInput.inRange("zestig", 50..70))
    }

    @Test fun whatValidatesCanBeUsedWithoutFailing() {
        // the pattern of the bug: the same text must give the same value for validating and for saving
        for (t in listOf("200", " 200", "200 ", "\t200\n")) assertEquals(200, ProfileInput.ftpW(t))
    }
}
