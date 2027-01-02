import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact

// :shared = the shared app layer (Compose Multiplatform): screens, theme and texts for Android and iOS.
//
// Android target: the AGP 9 plugin `com.android.kotlin.multiplatform.library` (with AGP 9, `com.android.library` no longer combines with the
// Kotlin Multiplatform plugin).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    androidLibrary {
        namespace = "nl.ergobuddy.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 1 } // same as :app (the Compose 1.13 libraries require at least 37.1)
        }
        minSdk = 29
        androidResources { enable = true } // needed for Compose Resources on Android
    }

    // JVM target: only for tests and screenshots of the screens (Compose Desktop renders headless in Docker/CI); the app uses the android and iOS targets.
    jvm()

    // iOS framework for the Xcode app (iosApp/). On Linux/Docker, Gradle skips the iOS targets (kotlin.native.ignoreDisabledTargets).
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = false
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(project(":storage"))
            api(libs.kotlinx.coroutines.core)
            api(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.backhandler)
            api(compose.components.resources) // api: :app uses StringResource and getString (publicResClass)
            // the optional account (sync): the HTTP client with the smallest engine per platform, JSON by hand (no compiler plugin)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets) // group workouts: the connection to the relay
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.android) // HttpURLConnection: no second HTTP stack for the requests
            // only for the group relay: the Android engine has no WebSockets. OkHttp uses the platform's TLS and the network security config.
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.android) // the same engine works on the JVM (tests of the HTTP client)
            implementation(libs.ktor.client.okhttp)
        }
        jvmTest.dependencies {
            implementation(libs.okio.fakefilesystem)
            implementation(compose.desktop.currentOs)
        }
    }
}

compose.resources {
    packageOfResClass = "nl.ergobuddy.shared.resources"
    generateResClass = always
    publicResClass = true
}

