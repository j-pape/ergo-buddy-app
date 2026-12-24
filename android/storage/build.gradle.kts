// :storage = database and file storage: Room KMP (profile, devices, sessions with block results) and Okio for the sample series of a session.
// No Compose: only :core plus Room/Okio. Targets: android (framework SQLite), jvm (tests: bundled SQLite), iosArm64/iosSimulatorArm64 (bundled SQLite),
// linuxX64 (only to check Kotlin/Native on Linux). Same set-up as roei-coach's :storage.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.ksp)
}

kotlin {
    androidLibrary {
        namespace = "nl.ergobuddy.storage"
        compileSdk {
            version = release(37) { minorApiLevel = 1 } // same as :app and :shared
        }
        minSdk = 29
    }
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    iosArm64()
    iosSimulatorArm64()
    // Only to be able to check Kotlin/Native without a Mac too (compile and run the tests in Docker/Linux); not in the app.
    linuxX64()

    compilerOptions {
        freeCompilerArgs.addAll("-Xexpect-actual-classes", "-opt-in=kotlin.uuid.ExperimentalUuidApi", "-opt-in=kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.room.runtime)
            api(libs.okio)
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json) // reading an export back (import); the runtime only, no compiler plugin
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.okio.fakefilesystem)
            implementation(libs.kotlinx.coroutines.test)
        }
        nativeMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        jvmMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        jvmTest.dependencies {
            implementation(libs.room.testing)
        }
    }
}

ksp {
    // exported schemas of the Room database, in git: every schema change needs a migration, tested against the previous schema
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Room compiler per target (KSP); the iOS configurations only exist if the target is active on this platform (on Linux Kotlin skips them)
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
    listOf("kspIosArm64", "kspIosSimulatorArm64", "kspLinuxX64").forEach { name ->
        if (configurations.findByName(name) != null) add(name, libs.room.compiler)
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
