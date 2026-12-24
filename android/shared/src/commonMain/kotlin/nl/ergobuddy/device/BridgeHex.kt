package nl.ergobuddy.device

// Small conversions of the Bluetooth bridge of the iPhone app (the bytes cross the Swift/Kotlin border as hex text, the UUIDs as lower-case 128-bit text). They live here, in
// common code, so that they are tested on the JVM; nothing in them is specific to iOS.

private fun hexDigit(c: Char): Int = when (c) { in '0'..'9' -> c - '0'; in 'a'..'f' -> c - 'a' + 10; in 'A'..'F' -> c - 'A' + 10; else -> 0 }

/** Bytes of a hex text (`0a1b`); a missing last digit is ignored, a character that is not a hex digit counts as 0. */
fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { i -> ((hexDigit(s[2 * i]) shl 4) or hexDigit(s[2 * i + 1])).toByte() }

/** Lower-case hex text of [bytes]. */
fun hexOf(bytes: ByteArray): String = buildString { for (b in bytes) { val v = b.toInt() and 0xFF; append("0123456789abcdef"[v shr 4]); append("0123456789abcdef"[v and 15]) } }

/** 16-bit id of a characteristic from its lower-case 128-bit text: `xxxx` of `0000xxxx-0000-...` (standard) or `ce06xxxx-43e5-...` (PM5). */
fun shortId(uuid: String): Int = uuid.substring(4, 8).toInt(16)
