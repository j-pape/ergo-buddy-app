import java.util.Properties
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The optional account at ergo-buddy.nl is part of every build: a build without it would drop the link of a user who has one. -PaccountEnabled=false
// leaves it out: then there is no Account page, nothing synchronises and the app does not have the INTERNET permission.
val accountEnabled = (project.findProperty("accountEnabled") as String?) != "false"

// Group workouts (samen roeien) are part of every build (since 0.3.0); -PgroupsEnabled=false leaves them out (and the App Link of the join page). They need the
// INTERNET permission of the account build, so without the account there are no groups either.
val groupsEnabled = accountEnabled && (project.findProperty("groupsEnabled") as String?) != "false"

// Schedules (from the website and the planner's own, through the account) are part of every build since 0.5.0; -PschedulesEnabled=false leaves them out. They need
// the account, so without it there are no schedules either.
val schedulesEnabled = accountEnabled && (project.findProperty("schedulesEnabled") as String?) != "false"

// The games (Race, Slingshot, Bingo, Climb, Dive, Tug, Command, Knockout) are on in every build, a release build included, unless -PraceEnabled=false (the name is from
// the time Race was the only game). tools/release/check-apk.sh reads the result from the APK (resource games_enabled) and the release script refuses a store build without them.
val raceEnabledRelease = (project.findProperty("raceEnabled") as String?) != "false"
val raceEnabledDebug = (project.findProperty("raceEnabled") as String?) != "false"

// English (and with it the name ErgMate): on in debug builds and tests, off in a release build until the recordings with the English voice are in.
// -PenglishEnabled=true/false sets it for a build; the release default is the line below. Off: always Dutch, no "Taal" under Settings, the name Ergo-Buddy.
val englishEnabledRelease = (project.findProperty("englishEnabled") as String?) == "true"
val englishEnabledDebug = (project.findProperty("englishEnabled") as String?) != "false"

// Release builds (docs/release.md). The version can be set for one build: -PappVersion=0.2.0 (the default below is what the code says).
val appVersion = (project.findProperty("appVersion") as String?) ?: "0.7.4"

// Signing of the release build: an untracked keystore.properties (see tools/release/create-keystore.sh). Looked up in android/signing/ (git ignores that
// folder; tools/release/build-release.sh puts the signing files there for the build and removes them afterwards) and then next to this project; the
// file name in it is relative to that folder. Without one the release APK is unsigned and the release script refuses to call it finished.
val signingFolder = listOf(File(rootProject.projectDir, "signing"), rootProject.projectDir).firstOrNull { File(it, "keystore.properties").isFile }
val signingProps = Properties().apply { signingFolder?.let { File(it, "keystore.properties").inputStream().use(::load) } }
// R8 (shrinking and obfuscation) is off unless -PreleaseMinify=true: nothing proves yet that Room, Ktor, serialization and BLE survive it (docs/release.md).
val releaseMinify = (project.findProperty("releaseMinify") as String?) == "true"
// A build for the public (store) must not contain voice clips of edge-tts: -PpublicRelease=true fails unless the clip manifest says azure.
val publicRelease = (project.findProperty("publicRelease") as String?) == "true"

/** The switch for English in one build type: for the code, for tools/release/check-apk.sh, and the name under the icon (see res/values/strings.xml). */
fun com.android.build.api.dsl.ApplicationBuildType.english(enabled: Boolean) {
    buildConfigField("boolean", "ENGLISH_ENABLED", "$enabled")
    resValue("bool", "english_enabled", "$enabled")
    manifestPlaceholders["appLabel"] = if (enabled) "@string/app_name" else "@string/app_name_dutch"
}

