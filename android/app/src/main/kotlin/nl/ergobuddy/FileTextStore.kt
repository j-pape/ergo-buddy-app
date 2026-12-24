package nl.ergobuddy

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.ergobuddy.group.TextStore

/** A small text as one file. [file] lies in the folder that Android never backs up. */
class FileTextStore(private val file: File) : TextStore {
    override suspend fun load(): String? = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }

    override suspend fun save(text: String?) = withContext(Dispatchers.IO) {
        // written beside it and then moved: a phone that dies half way keeps the old one
        runCatching {
            if (text == null) {
                file.delete()
            } else {
                val next = File(file.path + ".new")
                next.writeText(text)
                next.renameTo(file)
            }
        }
        Unit
    }
}
