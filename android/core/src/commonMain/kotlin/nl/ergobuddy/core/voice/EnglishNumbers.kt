package nl.ergobuddy.core.voice

/** British English number words for speech (0..999), with "and" after the hundreds; larger numbers fall back to digits. */
object EnglishNumbers {
    private val small = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun words(n: Int): String = when {
        n < 0 || n > 999 -> n.toString()
        n < 20 -> small[n]
        n < 100 -> if (n % 10 == 0) tens[n / 10] else "${tens[n / 10]}-${small[n % 10]}"
        n % 100 == 0 -> "${small[n / 100]} hundred"
        else -> "${small[n / 100]} hundred and ${words(n % 100)}"
    }
}
