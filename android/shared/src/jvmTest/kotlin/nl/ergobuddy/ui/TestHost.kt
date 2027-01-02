package nl.ergobuddy.ui

import nl.ergobuddy.AppHost
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.inMemoryErgoDatabase
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A host for tests and screenshots: in-memory database, fake file system, fixed clock (Monday 21 December 2026, 09:30 UTC). */
class TestHost(val now: Long = 1_797_845_400_000L, override val devices: nl.ergobuddy.device.DeviceManager = nl.ergobuddy.device.NoDeviceManager()) : AppHost {
    override val speaker: Speaker = SilentSpeaker
    /** A build with English, as a debug build is. */
    override var englishEnabled: Boolean = true
    /** The language of the "phone". */
    override var phoneLanguageTag: String? = "nl-NL"
    val fs = SynchronizedFileSystem()
    val db = inMemoryErgoDatabase().also { d -> nl.ergobuddy.testing.TestResources.register(AutoCloseable { d.close() }) }
    override val data: AppData = AppData(db, fs, "/sessions".toPath())
    override val appVersion: String = "0.1.0"
    /** Null as in a build without the account feature. */
    override var account: nl.ergobuddy.account.AccountController? = null
    var exported: Pair<String, String>? = null
    val opened = ArrayList<String>()
    var browserAvailable = true
    override fun openUrl(url: String): Boolean { opened += url; return browserAvailable }
    override fun nowMs(): Long = now
    override fun exportFile(fileName: String, mimeType: String, content: String) { exported = fileName to content }
    /** What the file picker returns; null = the user closes it. */
    var importFile: nl.ergobuddy.PickedFile? = null
    override fun pickImportFile(onPicked: (nl.ergobuddy.PickedFile) -> Unit) { importFile?.let(onPicked) }

    /** Every call of [onWorkoutActive], in order. */
    val activeCalls = ArrayList<Boolean>()
    override fun onWorkoutActive(active: Boolean) { activeCalls += active }
    override val imageSharing = nl.ergobuddy.share.FakeImageSharing()
    /** What was asked of the screen orientation, in order. */
    val orientationCalls = ArrayList<String>()
    override fun lockLandscape(locked: Boolean) { orientationCalls += if (locked) "landscape" else "free" }
    override fun releaseLandscapeWhenUpright() { orientationCalls += "until upright" }
    override fun onWorkoutBrief(title: String, text: String) = Unit
}
