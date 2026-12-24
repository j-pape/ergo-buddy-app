package nl.ergobuddy

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A document provider as the file picker gives one: the address ends in a number, the name is in a column. */
class NumberedDocuments : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
        if (uri.lastPathSegment == "1609") MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("ergo-buddy-2026-12-23.json")) } else null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DisplayNameTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun theNameComesFromTheProviderNotFromTheAddress() {
        Robolectric.setupContentProvider(NumberedDocuments::class.java, "test.documents")
        assertEquals("ergo-buddy-2026-12-23.json", context.contentResolver.displayName(Uri.parse("content://test.documents/document/1609")))
        assertEquals("", context.contentResolver.displayName(Uri.parse("content://test.documents/document/7")))
        assertEquals("", context.contentResolver.displayName(Uri.parse("content://nobody/1")))
    }
}
