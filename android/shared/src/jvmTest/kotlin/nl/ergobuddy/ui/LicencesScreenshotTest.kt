package nl.ergobuddy.ui

import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.settings.AboutPage
import nl.ergobuddy.ui.settings.LicencesPage
import nl.ergobuddy.ui.theme.Palette
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.Test

/** Pictures of About and Licences on the reference phone size (portrait and landscape), see ReferencePhone. */
class LicencesScreenshotTest : ViewModelTestBase() {
    private val load: suspend (String) -> String = { File("src/commonMain/composeResources/$it").readText() }

    private fun frame(landscape: Boolean, content: @androidx.compose.runtime.Composable () -> Unit): @androidx.compose.runtime.Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(Palette.bg).windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing).padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
    }

    @Test
    fun aboutAndLicencesOnThePhone() {
        for (landscape in listOf(false, true)) {
            ReferencePhone.shot(ReferencePhone.dir, "about", landscape, content = frame(landscape) { AboutPage("0.2.0", landscape, {}, {}, { true }, {}, { true }, {}, { true }) })
            ReferencePhone.shot(ReferencePhone.dir, "licences", landscape, content = frame(landscape) { LicencesPage(landscape, {}, loadText = load) })
        }
    }
}
