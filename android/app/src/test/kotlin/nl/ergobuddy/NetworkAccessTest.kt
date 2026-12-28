package nl.ergobuddy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The INTERNET permission exists for three things: the optional account at ergo-buddy.nl, group workouts, and the anonymous usage counts that are only sent after the
 * rower said yes. These tests hold the app to that from the outside; that the app makes no request before it is linked is tested in `UnlinkedAppTest` (the started
 * app) and in `:shared` (`AccountControllerTest`), and that nothing is counted or sent without a yes in `:shared` (`UsageTrackerTest`).
 */
class NetworkAccessTest {
    private fun mergedManifests(): List<String> {
        // the manifests of the variant under test; an earlier release build may have left its own behind
        val files = File("build/intermediates/merged_manifests/debug").walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList()
        assertTrue(files.isNotEmpty(), "no merged manifest found: run the unit tests through Gradle")
        return files.map { it.readText() }
    }

    private fun sources(vararg roots: String) = roots.flatMap { root ->
        val dir = File(root)
        assertTrue(dir.isDirectory, "$root not found")
        dir.walkTopDown().filter { it.extension == "kt" }.toList()
    }

    /** As built: without the account feature no network permission at all, with it INTERNET and nothing else. */
    @Test
    fun internetIsOnlyThereWithTheAccountFeature() {
        val expected = if (BuildConfig.ACCOUNT_ENABLED) listOf("android.permission.INTERNET") else emptyList()
        for (manifest in mergedManifests()) {
            val permissions = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
            val network = permissions.filter { name -> listOf("INTERNET", "NETWORK", "WIFI").any { it in name } }
            assertEquals(expected, network)
            assertTrue("android:allowBackup=\"false\"" in manifest)
            assertTrue("android:networkSecurityConfig=\"@xml/network_security_config\"" in manifest)
        }
    }

    @Test
    fun plainHttpIsOnlyPossibleInADebugBuildAndOnlyToTheTestServer() {
        val release = File("src/main/res/xml/network_security_config.xml").readText()
        assertFalse("cleartextTrafficPermitted=\"true\"" in release)
        val debug = File("src/debug/res/xml/network_security_config.xml").readText()
        val hosts = Regex("<domain [^>]*>([^<]+)</domain>").findAll(debug).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("localhost", "127.0.0.1", "10.0.2.2"), hosts)
    }

    /**
     * Four places open connections: the account's sync client, the report of the usage counts, and for group workouts the API client and the connection to the relay. Anything new
     * that goes over the network has to show up here, and so does whoever creates one of them.
     */
    @Test
    fun onlyTheKnownClientsOpenConnections() {
        val all = sources("src/main/kotlin", "../shared/src/commonMain", "../shared/src/androidMain", "../storage/src/commonMain", "../core/src/commonMain")
        val network = Regex("HttpClient\\(|HttpURLConnection|openConnection\\(|java\\.net\\.(URL|Socket)\\b|\\bSocket\\(|OkHttp|WebView|DownloadManager")
        // comments may talk about these things
        fun code(file: File) = file.readText().replace(Regex("/\\*[\\s\\S]*?\\*/|(?<!:)//[^\n]*"), "")
        fun filesWith(pattern: Regex) = all.filter { pattern.containsMatchIn(code(it)) }.map { it.name }.sorted()
        assertEquals(listOf("HttpGroupApi.kt", "HttpSyncApi.kt", "HttpUsageApi.kt", "KtorRelayDialer.kt", "RelayEngine.android.kt"), filesWith(network))
        assertEquals(listOf("AccountSetup.kt", "HttpSyncApi.kt"), filesWith(Regex("HttpSyncApi\\(")))
        // made in one place, only when group workouts are built in; `GroupController` uses them on the user's request only
        assertEquals(listOf("AppGraph.kt", "HttpGroupApi.kt"), filesWith(Regex("HttpGroupApi\\(")))
        assertEquals(listOf("AppGraph.kt", "KtorRelayDialer.kt"), filesWith(Regex("KtorRelayDialer\\(")))
        // the third purpose: made in one place, and a report is only sent by the tracker, which sends nothing before a yes (`UsageTrackerTest`)
        assertEquals(listOf("AppGraph.kt", "HttpUsageApi.kt"), filesWith(Regex("HttpUsageApi\\(")))
        assertEquals(listOf("Usage.kt"), filesWith(Regex("\\bapi\\.send\\(")))
    }
}
