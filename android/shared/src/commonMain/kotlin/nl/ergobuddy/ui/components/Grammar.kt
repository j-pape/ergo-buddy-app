package nl.ergobuddy.ui.components

import androidx.compose.runtime.Composable
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.ordinalText
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A place in a ranking for a sentence: `2` in Dutch (the sentence says `2e`), `2nd` in English. */
@Composable
fun ordinal(n: Int): String = ordinalText(n, LocalLanguage.current)

/**
 * The sentence with [one] for exactly one of something in English ("1 round"). The Dutch screens keep the sentence they had for every count.
 */
@Composable
fun counted(count: Int, one: StringResource, many: StringResource, vararg args: Any): String =
    stringResource(if (count == 1 && LocalLanguage.current == Language.ENGLISH) one else many, *args)

/** A day or month in the middle of a sentence: Dutch writes it without a capital, English with one. */
@Composable
fun String.midSentence(): String = if (LocalLanguage.current == Language.DUTCH) lowercase() else this
