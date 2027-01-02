package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeps tools/voice/phrases.nl.json and phrases.en.json (what the voice tooling records) in sync with the Kotlin template tables.
 * Regenerate with: `gradle :core:jvmTest --tests '*PhraseManifestTest*' -PexportPhrases=true`.
 */
class PhraseManifestTest {
    private fun file(language: Language): File = listOf("../../tools/voice", "/tools/voice").map { File(it) }.firstOrNull { it.isDirectory }
        ?.resolve("phrases.${language.tag}.json") ?: error("tools/voice not found")

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun render(clips: Map<String, String>): String = buildString {
        append("{\n \"clips\": {\n")
        append(clips.entries.joinToString(",\n") { "  \"${esc(it.key)}\": \"${esc(it.value)}\"" })
        append("\n }\n}\n")
    }

    @Test
    fun phraseFilesMatchTheTemplateTables() {
        for (language in Language.entries) {
            val file = file(language)
            val expected = render(VoiceTemplates.of(language).requiredClips())
            if (System.getProperty("ergobuddy.exportPhrases") == "true") file.writeText(expected)
            assertEquals(expected, file.readText(), "${file.name} is out of date: regenerate with -PexportPhrases=true")
            assertTrue(expected.length > 10_000)
        }
    }
}
