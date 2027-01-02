package nl.ergobuddy

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.language.appString
import nl.ergobuddy.language.phoneLanguageTag
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.nav_history
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's language against the phone's, on Android: Compose Resources follows the app, the launcher name follows the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], application = Application::class, qualifiers = "de-rDE")
class AppLanguageOnAndroidTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @After
    fun backToDutch() = AppLanguage.use(Language.DUTCH)

    @Test
    fun theTextsFollowTheAppNotThePhone() {
        AppLanguage.use(Language.DUTCH)
        assertEquals("Historie", runBlocking { appString(Res.string.nav_history) })
        AppLanguage.use(Language.ENGLISH)
        assertEquals("History", runBlocking { appString(Res.string.nav_history) })
        assertEquals("the phone keeps its own", "de-DE", phoneLanguageTag())
        // a configuration change puts the phone's locale back
        Locale.setDefault(Locale.GERMANY)
        assertEquals("History", runBlocking { appString(Res.string.nav_history) })
    }

    @Test
    fun aGermanPhoneHasTheEnglishName() {
        // the unit tests run on the debug build, which has "test" behind its name
        assertEquals("ErgMate test", app.getString(R.string.app_name))
    }

    @Test
    fun theNameOfABuildWithoutEnglishIsDutchOnEveryPhone() {
        // the label of such a build (the appLabel placeholder in build.gradle.kts) is not translated
        assertEquals("Ergo-Buddy test", app.getString(R.string.app_name_dutch))
    }

    @Test
    @Config(qualifiers = "nl-rBE")
    fun aDutchPhoneHasTheDutchName() {
        AppLanguage.use(Language.ENGLISH)
        assertEquals("the name under the icon follows the phone", "Ergo-Buddy test", app.getString(R.string.app_name))
    }
}
