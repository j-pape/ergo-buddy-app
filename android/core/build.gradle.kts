// :core = pure logic (erg parsers, workout model, live workout engine, motivation rules, zones): Kotlin Multiplatform, no platform dependencies.
// Production code lives entirely in commonMain.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }
    // iOS targets: build only on macOS; on Linux/Docker Gradle skips them (see kotlin.native.ignoreDisabledTargets in gradle.properties).
    iosArm64()
    iosSimulatorArm64()
    // Only to be able to check Kotlin/Native without a Mac too (compile + run commonTest native in Docker/Linux); not in the app.
    linuxX64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json) // reading workouts in the exchange format; the runtime only, no compiler plugin
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(project.dependencies.platform(libs.junit.bom))
            implementation(libs.junit.jupiter)
            runtimeOnly(libs.junit.platform.launcher)
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
    // -PexportPhrases=true makes PhraseManifestTest rewrite tools/voice/phrases.nl.json from the Kotlin template table
    systemProperty("ergobuddy.exportPhrases", providers.gradleProperty("exportPhrases").orElse("").get())
    // -PexportLibrary=true makes WebLibraryExportTest rewrite the website's library from WorkoutLibrary
    systemProperty("ergobuddy.exportLibrary", providers.gradleProperty("exportLibrary").orElse("").get())
    // -PexportScheduleLimits=true makes ScheduleLimitsTest rewrite contracts/schedule-limits.json from the planner
    systemProperty("ergobuddy.exportScheduleLimits", providers.gradleProperty("exportScheduleLimits").orElse("").get())
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
