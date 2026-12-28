package nl.ergobuddy.account

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.sync.DeviceInfo
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Both platforms make their account through [createAccountController] and nothing else, so neither can leave out the version header, the switch for
 * schedules or the UTC offset (iOS did, once). The source of the two platform files is read: this fails when one builds an [AccountController] or an
 * [HttpSyncApi] itself, or stops passing what the factory needs.
 */
class PlatformAccountTest {
    private fun source(vararg candidates: String): String = candidates.map { File(it) }.firstOrNull { it.exists() }?.readText()
        ?: error("source not found: ${candidates.toList()}")

    private val android get() = source("../app/src/main/kotlin/nl/ergobuddy/AppGraph.kt", "app/src/main/kotlin/nl/ergobuddy/AppGraph.kt")
    private val ios get() = source("src/iosMain/kotlin/nl/ergobuddy/ios/MainViewController.kt", "shared/src/iosMain/kotlin/nl/ergobuddy/ios/MainViewController.kt")

    @Test fun bothPlatformsMakeTheAccountThroughTheOneFactoryWithEverythingItNeeds() {
        for ((name, text) in listOf("android" to android, "ios" to ios)) {
            assertTrue("createAccountController(" in text, "$name uses the factory")
            assertTrue(!Regex("""(?<![A-Za-z])AccountController\(""").containsMatchIn(text.replace("createAccountController(", "")), "$name builds no AccountController itself")
            assertTrue("HttpSyncApi(" !in text, "$name builds no HttpSyncApi itself")
            assertTrue("schedulesEnabled =" in text, "$name says whether schedules are on")
            assertTrue("utcOffsetMinutes =" in text, "$name gives the UTC offset")
        }
        assertTrue("BuildConfig.SCHEDULES_ENABLED" in android)
        assertTrue("SCHEDULES_ENABLED" in ios && "schedulesEnabled = SCHEDULES_ENABLED" in ios)
        assertTrue("appVersion = version" in ios, "iOS sends the version it was given")
    }

    @Test fun theVersionOfIosIsTheOneOfTheBundleAndBothPlatformsHaveTheSameVersion() {
        // the iOS project is next to android/ in a checkout (CI); the build container only has android/
        org.junit.Assume.assumeTrue(File("../../iosApp/project.yml").exists() || File("iosApp/project.yml").exists())
        val swift = source("../../iosApp/Sources/App.swift", "iosApp/Sources/App.swift")
        assertTrue("CFBundleShortVersionString" in swift)
        val plist = source("../../iosApp/Info.plist", "iosApp/Info.plist")
        assertTrue("<key>CFBundleShortVersionString</key><string>\$(MARKETING_VERSION)</string>" in plist)
        val yml = source("../../iosApp/project.yml", "iosApp/project.yml")
        val gradle = source("../app/build.gradle.kts", "app/build.gradle.kts")
        val iosVersion = Regex("""MARKETING_VERSION: "([0-9.]+)"""").find(yml)!!.groupValues[1]
        val androidVersion = Regex("""val appVersion = .*\?: "([0-9.]+)"""").find(gradle)!!.groupValues[1]
        assertEquals(androidVersion, iosVersion)
    }

    @Test fun theFactoryMakesTheApiSendTheVersionOfTheDevice() = runBlocking {
        val server = TestServer { Response(204) }
        try {
            val api = syncApiFor(server.url, DeviceInfo("iPhone", "ios", "0.5.0"))
            api.deleteSchedule("t", "s")
            assertEquals("0.5.0", server.requests.single().headers["x-app-version"])
            api.close()
            // a platform that could not tell its version sends no header rather than an empty one
            val blank = syncApiFor(server.url, DeviceInfo("iPhone", "ios", ""))
            blank.deleteSchedule("t", "s")
            assertEquals(null, server.requests.last().headers["x-app-version"])
            blank.close()
        } finally {
            server.close()
        }
    }

    @Test fun theFactoryPassesTheSwitchAndTheOffsetOn() = runBlocking {
        val db = inMemoryErgoDatabase()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val data = AppData(db, FakeFileSystem(), "/s".toPath())
            assertTrue(createAccountController(data, "http://127.0.0.1:9", DeviceInfo("p", "ios", "0.5.0"), true, { 1L }, { 60 }, scope).schedulesEnabled)
            assertTrue(!createAccountController(data, "http://127.0.0.1:9", DeviceInfo("p", "ios", "0.5.0"), false, { 1L }, { 60 }, scope).schedulesEnabled)
        } finally {
            // the controllers watch the database on this scope: they end first, or the CI run fails some tests later with "Database is closed" in the next runTest
            scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
            db.close()
        }
    }
}
