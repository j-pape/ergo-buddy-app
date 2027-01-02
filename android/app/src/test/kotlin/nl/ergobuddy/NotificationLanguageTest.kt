package nl.ergobuddy

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.language.appString
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.notif_channel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The name of the notification channel, which Android shows in its settings, follows the app's language, also for a channel made before. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], application = Application::class)
class NotificationLanguageTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @After
    fun backToDutch() = AppLanguage.use(Language.DUTCH)

    private fun channelNameAfterAStartIn(language: Language): Pair<String, String> {
        AppLanguage.use(language)
        val intent = Intent(app, WorkoutService::class.java).putExtra("title", "title").putExtra("text", "text")
        Robolectric.buildService(WorkoutService::class.java, intent).create().startCommand(0, 1)
        val channel = app.getSystemService(NotificationManager::class.java).notificationChannels.single()
        return channel.name.toString() to runBlocking { appString(Res.string.notif_channel) }
    }

    @Test
    fun aChannelMadeInDutchIsRenamedInEnglishAndBack() {
        val (dutch, wantedDutch) = channelNameAfterAStartIn(Language.DUTCH)
        assertEquals(wantedDutch, dutch)
        val (english, wantedEnglish) = channelNameAfterAStartIn(Language.ENGLISH)
        assertNotEquals(dutch, english)
        assertEquals(wantedEnglish, english)
        assertEquals(dutch, channelNameAfterAStartIn(Language.DUTCH).first)
    }
}
