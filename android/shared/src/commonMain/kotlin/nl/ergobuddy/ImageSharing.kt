package nl.ergobuddy

import androidx.compose.ui.graphics.ImageBitmap

/** A PNG ready to be written or shared: [fileName] holds no personal data, [bytes] is the whole file. */
class PngImage(val fileName: String, val bytes: ByteArray)

/** How saving an image to the gallery ended. */
sealed interface SaveOutcome {
    /** Saved in the gallery; [folder] is where the user finds it (e.g. `Pictures/Ergo-Buddy`). */
    data class Saved(val count: Int, val folder: String) : SaveOutcome
    data object Failed : SaveOutcome
}

/**
 * What the share-images feature needs from the platform: turning a bitmap into PNG bytes, saving into the gallery and the share sheet. Nothing here uses
 * the network. On Android: Bitmap.compress, MediaStore (Pictures/Ergo-Buddy, no permission) and a FileProvider limited to one cache folder.
 */
interface ImageSharing {
    /** The PNG bytes of [image] (any metadata the platform adds is removed by the caller). */
    fun encodePng(image: ImageBitmap): ByteArray

    /** Saves all [images] in the gallery or none of them; never throws. */
    suspend fun saveToGallery(images: List<PngImage>): SaveOutcome

    /** Opens the system share sheet with all [images] in one action (files are written off the main thread); false when it could not be started. */
    suspend fun share(images: List<PngImage>): Boolean
}
