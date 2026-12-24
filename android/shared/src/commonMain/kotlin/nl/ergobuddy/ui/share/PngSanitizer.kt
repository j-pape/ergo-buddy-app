package nl.ergobuddy.ui.share

/**
 * Removes everything from a PNG except the chunks needed to show it. Encoders may add text, EXIF, time or colour-profile chunks (software name, creation
 * time); the shared images carry nothing of that kind, nothing that says who or what made them besides the picture itself.
 */
object PngSanitizer {
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val KEEP = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS")

    /** The chunk types of [png] in order (for tests and checks); empty when it is not a PNG. */
    fun chunkTypes(png: ByteArray): List<String> = chunks(png).map { it.first }

    fun strip(png: ByteArray): ByteArray {
        val all = chunks(png)
        if (all.isEmpty()) return png
        val out = ArrayList<Byte>(png.size)
        SIGNATURE.forEach { out.add(it) }
        for ((type, range) in all) if (type in KEEP) for (i in range) out.add(png[i])
        return out.toByteArray()
    }

    /** (type, byte range of the whole chunk: length, type, data and crc) */
    private fun chunks(png: ByteArray): List<Pair<String, IntRange>> {
        if (png.size < 8 || !SIGNATURE.indices.all { png[it] == SIGNATURE[it] }) return emptyList()
        val result = ArrayList<Pair<String, IntRange>>()
        var pos = 8
        while (pos + 12 <= png.size) {
            val length = ((png[pos].toInt() and 0xFF) shl 24) or ((png[pos + 1].toInt() and 0xFF) shl 16) or ((png[pos + 2].toInt() and 0xFF) shl 8) or (png[pos + 3].toInt() and 0xFF)
            if (length < 0 || pos + 12 + length > png.size) return emptyList()
            val type = CharArray(4) { (png[pos + 4 + it].toInt() and 0xFF).toChar() }.concatToString()
            result += type to (pos until pos + 12 + length)
            pos += 12 + length
        }
        return result
    }
}
