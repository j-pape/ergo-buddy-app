package nl.ergobuddy.ios

import kotlinx.cinterop.ExperimentalForeignApi
import nl.ergobuddy.PickedFile
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.lastPathComponent
import platform.Foundation.writeToURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject

/** What the app host does with the system UI of iOS: share sheet, file picker, links. Main thread. */
@OptIn(ExperimentalForeignApi::class)
internal object IosHostActions {
    private const val MAX_IMPORT_BYTES = 50 * 1024 * 1024

    /** Opens the share sheet with a text. */
    fun shareText(text: String): Boolean {
        val top = topViewController() ?: return false
        top.presentViewController(UIActivityViewController(activityItems = listOf(text), applicationActivities = null), animated = true, completion = null)
        return true
    }

    /** Lets the user save [content] as a file: the share sheet of a temporary file (it offers "Save to Files"). */
    fun exportFile(fileName: String, content: String) {
        val top = topViewController() ?: return
        val dir = NSTemporaryDirectory() + "ergo-export/"
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val url = NSURL.fileURLWithPath(dir + fileName)
        if (!content.encodeToByteArray().toNSData().writeToURL(url, atomically = true)) return
        top.presentViewController(UIActivityViewController(activityItems = listOf(url), applicationActivities = null), animated = true, completion = null)
    }

    /** Opens [url] with the system (browser, mail); false when nothing can open it. */
    fun openUrl(url: String): Boolean {
        val target = NSURL.URLWithString(url) ?: return false
        // no canOpenURL: for schemes other than http(s) it only answers for schemes declared in the Info.plist (mailto), and the system shows its own answer anyway
        UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any?>(), completionHandler = null)
        return true
    }

    /** The Settings page of this app (where a denied Bluetooth permission can be changed). */
    fun openAppSettings() {
        NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) }
    }

    private var picker: ImportPicker? = null

    /** The system file picker; [onPicked] is not called when the user cancels. The file is copied by the system into the app, then read as text (not above 50 MB). */
    fun pickImportFile(onPicked: (PickedFile) -> Unit) {
        val top = topViewController() ?: return
        val delegate = ImportPicker(onPicked) { picker = null }
        picker = delegate
        val controller = UIDocumentPickerViewController(documentTypes = listOf("public.item"), inMode = UIDocumentPickerMode.UIDocumentPickerModeImport)
        controller.delegate = delegate
        top.presentViewController(controller, animated = true, completion = null)
    }

    private class ImportPicker(private val onPicked: (PickedFile) -> Unit, private val done: () -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
            done()
            if (url == null) return
            val data = NSData.dataWithContentsOfURL(url)
            val text = if (data == null || data.length > MAX_IMPORT_BYTES.toULong()) null else NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
            onPicked(PickedFile(url.lastPathComponent ?: "", text))
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done()
    }
}
