package nl.ergobuddy

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A store build has the games, the groups and the schedules. Android: the Gradle defaults say "on" and the APK carries the answer in a resource that
 * tools/release/check-apk.sh reads. iOS: the switches are constants in the main view controller.
 */
class GamesEnabledInStoreBuildTest {
    private fun source(vararg candidates: String): String {
        val file = candidates.map(::File).firstOrNull { it.isFile } ?: error("source not found: ${candidates.toList()}")
        return file.readText()
    }

    @Test fun theIosBuildHasGamesGroupsAndSchedules() {
        val text = source(
            "src/iosMain/kotlin/nl/ergobuddy/ios/MainViewController.kt",
            "shared/src/iosMain/kotlin/nl/ergobuddy/ios/MainViewController.kt",
            "android/shared/src/iosMain/kotlin/nl/ergobuddy/ios/MainViewController.kt",
        )
        for (name in listOf("RACE_ENABLED", "GROUPS_ENABLED", "SCHEDULES_ENABLED")) {
            assertTrue(Regex("""const val $name = true\b""").containsMatchIn(text), "$name must be true in the iOS build")
        }
    }

    @Test fun theAndroidReleaseDefaultsToGamesOnAndTellsTheApk() {
        val text = source("../app/build.gradle.kts", "app/build.gradle.kts", "android/app/build.gradle.kts")
        assertTrue(Regex("""val raceEnabledRelease = \(project.findProperty\("raceEnabled"\) as String\?\) != "false"""").containsMatchIn(text), "the default must be on")
        assertTrue(text.contains("""resValue("bool", "games_enabled", "${'$'}raceEnabledRelease")"""), "check-apk.sh reads games_enabled from the APK")
    }
}
