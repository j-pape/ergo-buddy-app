package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.LocalAccountLinked
import nl.ergobuddy.ui.app.LocalSchedulesEnabled
import nl.ergobuddy.ui.app.LocalSchedulesOnSite
import nl.ergobuddy.ui.settings.PrivacyPage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the privacy page and the account page say about schedules: the old texts without the feature, the new ones with it. */
class SchedulesTextsTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "schema-teksten")

    @Composable
    private fun App(linked: Boolean, schedules: Boolean, onSite: Boolean, content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalAccountAvailable provides true, LocalAccountLinked provides linked, LocalSchedulesEnabled provides schedules, LocalSchedulesOnSite provides onSite,
        content = content,
    )

    @Composable
    private fun Privacy(landscape: Boolean) = PrivacyPage(landscape, false, true, {}, {}, {}, {}, {}, {})

    private fun UiHarness.count(text: String) = nodes().count { n -> texts(n).any { it == text } }

    private fun UiHarness.has(part: String) = nodes().any { n -> texts(n).any { part in it } }

    private fun privacy(schedules: Boolean, onSite: Boolean, block: UiHarness.() -> Unit) {
        val h = UiHarness { App(true, schedules, onSite) { Privacy(false) } }
        h.frames(10)
        h.block()
        h.close()
    }

    @Test fun withoutTheFeatureTheOldRowAndFooterStayWhateverTheState() {
        for (onSite in listOf(false, true)) privacy(schedules = false, onSite = onSite) {
            assertNotNull(findText("Schema’s en conditie"))
            assertNull(findText("Conditie"))
            assertEquals(2, count("Ook op ergo-buddy.nl"), "only the profile and the workouts")
            assertTrue(!has("Schema’s alleen als je daar Ja voor kiest."))
        }
    }

    @Test fun withTheFeatureTheRowIsTwoAndSchedulesAreOnTheSiteOnlyWhenTheyMayBe() {
        // consent off and nothing of it at the account: on this device
        privacy(schedules = true, onSite = false) {
            assertNotNull(findText("Schema’s"))
            assertNotNull(findText("Je doel, wedstrijd, trainingsdagen en weken"))
            assertNotNull(findText("Conditie"))
            assertNotNull(findText("En demo-trainingen en Bluetooth-logboeken"))
            assertNull(findText("Schema’s en conditie"))
            assertEquals(2, count("Ook op ergo-buddy.nl"))
            assertTrue(has("Hartslag alleen met je toestemming. Schema’s alleen als je daar Ja voor kiest. In een groep"))
        }
        // consent on, or off with what was sent still there (Nee, laten staan) or a deletion not finished: also on the site, the fitness part never
        privacy(schedules = true, onSite = true) {
            assertEquals(3, count("Ook op ergo-buddy.nl"))
            assertNotNull(findText("Conditie"))
        }
    }

    @Test fun theAccountPageListsSchedulesOnlyWithTheFeature() {
        for (schedules in listOf(false, true)) {
            val h = UiHarness { App(false, schedules, false) { AccountPage(AccountUiState(), AccountActions({}, {}, {}, {}), false, { 60 }, {}) } }
            h.frames(10)
            assertEquals(schedules, h.findText("Schema’s, alleen als je daar Ja voor kiest") != null)
            assertEquals(!schedules, h.findText("Je eigen en gedeelde workouts, en favorieten") != null)
            assertEquals(schedules, h.findText("Je eigen en gedeelde workouts, je schema’s, en favorieten") != null)
            assertEquals(schedules, h.has("conditiemetingen, demo-trainingen en Bluetooth-logboeken") && !h.has("lengte uit je profiel, schema’s"))
            assertEquals(!schedules, h.has("lengte uit je profiel, schema’s, conditiemetingen"))
            h.close()
        }
    }

    @Test fun theWipeTextNamesSchedulesOnlyWhileTheyMayBeAtTheAccount() {
        fun wipe(schedules: Boolean, onSite: Boolean, block: UiHarness.() -> Unit) {
            val h = UiHarness { App(true, schedules, onSite) { PrivacyPage(false, true, true, {}, {}, {}, {}, {}, {}) } }
            h.frames(10)
            h.block()
            h.close()
        }
        wipe(schedules = false, onSite = true) { assertTrue(has("je trainingen, profiel en favorieten blijven daar")) }
        wipe(schedules = true, onSite = false) { assertTrue(has("je trainingen, profiel en favorieten blijven daar")); assertTrue(!has("schema’s blijven daar")) }
        wipe(schedules = true, onSite = true) { assertTrue(has("je trainingen, profiel, favorieten en schema’s blijven daar")) }
    }

    @Test fun theFooterBeforeLinkingMentionsSchedulesOnlyWithTheFeature() {
        for (schedules in listOf(false, true)) {
            val h = UiHarness { App(false, schedules, false) { Privacy(false) } }
            h.frames(10)
            assertEquals(schedules, h.has("gaan je trainingen, en als je dat kiest je schema’s, naar ergo-buddy.nl"))
            assertEquals(!schedules, h.has("gaan je trainingen naar ergo-buddy.nl"))
            h.close()
        }
    }

    @Test fun pictures() {
        val linked = AccountUiState(AccountStatus(AccountStatus.State.LINKED, "Sanne de Vries", true, 1_797_845_400_000, schedulesConsent = true, schedulesOnSite = true))
        for (landscape in listOf(true, false)) {
            fun name(n: String) = if (landscape) n else n
            ReferencePhone.shot(dir, "privacy-gekoppeld-schemas", landscape) {
                App(true, true, true) { Box(androidx.compose.ui.Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg)) { Privacy(landscape) } }
            }
            ReferencePhone.shot(dir, "privacy-gekoppeld-schemas-onder", landscape, scroll = 3) {
                App(true, true, true) { Box(androidx.compose.ui.Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg)) { Privacy(landscape) } }
            }
            ReferencePhone.shot(dir, "account-koppelen-schemas", landscape) {
                App(false, true, false) { Box(androidx.compose.ui.Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg)) { AccountPage(AccountUiState(), AccountActions({}, {}, {}, {}), landscape, { 60 }, {}) } }
            }
            ReferencePhone.shot(dir, "account-koppelen-schemas-onder", landscape, scroll = 3) {
                App(false, true, false) { Box(androidx.compose.ui.Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg)) { AccountPage(AccountUiState(), AccountActions({}, {}, {}, {}), landscape, { 60 }, {}) } }
            }
            assertTrue(linked.status.schedulesOnSite)
        }
    }
}
