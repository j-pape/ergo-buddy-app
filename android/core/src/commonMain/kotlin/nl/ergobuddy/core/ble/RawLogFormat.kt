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

    // ---- the exploration of an unknown device (debug builds): what it advertises, its services and characteristics, what it says when read and what it notifies

    private fun uuidList(uuids: List<String>) = uuids.joinToString(",", "[", "]") { quote(it) }

    fun advertisement(phoneNanos: Long, name: String?, rssi: Int, services: List<String>): String =
        "{\"type\":\"adv\",\"t\":$phoneNanos,\"name\":${quote(maskSerials(name.orEmpty()))},\"rssi\":$rssi,\"services\":${uuidList(services)}}"

    fun characteristic(service: String, uuid: String, properties: List<String>): String =
        "{\"type\":\"char\",\"s\":${quote(service)},\"u\":${quote(uuid)},\"p\":${uuidList(properties)}}"

    /** The value of a characteristic that was read; [bytes] null when the read failed. A serial number of the device is not logged. */
    fun readValue(phoneNanos: Long, uuid: String, bytes: ByteArray?): String =
        if (bytes == null) "{\"type\":\"read\",\"t\":$phoneNanos,\"u\":${quote(uuid)},\"error\":true}"
        else if (isSerialCharacteristic(uuid)) "{\"type\":\"read\",\"t\":$phoneNanos,\"u\":${quote(uuid)},\"d\":\"[serial]\"}"
        else "{\"type\":\"read\",\"t\":$phoneNanos,\"u\":${quote(uuid)},\"d\":\"${hex(bytes)}\",\"a\":${quote(maskSerials(ascii(bytes)))}}"

    fun notification(phoneNanos: Long, uuid: String, bytes: ByteArray): String =
        "{\"type\":\"notify\",\"t\":$phoneNanos,\"u\":${quote(uuid)},\"d\":\"${hex(bytes)}\"}"

    /** Serial Number String (0x2A25) of the Device Information service, and the serial number of a Concept2 monitor (ce060012). */
    fun isSerialCharacteristic(uuid: String): Boolean = uuid.lowercase().let { it.startsWith("00002a25-") || it.startsWith("ce060012-") }

    private fun ascii(bytes: ByteArray): String = buildString(bytes.size) { for (b in bytes) { val c = b.toInt() and 0xFF; append(if (c in 32..126) c.toChar() else '.') } }

    fun end(phoneNanos: Long): String = "{\"type\":\"end\",\"t\":$phoneNanos}"
}
