package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.group.codeKeyboard
import nl.ergobuddy.ui.theme.Palette
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The code field of "Samen roeien": digits by default, and what is pasted or typed is passed on as it is (the group code parser reads links and old codes with letters). */
class GroupCodeFieldTest {
    private fun searched(input: String, letters: Boolean = false): String? {
        var looked: String? = null
        val h = UiHarness(738, 1644) {
            Surface(Modifier.fillMaxSize(), color = Palette.bg) {
                Box(Modifier.padding(16.dp)) {
                    GroupPage(GroupUiState(), GroupContext("Sanne", true, emptyList(), 0) { 0 }, GroupActions(onLookup = { looked = it }), landscape = false)
                }
            }
        }
        try {
            h.frames()
            if (letters) h.click(assertNotNull(h.findText("Code met letters?")))
            h.click(assertNotNull(h.nodes().firstOrNull { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.EditableText) }))
            h.type(input)
            h.click(assertNotNull(h.findText("Zoek groep")))
            return looked
        } finally {
            h.close()
        }
    }

    @Test fun theKeyboardIsANumberKeyboardUntilTheRowerSaysTheCodeHasLetters() {
        assertEquals(KeyboardType.Number, codeKeyboard(letters = false))
        assertEquals(KeyboardType.Text, codeKeyboard(letters = true))
    }

    @Test fun theButtonSwitchesTheKeyboardBackAndForth() {
        val h = UiHarness(738, 1644) { GroupPage(GroupUiState(), GroupContext("Sanne", true, emptyList(), 0) { 0 }, GroupActions(), landscape = false) }
        try {
            h.frames()
            h.click(assertNotNull(h.findText("Code met letters?")))
            assertNull(h.findText("Code met letters?"))
            h.click(assertNotNull(h.findText("Code met cijfers?")))
            assertNotNull(h.findText("Code met letters?"))
        } finally {
            h.close()
        }
    }

    @Test fun digitsAreTyped() = assertEquals("23456789", searched("23456789"))

    @Test fun digitsWithASpaceAreTypedAsTheyAreShown() = assertEquals("2345 6789", searched("2345 6789"))

    @Test fun aLinkIsPasted() = assertEquals("https://ergo-buddy.nl/groep#23456789", searched("https://ergo-buddy.nl/groep#23456789"))

    @Test fun anOldCodeWithLettersIsPastedAndTypedWithBothKeyboards() {
        assertEquals("ABCD 2345", searched("ABCD 2345"))
        assertEquals("ABCD2345", searched("ABCD2345", letters = true))
    }
}
