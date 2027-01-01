package nl.ergobuddy.speech

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.VoiceTemplates
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The recorded clips in the resources match the template table, the manifest and each other. Without clips (a plain checkout) nothing to check. */
class VoiceFilesTest {
    private val dir = File("src/commonMain/composeResources/files/voice/nl")
    private val files = dir.listFiles().orEmpty().filter { it.name.endsWith(".ogg") }.associateBy { it.name.removeSuffix(".ogg") }
    private val manifest = File(dir, "manifest.json").takeIf { it.isFile }?.readText().orEmpty()
    private val present = manifest.isNotEmpty()
    private val manifestIds = Regex("\"id\": \"([a-z0-9_]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()

    @Test
    fun everyRequiredClipHasAFileAndViceVersa() {
        if (!present) return println("no voice clips: skipped")
        val required = VoiceTemplates.of(Language.DUTCH).requiredClips().keys
        assertEquals(required, files.keys, "clips on disk differ from the template table: run tools/voice/generate.mjs")
        assertTrue(files.values.all { it.length() > 500 }, "an empty or truncated clip")
    }

    @Test
    fun manifestListsExactlyTheFiles() {
        if (!present) return println("no voice clips: skipped")
        assertEquals(files.keys, manifestIds)
    }

    @Test
    fun manifestTextsMatchTheTemplateTexts() {
        if (!present) return println("no voice clips: skipped")
        for ((id, text) in VoiceTemplates.of(Language.DUTCH).requiredClips()) {
            assertTrue(manifest.contains("\"text\": \"${text.replace("\"", "\\\"")}\""), "manifest text for $id differs: $text")
        }
    }

    @Test
    fun totalSizeStaysSmall() {
        if (!present) return println("no voice clips: skipped")
        assertTrue(files.values.sumOf { it.length() } < 6_000_000, "voice clips exceed 6 MB")
    }

    @Test
    fun noZoneClipIsSynthesisedWithThePlainSpelling() {
        if (!present) return println("no voice clips: skipped")
        // the voice reads "zone" with a long o; the pronunciation map (tools/voice/voice.config.json) feeds it "zône" instead, the text stays "zone"
        val word = Regex("(?i)\\bzone\\b")
        val synth = Regex("\"id\": \"([a-z0-9_]+)\",\\s*\"text\": \"[^\"]*\",\\s*(?:\"synthesisText\": \"([^\"]*)\",)?").findAll(manifest)
            .associate { it.groupValues[1] to it.groupValues[2] }
        var checked = 0
        for ((id, text) in VoiceTemplates.of(Language.DUTCH).requiredClips()) {
            if (!word.containsMatchIn(text)) continue
            checked++
            val spoken = synth[id].orEmpty()
            assertTrue(spoken.isNotEmpty(), "$id is synthesised without the pronunciation map: $text")
            assertTrue(!word.containsMatchIn(spoken) && spoken.contains("zône", ignoreCase = true), "$id still has the plain spelling: $spoken")
        }
        assertTrue(checked > 50, "expected many zone clips, found $checked")
    }

    @Test
    fun pronunciationMapIsOnlyInTheConfigNotInTheTemplates() {
        assertTrue(VoiceTemplates.of(Language.DUTCH).requiredClips().values.none { it.contains("zône", ignoreCase = true) }, "displayed and fallback texts keep the normal spelling")
    }

    @Test
    fun theManifestSaysWhereTheClipsComeFrom() {
        if (!present) return println("no voice clips: skipped")
        // a public release (-PpublicRelease=true) fails unless this says azure: edge-tts clips may not be distributed publicly (docs/voice.md)
        val engine = Regex("\"engine\": \"([a-z]+)\"").find(manifest)?.groupValues?.get(1)
        assertTrue(engine == "edge" || engine == "azure", "manifest.json has no engine (edge or azure): $engine")
    }
}
