package nl.ergobuddy.speech

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.language.AppLanguage

/**
 * The coach of the app: the voice of the language the app is in. Both platforms give it their speaker for a language. The lines follow by themselves, as
 * everything that composes one asks [language] first. A voice is made when it is first used and let go when the language has changed (only under
 * Settings, so never while something is being said in a workout).
 */
class CoachSpeaker(
    private val appLanguage: () -> Language = { AppLanguage.current },
    private val voiceFor: (Language) -> Speaker,
) : Speaker {
    private var voice: Speaker? = null

    override val language: Language get() = appLanguage()

    private fun current(): Speaker {
        val wanted = language
        voice?.let { if (it.language == wanted) return it else it.release() }
        return voiceFor(wanted).also { voice = it }
    }

    override fun speak(utterance: Utterance, interrupt: Boolean) = current().speak(utterance, interrupt)

    override fun prepare() = current().prepare()

    override fun prepare(utterance: Utterance) = current().prepare(utterance)

    override fun countdownStarts(goInMs: Long, goLines: List<Utterance>) = current().countdownStarts(goInMs, goLines)

    override fun stop() {
        voice?.stop()
    }

    override fun release() {
        voice?.release()
        voice = null
    }
}
