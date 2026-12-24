package nl.ergobuddy.storage.sync

private const val QR_PREFIX = "https://ergo-buddy.nl/koppel#code="
private const val DIGITS = 8

/**
 * The 8 digits of a link code, from what the user typed (`4829-1573`, spaces allowed) or what the QR code holds. Null for anything else; in
 * particular a QR code for another host is refused.
 */
fun parseLinkCode(input: String): String? {
    val text = input.trim()
    val code = if (text.startsWith(QR_PREFIX)) text.removePrefix(QR_PREFIX) else text.filterNot { it == ' ' || it == '-' }
    return code.takeIf { it.length == DIGITS && it.all { c -> c in '0'..'9' } }
}
