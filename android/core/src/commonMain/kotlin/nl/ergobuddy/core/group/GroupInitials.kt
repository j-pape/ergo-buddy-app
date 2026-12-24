package nl.ergobuddy.core.group

/**
 * The two letters of a member. Only the starter's phone decides them and sends them
 * ([GroupMessage.Letters]); once given they never change, so what one phone shows is what every phone shows.
 */
object GroupInitials {
    private val accents = mapOf(
        'A' to "ÀÁÂÃÄÅĀĂĄ", 'C' to "ÇĆĈĊČ", 'D' to "ĎĐ", 'E' to "ÈÉÊËĒĔĖĘĚ", 'G' to "ĜĞĠĢ", 'H' to "ĤĦ", 'I' to "ÌÍÎÏĨĪĬĮİ",
        'J' to "Ĵ", 'K' to "Ķ", 'L' to "ĹĻĽĿŁ", 'N' to "ÑŃŅŇ", 'O' to "ÒÓÔÕÖØŌŎŐ", 'R' to "ŔŖŘ", 'S' to "ŚŜŞŠȘ", 'T' to "ŢŤŦȚ",
        'U' to "ÙÚÛÜŨŪŬŮŰŲ", 'W' to "Ŵ", 'Y' to "ÝŶŸ", 'Z' to "ŹŻŽ",
    ).flatMap { (plain, marked) -> marked.map { it to plain } }.toMap()

    /** Only letters, in capitals and without accents, per word. Emoji, digits and punctuation do not count. */
    private fun words(name: String): List<String> = name.split(' ', '\u00A0')
        .map { word -> word.filter { it.isLetter() }.map { c -> c.uppercaseChar().let { accents[it] ?: it } }.joinToString("") }
        .filter { it.isNotEmpty() }

    /**
     * The letters for [name], the [order]th member (1 = first) while [taken] are in use. Two words: their first letters; one word: its first two.
     * When those are taken: the first letter with the next free letter of the name, else with a digit.
     */
    fun assign(name: String, order: Int, taken: Set<String>): String {
        val words = words(name)
        val preferred = when {
            words.size >= 2 -> "${words.first().first()}${words.last().first()}"
            words.size == 1 && words.single().length >= 2 -> words.single().take(2)
            else -> null
        }
        if (preferred != null && preferred !in taken) return preferred
        val all = words.joinToString("")
        // "R" for rower when the name has no letter at all
        val first = all.firstOrNull() ?: 'R'
        if (preferred != null) all.drop(1).map { "$first$it" }.firstOrNull { it !in taken }?.let { return it }
        val digits = listOf(order).filter { it in 1..9 } + (1..9)
        digits.map { "$first$it" }.firstOrNull { it !in taken }?.let { return it }
        // more people with one first letter than there are digits
        return (('A'..'Z').map { "$first$it" } + ('A'..'Z').flatMap { a -> (1..9).map { "$a$it" } }).first { it !in taken }
    }
}
