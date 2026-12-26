package nl.ergobuddy.core.group

/**
 * The join code of a group, shared as `https://ergo-buddy.nl/groep#<code>`: 8 characters. New codes are digits 2-9; older codes with letters (without
 * look-alikes) are still accepted.
 */
object GroupCode {
    private val code = Regex("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}")
    private val link = Regex("(?:https://)?(?:www\\.)?ergo-buddy\\.nl/groep/?#(.*)", RegexOption.IGNORE_CASE)

    /** The code in what was typed, pasted or opened: the code itself (spaces and dashes allowed) or a join link; null for anything else. */
    fun parse(input: String): String? {
        val trimmed = input.trim()
        val value = link.matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
        return value.filterNot { it.isWhitespace() || it == '-' }.uppercase().takeIf(code::matches)
    }

    /** `ABCD EFGH`, easier to read out and type over. */
    fun spaced(value: String): String = value.chunked(4).joinToString(" ")
}
