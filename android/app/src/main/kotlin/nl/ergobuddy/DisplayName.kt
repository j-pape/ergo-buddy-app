package nl.ergobuddy

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns

/**
 * The name of a picked file as its provider gives it, or empty when it gives none. The last part of the address will not do: for many providers that
 * is a document number ("1609").
 */
internal fun ContentResolver.displayName(uri: Uri): String = runCatching {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull().orEmpty()
