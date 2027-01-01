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
}
