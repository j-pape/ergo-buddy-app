package nl.ergobuddy.core.ble

/** Lines of the raw BLE log (JSON Lines, one object per line; the file is gzip-compressed by the writer). Same shape as roei-coach's `erg-raw.jsonl.gz`. */
object RawLogFormat {
    private const val HEX = "0123456789abcdef"

    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(HEX[v shr 4]).append(HEX[v and 0x0F])
        }
    }

    fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    /** A run of six digits or more in a device name is a serial number (a PM5 advertises as "PM5 <serial>"): it never goes into a log. */
    fun maskSerials(text: String): String = Regex("""\d{6,}""").replace(text, "[serial]")

    /** The last three bytes of a Bluetooth address identify the device: they are masked, the maker part stays. */
    fun maskAddress(address: String): String {
        val parts = address.split(':')
        return if (parts.size == 6) parts.take(3).joinToString(":") + ":**:**:**" else "[address]"
    }

    fun header(device: String, kind: String, address: String, startPhoneNanos: Long, startEpochMillis: Long, app: String): String =
        "{\"type\":\"header\",\"format\":1,\"device\":${quote(maskSerials(device))},\"kind\":${quote(kind)},\"address\":${quote(maskAddress(address))}," +
            "\"startPhoneNanos\":$startPhoneNanos,\"startEpochMillis\":$startEpochMillis,\"app\":${quote(app)}}"

    /** `c` is the 16-bit characteristic id (like in [nl.ergobuddy.core.erg.RawErgPacket]), `d` the bytes as hex. */
    fun packet(phoneNanos: Long, characteristic: Int, bytes: ByteArray): String =
        "{\"type\":\"packet\",\"t\":$phoneNanos,\"c\":$characteristic,\"d\":\"${hex(bytes)}\"}"

    fun note(phoneNanos: Long, text: String): String = "{\"type\":\"note\",\"t\":$phoneNanos,\"text\":${quote(maskSerials(text))}}"

    fun end(phoneNanos: Long): String = "{\"type\":\"end\",\"t\":$phoneNanos}"
}
