package nl.ergobuddy.speech

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates

/** Speaks coach lines. Android and iOS: recorded clips with the device voice as fallback. */
interface Speaker {
    /** The language this speaker speaks: lines for it come from the coach of this language. */
    val language: Language get() = Language.CANONICAL

    /** Says [utterance]. With [interrupt] a message in progress is cut off (used for urgent messages such as the countdown). */
    fun speak(utterance: Utterance, interrupt: Boolean)

    /** Gets ready to speak on time; creating the speaker is what takes long, so asking for this is enough on every platform. */
    fun prepare() {}

    /** Gets [utterance] ready, so that saying it later starts without delay, also on a slow phone. */
    fun prepare(utterance: Utterance) {}

    /**
     * A countdown is running, [goInMs] until the go: gets 3, 2, 1 and the [goLines] ready and, where the platform needs it, holds the audio until just after
     * the go, so that every word starts at once.
     */
    fun countdownStarts(goInMs: Long, goLines: List<Utterance> = emptyList()) {
        (3 downTo 1).forEach { prepare(VoiceTemplates.of(language).countdown(it)) }
        goLines.forEach { prepare(it) }
    }

    /** Stops speaking immediately. */
    fun stop()

    /** Frees the speech engine. */
    fun release()
}

/** Speaker that says nothing (tests, screenshots). */
object SilentSpeaker : Speaker {
    override fun speak(utterance: Utterance, interrupt: Boolean) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}
