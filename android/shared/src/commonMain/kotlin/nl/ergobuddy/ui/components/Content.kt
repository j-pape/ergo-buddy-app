package nl.ergobuddy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import nl.ergobuddy.core.language.LanguageChoice
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import nl.ergobuddy.core.language.ContentNames
import nl.ergobuddy.core.language.Language

/** The language the screens show. Static on purpose: a change recomposes everything below, so that every text is read again. */
val LocalLanguage = staticCompositionLocalOf { Language.CANONICAL }

/** The language setting as Settings shows and changes it. */
class LanguageControl(
    val choice: LanguageChoice? = null,
    val set: (LanguageChoice) -> Unit = {},
    /** False in a build without English: Settings then has no language. */
    val available: Boolean = true,
)

val LocalLanguageControl = compositionLocalOf { LanguageControl() }

/** For showing the names of built-in content; see [ContentNames]. */
@Composable
fun contentNames(): ContentNames {
    val language = LocalLanguage.current
    return remember(language) { ContentNames.of(language) }
}
