package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language

/**
 * The order of Commando as it stands on the screen, in the language of the app; null for "stop" and "hold" without "command" in front, which do not exist.
 * It does not need a voice: Commando is played from the screen where the coach is silent.
 */
fun commandOrderText(language: Language, word: CommandWord, withCommand: Boolean): String? {
    if (!withCommand && (word == CommandWord.STOP || word == CommandWord.HOLD)) return null
    return when (language) {
        Language.DUTCH -> DutchVoicePack.commandOrder(word, withCommand)
        Language.ENGLISH -> englishCommandOrder(word, withCommand)
    }
}

/** The approved English coach wording; the English voice pack takes its orders from here. */
internal fun englishCommandOrder(word: CommandWord, withCommand: Boolean): String {
    val order = when (word) {
        CommandWord.FASTER -> "Quicker"
        CommandWord.SLOWER -> "Slower"
        CommandWord.STRONGER -> "Harder"
        CommandWord.SOFTER -> "Lighter"
        CommandWord.FASTER_AND_STRONGER -> "Quicker and harder"
        CommandWord.FULL_POWER -> "Full power"
        CommandWord.STOP -> "Stop"
        CommandWord.HOLD -> "Hold it there"
    }
    return if (withCommand) "Command: " + order.replaceFirstChar { it.lowercase() } + "!" else "$order!"
}
