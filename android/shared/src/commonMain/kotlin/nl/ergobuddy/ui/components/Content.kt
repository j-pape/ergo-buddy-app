package nl.ergobuddy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import nl.ergobuddy.core.language.ContentNames
import nl.ergobuddy.core.language.Language

/** The language the screens show. Nothing sets another one yet. */
val LocalLanguage = staticCompositionLocalOf { Language.CANONICAL }

/** For showing the names of built-in content; see [ContentNames]. */
@Composable
fun contentNames(): ContentNames {
    val language = LocalLanguage.current
    return remember(language) { ContentNames.of(language) }
}