android {
    namespace = "nl.ergobuddy"
    compileSdk {
        version = release(37) { minorApiLevel = 1 } // Android 17 (API 37.1); the Compose 1.13 libraries require at least 37.1
    }

    defaultConfig {
        applicationId = "nl.ergobuddy"
        minSdk = 29 // Android 10
        targetSdk = 37 // Android 17
        versionName = appVersion
        // versionCode follows from versionName: major*1.000.000 + minor*10.000 + patch*100 + rebuild (-PversionBuild=N, 0-99)
        versionCode = versionName!!.split(".").map { it.toInt() }.let { (ma, mi, pa) -> ma * 1_000_000 + mi * 10_000 + pa * 100 } +
            ((project.findProperty("versionBuild") as String?)?.toInt() ?: 0)
        buildConfigField("String", "SYNC_BASE_URL", "\"\"") // fixed to ergo-buddy.nl, see SyncServer
        buildConfigField("boolean", "ACCOUNT_ENABLED", "$accountEnabled")
        buildConfigField("boolean", "GROUPS_ENABLED", "$groupsEnabled")
        buildConfigField("boolean", "SCHEDULES_ENABLED", "$schedulesEnabled")
        buildConfigField("boolean", "RACE_ENABLED", "$raceEnabledRelease")
        // the join link is only claimed by a build that can join (AndroidManifest.xml)
        resValue("bool", "groups_enabled", "$groupsEnabled")
        // for tools/release/check-apk.sh: whether the APK has schedules and whether it has the games
        resValue("bool", "schedules_enabled", "$schedulesEnabled")
        resValue("bool", "games_enabled", "$raceEnabledRelease")
    }

    signingConfigs {
        if (signingFolder != null && signingProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = File(signingFolder, signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
                // v2 for every phone from Android 10; v3 so that the key can be replaced later (key rotation) without a new package
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // next to the released app, not over it: a test build never touches the data or the account link of the real one (docs/release.md)
            applicationIdSuffix = ".debug"
            buildConfigField("boolean", "RACE_ENABLED", "$raceEnabledDebug")
            english(englishEnabledDebug)
            // for a local test server only: -PsyncBaseUrl=http://localhost:8787
            buildConfigField("String", "SYNC_BASE_URL", "\"${project.findProperty("syncBaseUrl") ?: ""}\"")
        }
        release {
            english(englishEnabledRelease)
            isDebuggable = false
            isMinifyEnabled = releaseMinify
            isShrinkResources = releaseMinify
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // the INTERNET permission is added or removed by an overlay on the main manifest, the same for every build type
    sourceSets {
        for (type in listOf("debug", "release")) {
            getByName(type).manifest.srcFile(if (accountEnabled) "src/accountOn/AndroidManifest.xml" else "src/accountOff/AndroidManifest.xml")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true // Robolectric: the database on Android's own SQLite
    }
}

// The voice clips (shared/src/commonMain/composeResources/files/voice/nl) may only be distributed publicly when they come from Azure Speech; clips of
// edge-tts (generate.mjs --engine edge) may not (docs/voice.md). A public build (-PpublicRelease=true) fails unless the manifest says azure.
val checkVoiceOrigin by tasks.registering {
    val manifest = rootProject.file("shared/src/commonMain/composeResources/files/voice/nl/manifest.json")
    inputs.files(manifest)
    doLast {
        if (!manifest.isFile) {
            if (publicRelease) throw GradleException("A public release has the recorded voice: add the clips first (tools/voice/add-clips.sh).")
            logger.lifecycle("No voice clips: the app speaks with the voice of the device.")
            return@doLast
        }
        val engine = Regex("\"engine\"\\s*:\\s*\"([^\"]*)\"").find(manifest.readText())?.groupValues?.get(1)
        if (publicRelease && engine != "azure") {
            throw GradleException("A public release may not contain the voice clips: the manifest says engine=${engine ?: "(missing)"}, only 'azure' is allowed. See docs/voice.md.")
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkVoiceOrigin) }

// English in a release build needs the complete recorded set: every line of tools/voice/phrases.en.json with its clip, and for a public build from
// Azure. Without English no English clip may go along. A debug build needs nothing: without clips the coach speaks with the voice of the device.
val checkEnglishVoice by tasks.registering {
    val clips = rootProject.file("shared/src/commonMain/composeResources/files/voice/en")
    val phrases = rootProject.file("../tools/voice/phrases.en.json")
    doLast {
        if (!englishEnabledRelease) {
            if (clips.exists()) throw GradleException("English is off in this release build, but there are English voice clips in $clips: remove that folder, or switch English on.")
            return@doLast
        }
        fun incomplete(why: String): Nothing = throw GradleException("English is switched on, but there is no complete English voice set: $why. See docs/voice.md.")
        val file = clips.resolve("manifest.json")
        if (!file.isFile) incomplete("no manifest.json in $clips")
        fun json(f: File) = groovy.json.JsonSlurper().parse(f, "UTF-8") as Map<*, *>
        val manifest = json(file)
        val wanted = json(phrases)["clips"] as Map<*, *>
        val recorded = (manifest["clips"] as List<*>).map { it as Map<*, *> }.associate { it["id"] to it["text"] }
        val wrong = wanted.keys.filter { recorded[it] != wanted[it] || !clips.resolve("$it.ogg").isFile }
        if (wrong.isNotEmpty()) incomplete("${wrong.size} of ${wanted.size} lines are missing or have another text, for example ${wrong.take(3)}")
        if (publicRelease && manifest["engine"] != "azure") incomplete("a public release needs Azure clips, the manifest says engine=${manifest["engine"]}")
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkEnglishVoice) }

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // a JVM per test class: Robolectric keeps static fields, such as the one database instance of the app, from one class to the next
    setForkEvery(1)
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":shared"))
    implementation(project(":storage"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Third-party libraries in the release APK, for the licences screen (Instellingen > Over > Licenties). The list is generated from what Gradle really resolves for
// the release runtime classpath and committed: `./gradlew :app:updateLicences` rewrites it, and `:app:checkLicences` (part of every release build) fails when a
// library is missing, no longer used, has another version, or has a licence this screen has no text for.
val licencesFile = rootProject.file("shared/src/commonMain/composeResources/files/licences/libraries.txt")
val licenceTextsDir = rootProject.file("shared/src/commonMain/composeResources/files/licences")

/** Resolved external libraries as "group:name|version|licence" lines, sorted. Licence names come from the POM (the parent POMs when needed). */
fun resolveLibraryLines(): List<String> {
    val ids = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
        .mapNotNull { it.id as? ModuleComponentIdentifier }.distinctBy { it.group + ":" + it.module }
    val poms = dependencies.createArtifactResolutionQuery().forComponents(ids).withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java).execute()
    val pomFiles = poms.resolvedComponents.associate { c -> c.id.displayName to c.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<org.gradle.api.artifacts.result.ResolvedArtifactResult>().firstOrNull()?.file }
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
    return ids.map { id ->
        val pom = pomFiles[id.displayName] ?: error("No POM for ${id.displayName}")
        val names = licenceNames(pom, 0).distinct()
        val licence = when {
            names.isEmpty() -> "UNKNOWN"
            names.all { it.contains("Apache", ignoreCase = true) } -> "Apache-2.0"
            else -> names.joinToString("+") { it.replace(' ', '_') }
        }
        "${id.group}:${id.module}|${id.version}|$licence"
    }.sorted()
}

tasks.register("updateLicences") {
    group = "verification"
    description = "Rewrites the committed list of third-party libraries of the release APK from the resolved dependencies."
    doLast {
        licencesFile.parentFile.mkdirs()
        licencesFile.writeText(resolveLibraryLines().joinToString("\n", postfix = "\n"))
        println("Wrote ${licencesFile.path}")
    }
}

val checkLicences = tasks.register("checkLicences") {
    group = "verification"
    description = "Fails when the committed library list differs from the resolved release dependencies, or a licence has no text."
    doLast {
        val expected = resolveLibraryLines()
        val actual = if (licencesFile.exists()) licencesFile.readLines().filter { it.isNotBlank() } else emptyList()
        val missing = expected - actual.toSet()
        val stale = actual - expected.toSet()
        val licences = expected.map { it.substringAfterLast('|') }.distinct()
        val noText = licences.filter { !File(licenceTextsDir, "$it.txt").exists() }
        if (missing.isNotEmpty() || stale.isNotEmpty() || noText.isNotEmpty()) {
            error(
                "The licence list is out of date. Run `:app:updateLicences` and commit the result.\n" +
                    "Missing or changed: $missing\nNo longer used: $stale\nLicences without a text file in ${licenceTextsDir.path}: $noText",
            )
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkLicences) }
