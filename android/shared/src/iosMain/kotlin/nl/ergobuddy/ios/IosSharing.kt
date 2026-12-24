package nl.ergobuddy.ios

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import nl.ergobuddy.ImageSharing
import nl.ergobuddy.PngImage
import nl.ergobuddy.SaveOutcome
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIActivityViewController
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

/**
 * Saving and sharing the images of a workout on iOS. Saving goes to the Photos library (add-only access: the app cannot read the photos; the permission text is
 * `NSPhotoLibraryAddUsageDescription`); iOS has no app folder in Photos like `Pictures/Ergo-Buddy` on Android, so [SaveOutcome.Saved] names the Photos app. Sharing writes
 * the files in the temporary folder and opens the share sheet with both of them; files of earlier shares are removed first. Nothing here uses the network.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosImageSharing : ImageSharing {
    override fun encodePng(image: ImageBitmap): ByteArray = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes

    override suspend fun saveToGallery(images: List<PngImage>): SaveOutcome = suspendCancellableCoroutine { cont ->
        // all images in one change: the library takes all or none
        PHPhotoLibrary.sharedPhotoLibrary().performChanges({
            for (image in images) PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(PHAssetResourceTypePhoto, data = image.bytes.toNSData(), options = null)
        }) { ok, _ ->
            if (cont.isActive) cont.resume(if (ok) SaveOutcome.Saved(images.size, "Foto's") else SaveOutcome.Failed)
        }
    }

    override suspend fun share(images: List<PngImage>): Boolean {
        val top = topViewController() ?: return false
        val dir = NSTemporaryDirectory() + SHARE_FOLDER
        val files = NSFileManager.defaultManager
        files.removeItemAtPath(dir, error = null)
        files.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val urls = images.map { image ->
            val url = NSURL.fileURLWithPath(dir + image.fileName)
            if (!image.bytes.toNSData().writeToURL(url, atomically = true)) return false
            url
        }
        top.presentViewController(UIActivityViewController(activityItems = urls, applicationActivities = null), animated = true, completion = null)
        return true
    }

    private companion object { const val SHARE_FOLDER = "ergo-share/" }
}
