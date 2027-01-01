package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeps tools/voice/phrases.nl.json (what the voice tooling records) in sync with the Kotlin template table.
 * Regenerate with: `gradle :core:jvmTest --tests '*PhraseManifestTest*' -PexportPhrases=true`.
 */
class PhraseManifestTest {
    private val file: File = listOf("../../tools/voice/phrases.nl.json", "/tools/voice/phrases.nl.json").map { File(it) }.firstOrNull { it.parentFile.isDirectory }
        ?: error("tools/voice not found")

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun render(clips: Map<String, String>): String = buildString {
        append("{\n \"clips\": {\n")
        append(clips.entries.joinToString(",\n") { "  \"${esc(it.key)}\": \"${esc(it.value)}\"" })
        append("\n }\n}\n")
    }

    @Test
    fun phraseFileMatchesTheTemplateTable() {
        val expected = render(VoiceTemplates.of(Language.DUTCH).requiredClips())
        if (System.getProperty("ergobuddy.exportPhrases") == "true") file.writeText(expected)
        assertEquals(expected, file.readText(), "phrases.nl.json is out of date: regenerate with -PexportPhrases=true")
        assertTrue(expected.length > 10_000)
    }
}
