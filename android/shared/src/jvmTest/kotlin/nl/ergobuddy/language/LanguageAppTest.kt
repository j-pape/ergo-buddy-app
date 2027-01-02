package nl.ergobuddy.language

import androidx.compose.ui.ExperimentalComposeUiApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.language.CanonicalNames
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.LanguageChoice
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.nav_history
import nl.ergobuddy.shared.resources.notif_channel
import nl.ergobuddy.shared.resources.plan_chip_week
import nl.ergobuddy.shared.resources.plan_chip_weeks
import nl.ergobuddy.shared.resources.plan_subtitle
import nl.ergobuddy.speech.CoachSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.AppContent
import nl.ergobuddy.ui.TestHost
import nl.ergobuddy.ui.UiHarness
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.plan.title
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalComposeUiApi::class)
class LanguageAppTest : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, createdAt = 1, onboardingDone = true)

    private fun host(phone: String?, withProfile: Boolean): TestHost = TestHost().also {
        it.phoneLanguageTag = phone
        if (withProfile) runBlocking { it.data.profile.save(profile) }
    }

    /** The view model once it has decided its language. */
    private fun viewModel(host: TestHost): AppViewModel = track(AppViewModel(host.data, AppEnv(host), host.devices)).also { vm ->
        runBlocking { withTimeout(10_000) { vm.language.first { it != null }; if (host.englishEnabled) vm.languageChoice.first { it != null }; vm.profile.first { it != ProfileLoad.Loading } } }
    }

    private fun language(phone: String?, withProfile: Boolean) = viewModel(host(phone, withProfile)).let { it.languageChoice.value to it.language.value }

    @Test
    fun aNewInstallFollowsThePhone() {
        assertEquals(LanguageChoice.PHONE to Language.DUTCH, language("nl-NL", withProfile = false))
        assertEquals(LanguageChoice.PHONE to Language.DUTCH, language("nl-BE", withProfile = false))
        assertEquals(LanguageChoice.PHONE to Language.ENGLISH, language("en-GB", withProfile = false))
        assertEquals(LanguageChoice.PHONE to Language.ENGLISH, language("de-DE", withProfile = false))
        assertEquals(LanguageChoice.PHONE to Language.ENGLISH, language(null, withProfile = false))
    }

    @Test
    fun whoAlreadyHasAProfileStaysDutchOnAnyPhone() {
        assertEquals(LanguageChoice.DUTCH to Language.DUTCH, language("de-DE", withProfile = true))
        assertEquals(LanguageChoice.DUTCH to Language.DUTCH, language("en-US", withProfile = true))
    }

    @Test
    fun theFirstDecisionStandsAfterARestart() {
        val host = host("de-DE", withProfile = false)
        assertEquals(Language.ENGLISH, viewModel(host).language.value)
        // the profile made since does not turn a new install into an old one
        runBlocking { host.data.profile.save(profile) }
        assertEquals(LanguageChoice.PHONE, viewModel(host).languageChoice.value)
        host.phoneLanguageTag = "nl-NL"
        assertEquals(Language.DUTCH, viewModel(host).language.value, "the phone was switched to Dutch")
        viewModel(host).setLanguage(LanguageChoice.ENGLISH)
        assertEquals(Language.ENGLISH, viewModel(host).language.value)
    }

    @Test
    fun switchingWhileTheAppIsOpenShowsAtOnceAndKeepsThePage() {
        val host = host("nl-NL", withProfile = true)
        val vm = viewModel(host)
        vm.openSettings(SettingsPage.LANGUAGE)
        val ui = UiHarness { AppContent(vm, host) }
        try {
            ui.frames()
            assertNotNull(ui.findText("Taal"))
            assertNotNull(ui.findText("Instellingen"))
            ui.click(ui.findText("English")!!)
            assertNotNull(ui.findText("Language"), "the same page, now in English")
            assertNotNull(ui.findText("Settings"))
            assertNull(ui.findText("Instellingen"))
            vm.open(NavItem.DASHBOARD)
            ui.frames()
            assertNotNull(ui.findText("History"))
            assertEquals("History", runBlocking { appString(Res.string.nav_history) }, "a text outside composition too")
            vm.openSettings(SettingsPage.LANGUAGE)
            ui.frames()
            ui.click(ui.findText("Nederlands")!!)
            assertNotNull(ui.findText("Taal"))
            assertNull(ui.findText("Language"))
            assertEquals("Historie", runBlocking { appString(Res.string.nav_history) })
        } finally { ui.close() }
    }

    @Test
    fun anOldDutchSessionShowsInEnglishAndStaysStoredInDutch() {
        val host = host("en-GB", withProfile = false)
        runBlocking {
            host.data.profile.save(profile)
            host.data.sessions.save(
                SessionRecord("duurtraining-3x10", "Duurtraining 3×10", host.now - 3_600_000, 2400, 8500, 180, 150, 125, 24, 80, null, false, true, null, emptyList(), emptyList()),
            )
        }
        val vm = viewModel(host)
        vm.setLanguage(LanguageChoice.ENGLISH)
        vm.open(NavItem.HISTORY)
        val ui = UiHarness { AppContent(vm, host) }
        try {
            ui.frames()
            assertNotNull(ui.findText("Steady state 3×10"))
            assertNull(ui.findText("Duurtraining 3×10"))
            assertEquals("Duurtraining 3×10", runBlocking { host.data.sessions.all() }.single().record.workoutName)
        } finally { ui.close() }
    }

    @Test
    fun aWipeGoesBackToTheLanguageOfThePhone() {
        val host = host("nl-NL", withProfile = true)
        val vm = viewModel(host)
        vm.setLanguage(LanguageChoice.ENGLISH)
        vm.wipeAll(exportFirst = false, host)
        runBlocking { withTimeout(10_000) { vm.languageChoice.first { it == LanguageChoice.PHONE } } }
        assertEquals(Language.DUTCH, vm.language.value)
    }

    @Test
    fun aBuildWithoutEnglishIsDutchOnEveryPhoneAndStoresNothing() {
        for (withProfile in listOf(false, true)) {
            val host = host("en-GB", withProfile).also { it.englishEnabled = false }
            val vm = viewModel(host)
            assertEquals(Language.DUTCH, vm.language.value)
            assertNull(vm.languageChoice.value)
            vm.setLanguage(LanguageChoice.ENGLISH)
            vm.refreshLanguage()
            assertEquals(Language.DUTCH, vm.language.value)
            assertNull(host.data.languageMarker(), "the first start of a build with English decides")
        }
    }

    @Test
    fun theFirstStartWithEnglishDecidesAfterABuildWithout() {
        val host = host("de-DE", withProfile = false).also { it.englishEnabled = false }
        viewModel(host)
        runBlocking { host.data.profile.save(profile) }
        host.englishEnabled = true
        assertEquals(LanguageChoice.DUTCH, viewModel(host).languageChoice.value, "who has a profile by then stays Dutch")
    }

    @Test
    fun settingsHasTheLanguageOnlyInABuildWithEnglish() {
        for (enabled in listOf(true, false)) {
            val host = host("nl-NL", withProfile = true).also { it.englishEnabled = enabled }
            val vm = viewModel(host)
            vm.openSettings(null)
            val ui = UiHarness { AppContent(vm, host) }
            try {
                ui.frames()
                assertNotNull(ui.findText("Watt of split"))
                assertEquals(enabled, ui.findText("Taal") != null)
            } finally { ui.close() }
        }
    }

    @Test
    fun theLanguageIsNotInTheExport() {
        val host = host("nl-NL", withProfile = true)
        viewModel(host).setLanguage(LanguageChoice.ENGLISH)
        val json = runBlocking { host.data.exportJson(host.now, "1") }
        assertEquals(false, json.contains("ENGLISH") || json.contains("language", ignoreCase = true))
    }

    @Test
    fun theNameOfAPlanInTheAccountIsTheDutchOneOfTheSchemaTab() {
        AppLanguage.use(Language.DUTCH)
        runBlocking {
            for (goal in PlanGoal.entries) for (weeks in listOf(1, 8)) {
                val length = if (weeks == 1) getString(Res.string.plan_chip_week) else getString(Res.string.plan_chip_weeks, weeks)
                assertEquals(getString(Res.string.plan_subtitle, getString(goal.title()), length), CanonicalNames.scheduleName(goal, weeks))
            }
        }
    }

    @Test
    fun theCoachSpeaksTheLanguageOfTheApp() {
        var language = Language.DUTCH
        val made = ArrayList<Language>()
        val released = ArrayList<Language>()
        val spoken = ArrayList<String>()
        val coach = CoachSpeaker({ language }) { wanted ->
            made += wanted
            object : Speaker {
                override val language = wanted
                override fun speak(utterance: Utterance, interrupt: Boolean) { spoken += "${wanted.tag}: ${utterance.text}" }
                override fun stop() = Unit
                override fun release() { released += wanted }
            }
        }
        coach.speak(VoiceTemplates.of(coach.language).countdown(3), interrupt = false)
        language = Language.ENGLISH
        coach.speak(VoiceTemplates.of(coach.language).countdown(3), interrupt = false)
        coach.speak(VoiceTemplates.of(coach.language).countdown(2), interrupt = false)
        assertEquals(listOf("nl: Drie.", "en: Three.", "en: Two."), spoken)
        assertEquals(listOf(Language.DUTCH, Language.ENGLISH), made, "one voice per language, not one per sentence")
        assertEquals(listOf(Language.DUTCH), released)
        coach.release()
        assertEquals(listOf(Language.DUTCH, Language.ENGLISH), released)
    }

    @Test
    fun aTextOutsideCompositionFollowsTheApp() {
        AppLanguage.use(Language.ENGLISH)
        val english = runBlocking { appString(Res.string.notif_channel) }
        // as Android does at a configuration change: the platform puts its own locale back
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("nl-NL"))
        assertEquals(english, runBlocking { appString(Res.string.notif_channel) })
    }
}
