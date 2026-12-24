package nl.ergobuddy

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Saving and sharing the images of a workout on Android. Saving goes through MediaStore into `Pictures/Ergo-Buddy` (Android 10 and up: no permission
 * needed); an image is first "pending", so a half-written file never shows in the gallery, and when anything fails the images already added are removed
 * again. Sharing writes the files into one cache folder and hands them to the share sheet through a [FileProvider] that can only reach that folder, with
 * a read grant only. Old files are removed. Nothing here uses the network.
 */
class AndroidImageSharing(private val context: Context) : ImageSharing {
    override fun encodePng(image: ImageBitmap): ByteArray = ByteArrayOutputStream().also { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    override suspend fun saveToGallery(images: List<PngImage>): SaveOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val created = ArrayList<Uri>()
        try {
            for (image in images) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, image.fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore gave no place for ${image.fileName}")
                created += uri
                (resolver.openOutputStream(uri) ?: error("no stream for $uri")).use { it.write(image.bytes) }
            }
            // all written: only now they appear in the gallery
            for (uri in created) resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            SaveOutcome.Saved(images.size, FOLDER)
        } catch (e: Throwable) {
            // all or none: what was added before the failure goes again
            for (uri in created) runCatching { resolver.delete(uri, null, null) }
            if (e is CancellationException) throw e
            SaveOutcome.Failed
        }
    }

    override suspend fun share(images: List<PngImage>): Boolean {
        // the files are written off the main thread; only starting the share sheet happens on it
        val chooser = withContext(Dispatchers.IO) {
            try {
                val dir = File(context.cacheDir, CACHE_FOLDER).apply { mkdirs() }
                removeOld(dir)
                val uris = ArrayList<Uri>()
                for (image in images) {
                    val file = File(dir, image.fileName)
                    file.writeBytes(image.bytes)
                    uris += FileProvider.getUriForFile(context, "${context.packageName}.share", file)
                }
                val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "image/png"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    clipData = ClipData.newRawUri(null, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        } ?: return false
        return withContext(Dispatchers.Main) {
            try { context.startActivity(chooser); true } catch (e: ActivityNotFoundException) { false } catch (e: Exception) { false }
        }
    }

    companion object {
        const val FOLDER = "Pictures/Ergo-Buddy"
        const val CACHE_FOLDER = "share-images"
        private const val MAX_AGE_MS = 60L * 60 * 1000

        /** Deletes shared files older than an hour (called before each share and at app start). */
        fun removeOld(dir: File, nowMs: Long = System.currentTimeMillis()) {
            dir.listFiles()?.forEach { if (it.isFile && nowMs - it.lastModified() > MAX_AGE_MS) it.delete() }
        }

        fun cleanUp(context: Context) = removeOld(File(context.cacheDir, CACHE_FOLDER))
    }
}
