package nl.ergobuddy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Sharing the images of a workout reaches exactly one cache folder, read-only through a grant, and needs no storage permission. */
class ShareScopeTest {
    private fun mergedManifest(): String {
        val files = File("build/intermediates/merged_manifests/debug").walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList()
        assertTrue(files.isNotEmpty(), "no merged manifest found: run the unit tests through Gradle")
        return files.first().readText()
    }

    @Test
    fun theFileProviderIsPrivateAndGrantsPerUri() {
        val m = mergedManifest()
        val provider = Regex("<provider[^>]*androidx.core.content.FileProvider[^>]*>", RegexOption.DOT_MATCHES_ALL).find(m)?.value ?: error("no FileProvider in the manifest")
        assertTrue("android:exported=\"false\"" in provider, provider)
        assertTrue("android:grantUriPermissions=\"true\"" in provider, provider)
        assertTrue("${BuildConfig.APPLICATION_ID}.share\"" in provider, provider)
        assertEquals(1, Regex("androidx.core.content.FileProvider").findAll(m).count(), "exactly one FileProvider")
    }

    @Test
    fun onlyTheShareFolderInTheCacheCanBeReached() {
        val xml = File("src/main/res/xml/share_paths.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val entries = Regex("<(cache-path|files-path|external-path|external-files-path|external-cache-path|root-path|external-media-path)\\b([^>]*)/?>").findAll(xml).toList()
        assertEquals(1, entries.size, "one entry only: $xml")
        assertEquals("cache-path", entries.single().groupValues[1])
        assertTrue("path=\"share-images/\"" in entries.single().groupValues[2], entries.single().value)
        assertEquals(AndroidImageSharing.CACHE_FOLDER + "/", "share-images/")
    }

    @Test
    fun noStoragePermissionIsAdded() {
        val permissions = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(mergedManifest()).map { it.groupValues[1] }.toList()
        assertFalse(permissions.any { "STORAGE" in it || "READ_MEDIA" in it || "MANAGE_EXTERNAL" in it }, permissions.toString())
    }

    @Test
    fun theGalleryFolderIsOurOwn() {
        assertEquals("Pictures/Ergo-Buddy", AndroidImageSharing.FOLDER)
    }

    @Test
    fun oldSharedFilesAreRemoved(@org.junit.jupiter.api.io.TempDir dir: File) {
        val old = File(dir, "old.png").apply { writeText("x"); setLastModified(1_000L) }
        val fresh = File(dir, "fresh.png").apply { writeText("x") }
        AndroidImageSharing.removeOld(dir, nowMs = System.currentTimeMillis())
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }
}
