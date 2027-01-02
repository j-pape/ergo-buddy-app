package nl.ergobuddy.speech

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.language.AppLanguage

/**
 * The coach of the app: says nothing while the app is in a language that the coach does not speak ([VoicePack.isSpoken]), so that no Dutch is heard
 * over English screens. Both platforms wrap their speaker in this one.
 */
class CoachSpeaker(private val voice: Speaker, private val appLanguage: () -> Language = { AppLanguage.current }) : Speaker {
    private val speaks: Boolean get() = VoicePack.isSpoken(appLanguage())

    override val language: Language get() = voice.language

    override fun speak(utterance: Utterance, interrupt: Boolean) {
        if (speaks) voice.speak(utterance, interrupt)
    }

    override fun prepare() {
        if (speaks) voice.prepare()
    }

    override fun prepare(utterance: Utterance) {
        if (speaks) voice.prepare(utterance)
    }

    override fun countdownStarts(goInMs: Long, goLines: List<Utterance>) {
        if (speaks) voice.countdownStarts(goInMs, goLines)
    }

    override fun stop() = voice.stop()

    override fun release() = voice.release()
}