tasks.withType<Test>().configureEach {
    // The screenshot tests draw in software, one thread each, so more test JVMs help: `-Pergobuddy.testForks=2`. Not the default: each needs up to
    // 2 GB with its native memory, and with two the build ran out of memory in a 5 GB container.
    maxParallelForks = providers.gradleProperty("ergobuddy.testForks").orNull?.toIntOrNull() ?: 1
    // a fixed heap, so that the build does not take more in a bigger container
    maxHeapSize = "1g"
    // where the screenshot test writes its PNGs (see ScreenshotTest)
    // the language of the "phone" in the tests: the existing tests show Dutch; a test of English sets the app language itself
    systemProperty("user.language", "nl")
    systemProperty("user.country", "NL")
    systemProperty("ergobuddy.screenshotDir", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    // An uncaught exception in a coroutine of an earlier test only fails the next `runTest` (UncaughtExceptionsBeforeTest), and Gradle does not show
    // standard error of passing tests: print what LoudExceptionHandler reports, so that the original exception and its stack are in the build log.
    addTestOutputListener(object : org.gradle.api.tasks.testing.TestOutputListener {
        private var inReport = false
        override fun onOutput(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor, outputEvent: org.gradle.api.tasks.testing.TestOutputEvent) {
            if (outputEvent.destination != org.gradle.api.tasks.testing.TestOutputEvent.Destination.StdErr) return
            val text = outputEvent.message
            if ("[UNCAUGHT" in text) inReport = true
            if (inReport) System.err.print(text)
            if ("[END-UNCAUGHT]" in text) inReport = false
        }
    })
}

// Third-party libraries in the iPhone app (Instellingen > Over > Licenties), the counterpart of `:app:updateLicences` for Android. The list is generated from what
// Gradle resolves for the iosArm64 klibs that the `Shared` framework is linked from (resolvable on Linux, no Mac needed), plus the parts that are not Gradle
// dependencies (below), and committed as libraries-ios.txt: `./gradlew :shared:updateIosLicences` rewrites it; `:shared:checkIosLicences` fails when a library
// is missing, no longer used, has another version, or has a licence this screen has no text for. The Android list and its tasks are not touched.
val iosLicencesFile = layout.projectDirectory.file("src/commonMain/composeResources/files/licences/libraries-ios.txt").asFile
val iosLicenceTextsDir = layout.projectDirectory.dir("src/commonMain/composeResources/files/licences").asFile

/** The Kotlin/Native runtime in the framework: it comes with the compiler, not from Maven. */
val iosKotlinNativePart = "org.jetbrains.kotlin:kotlin-native-stdlib|${libs.versions.kotlin.get()}|Apache-2.0"

/**
 * Native code that is linked into the framework as static libraries inside a klib (Skia and the libraries it uses inside Skiko, SQLite inside
 * sqlite-bundled). The POMs say nothing about them, so they are listed here per static library; a library that is not mapped fails the build, so that a
 * new part cannot get into the app without a licence. Value: the list line without the version ("name|licence").
 */
val iosStaticParts = mapOf(
    "libskia.a" to "Skia:skia|BSD-3-Clause",
    "libskia_ganesh_ext.a" to "Skia:skia|BSD-3-Clause",
    "libskparagraph.a" to "Skia:skia|BSD-3-Clause",
    "libskresources.a" to "Skia:skia|BSD-3-Clause",
    "libskshaper.a" to "Skia:skia|BSD-3-Clause",
    "libskunicode_core.a" to "Skia:skia|BSD-3-Clause",
    "libsvg.a" to "Skia:skia|BSD-3-Clause",
    "skiko-native-bridges-ios-arm64.a" to "Skiko:skiko-native-bridges|Apache-2.0",
    "libskunicode_icu.a" to "ICU:icu|Unicode-3.0",
    "libicu.a" to "ICU:icu|Unicode-3.0",
    "libharfbuzz.a" to "HarfBuzz:harfbuzz|HarfBuzz",
    "libexpat.a" to "Expat:expat|Expat",
    "libjpeg.a" to "libjpeg-turbo:libjpeg-turbo|libjpeg-turbo",
    "libpng.a" to "libpng:libpng|libpng-2.0",
    "libzlib.a" to "zlib:zlib|Zlib",
    "libwebp.a" to "libwebp:libwebp|libwebp",
    "libwebp_sse41.a" to "libwebp:libwebp|libwebp",
    "libdng_sdk.a" to "Adobe DNG SDK:dng-sdk|DNG-SDK",
    "libpiex.a" to "piex:piex|Apache-2.0",
    "libandroidXBundledSqlite.a" to "SQLite:sqlite|Public-Domain",
    "libCMPUIKitObjcUtils.a" to "", // Compose Multiplatform's own code: the klib is already in the list with its POM licence
)

/** "name|licence" lines of the static libraries inside the klibs that the iOS framework is linked from, with the version of the klib that carries them. */
fun iosStaticPartLines(klibs: Collection<File>): List<String> {
    val unmapped = mutableListOf<String>()
    val lines = klibs.filter { it.extension == "klib" }.flatMap { klib ->
        val version = klib.name.substringAfterLast('-').removeSuffix(".klib")
        val holder = if (klib.name.startsWith("skiko")) "Skiko $version" else "sqlite-bundled $version"
        ZipFile(klib).use { zip ->
            zip.entries().asSequence().map { it.name }.filter { it.contains("/ios_arm64/included/") && it.endsWith(".a") }.mapNotNull { entry ->
                val lib = entry.substringAfterLast('/')
                val part = iosStaticParts[lib]
                if (part == null) unmapped += "$lib (in ${klib.name})"
                part?.takeIf { it.isNotEmpty() }?.let { it.substringBefore('|') + "|$holder|" + it.substringAfter('|') }
            }.toList()
        }
    }
    if (unmapped.isNotEmpty()) error("Static libraries without a licence in iosStaticParts (shared/build.gradle.kts): $unmapped")
    return lines
}

/** Resolved external libraries of the iOS framework as "group:name|version|licence" lines, sorted. Licence names come from the POM (the parent POMs when needed). */
fun resolveIosLibraryLines(): List<String> {
    val klibConfiguration = configurations.getByName("iosArm64CompileKlibraries")
    val ids = klibConfiguration.incoming.resolutionResult.allComponents
        .mapNotNull { it.id as? ModuleComponentIdentifier }.distinctBy { it.group + ":" + it.module }
    val poms = dependencies.createArtifactResolutionQuery().forComponents(ids).withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java).execute()
    val pomFiles = poms.resolvedComponents.associate { c ->
        c.id.displayName to c.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<org.gradle.api.artifacts.result.ResolvedArtifactResult>().firstOrNull()?.file
    }
    val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
    fun parse(f: java.io.File) = factory.newDocumentBuilder().parse(f).documentElement
    fun children(e: org.w3c.dom.Element, name: String) = (0 until e.childNodes.length).map { e.childNodes.item(it) }.filterIsInstance<org.w3c.dom.Element>().filter { it.tagName == name }
    fun licenceNames(pom: java.io.File, depth: Int): List<String> {
        val root = parse(pom)
        val own = children(root, "licenses").flatMap { children(it, "license") }.flatMap { children(it, "name") }.map { it.textContent.trim() }
        if (own.isNotEmpty() || depth > 3) return own
        val parent = children(root, "parent").firstOrNull() ?: return emptyList()
        fun v(n: String) = children(parent, n).first().textContent.trim()
        val dep = dependencies.create("${v("groupId")}:${v("artifactId")}:${v("version")}@pom")
        return licenceNames(configurations.detachedConfiguration(dep).singleFile, depth + 1)
    }
    val resolved = ids.map { id ->
        val pom = pomFiles[id.displayName] ?: error("No POM for ${id.displayName}")
        val names = licenceNames(pom, 0).distinct()
        val licence = when {
            names.isEmpty() -> "UNKNOWN"
            names.all { it.contains("Apache", ignoreCase = true) } -> "Apache-2.0"
            else -> names.joinToString("+") { it.replace(' ', '_') }
        }
        "${id.group}:${id.module}|${id.version}|$licence"
    }
    return (resolved + iosKotlinNativePart + iosStaticPartLines(klibConfiguration.files)).distinct().sorted()
}

