package nl.ergobuddy.language

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every language has every screen text: Compose Resources would silently show the Dutch text for a missing one. The workout categories are among
 * these texts; the names of built-in content are in `ContentTexts` in :core.
 */
class StringsCompleteTest {
    private val resources = File("src/commonMain/composeResources")
    private val key = Regex("""<(?:string|string-array|plurals) name="([^"]+)"""")

    private fun keys(folder: File): Set<String> =
        folder.listFiles().orEmpty().filter { it.extension == "xml" }.flatMap { f -> key.findAll(f.readText()).map { it.groupValues[1] } }.toSet()

    @Test
    fun everyLanguageHasEveryString() {
        val dutch = keys(resources.resolve("values"))
        assertTrue("cat_drempel" in dutch && dutch.size > 300)
        for (folder in resources.listFiles().orEmpty().filter { it.name.startsWith("values-") }) {
            assertEquals(emptySet(), dutch - keys(folder), folder.name)
        }
    }

    /** Key to the arguments its text takes (`1s 2d`), for every string of a folder. */
    private fun arguments(folder: File): Map<String, List<String>> =
        folder.listFiles().orEmpty().filter { it.extension == "xml" }.flatMap { f ->
            Regex("""<string name="([^"]+)">(.*?)</string>|<string name="([^"]+)"\s*/>""", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).map { m ->
                m.groupValues[1].ifEmpty { m.groupValues[3] } to Regex("""%(\d+)\$([sd])""").findAll(m.groupValues[2]).map { it.groupValues[1] + it.groupValues[2] }.distinct().sorted().toList()
            }
        }.toMap()

    @Test
    fun everyLanguageTakesTheSameArguments() {
        val dutch = arguments(resources.resolve("values"))
        for (folder in resources.listFiles().orEmpty().filter { it.name.startsWith("values-") }) {
            val other = arguments(folder)
            assertEquals(emptyList(), dutch.keys.filter { dutch[it] != other[it] }.map { "$it: ${dutch[it]} != ${other[it]}" }, folder.name)
        }
    }
}
