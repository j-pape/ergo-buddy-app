package nl.ergobuddy.ui

import java.io.File
import nl.ergobuddy.core.language.Language

/**
 * Every check of [AllScreensLayoutTest] with the app in English, which has longer words ("Steady state", "Knockout Race"), and no Dutch on any of those
 * screens: no screen text of the Dutch resources and no common Dutch word (built-in workouts, plans and dates do not come from the resources).
 */
class AllScreensLayoutEnglishTest : AllScreensLayoutTest() {
    override val language: Language = Language.ENGLISH

    private fun strings(folder: String): Set<String> =
        File("src/commonMain/composeResources/$folder").listFiles().orEmpty().filter { it.extension == "xml" }
            .flatMap { f -> Regex("<string name=\"[^\"]+\">([^<]*)</string>").findAll(f.readText()).map { it.groupValues[1] } }.toSet()

    private val onlyDutch by lazy { (strings("values") - strings("values-en")).filter { it.length > 2 }.toSet() }

    private val dutchWords = Regex(
        "\\b(de|het|een|je|jouw|niet|geen|voor|naar|bij|nog|deze|wordt|zijn|weken|trainingen|roeien|rust|blok|doel|vandaag|morgen|gisteren|" +
            "maandag|dinsdag|woensdag|donderdag|vrijdag|zaterdag|zondag|januari|februari|maart|mei|juni|juli|augustus|oktober)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Names the rower made up in the test data stay as they are; the author's name and site are no words. */
    private val ownNames = listOf("FTP-test (ramp) met een lange naam", "Duurtraining 3×10 minuten", "Sanne van der Westhuizen-de Vries")

    override fun wording(label: String, texts: List<String>): List<String> = texts.filter { t -> ownNames.none { it in t } && (t in onlyDutch || dutchWords.containsMatchIn(t)) }
        .map { "$label: Dutch on an English screen: \"${it.replace('\n', '/')}\"" }
}