tasks.register("updateIosLicences") {
    group = "verification"
    description = "Rewrites the committed list of third-party libraries of the iPhone app from the resolved iOS dependencies."
    doLast {
        iosLicencesFile.writeText(resolveIosLibraryLines().joinToString("\n", postfix = "\n"))
        println("Wrote ${iosLicencesFile.path}")
    }
}

val checkIosLicences = tasks.register("checkIosLicences") {
    group = "verification"
    description = "Fails when the committed iPhone library list differs from the resolved iOS dependencies, or a licence has no text."
    doLast {
        val expected = resolveIosLibraryLines()
        val actual = if (iosLicencesFile.exists()) iosLicencesFile.readLines().filter { it.isNotBlank() } else emptyList()
        val missing = expected - actual.toSet()
        val stale = actual - expected.toSet()
        val noText = expected.map { it.substringAfterLast('|') }.distinct().filter { !File(iosLicenceTextsDir, "$it.txt").exists() }
        if (missing.isNotEmpty() || stale.isNotEmpty() || noText.isNotEmpty()) {
            error(
                "The iPhone licence list is out of date. Run `:shared:updateIosLicences` and commit the result.\n" +
                    "Missing or changed: $missing\nNo longer used: $stale\nLicences without a text file in ${iosLicenceTextsDir.path}: $noText",
            )
        }
    }
}
// Run with the tests on Linux (a new iOS dependency without a licence fails there) and before the framework is built on a Mac.
tasks.matching { it.name == "jvmTest" || it.name == "check" || it.name.startsWith("link") && it.name.contains("Framework") }.configureEach { dependsOn(checkIosLicences) }

// Compose copies its resources into the Android assets without removing what is gone there: a voice clip that was taken out (English switched off for
// this build) would stay in the APK. So the copy starts from an empty folder.
tasks.matching { it.name.startsWith("copy") && it.name.endsWith("ComposeResourcesToAndroidAssets") }.configureEach {
    doFirst { outputs.files.forEach { it.deleteRecursively() } }
}
