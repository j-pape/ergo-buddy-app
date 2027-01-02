package nl.ergobuddy.ui

import nl.ergobuddy.core.language.Language

/** Every check of [AllScreensLayoutTest] with the app in English, which has longer words ("Steady state", "Knockout Race"). */
class AllScreensLayoutEnglishTest : AllScreensLayoutTest() {
    override val language: Language = Language.ENGLISH
}
