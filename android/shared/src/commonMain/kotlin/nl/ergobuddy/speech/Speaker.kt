package nl.ergobuddy.speech

import nl.ergobuddy.core.voice.Utterance

/** Speaks coach lines. Android: recorded clips with the device voice (TextToSpeech) as fallback; iOS: a stub for now. */
interface Speaker {
    /** Says [utterance]. With [interrupt] a message in progress is cut off (used for urgent messages such as the countdown). */
    fun speak(utterance: Utterance, interrupt: Boolean)

    /** Gets ready to speak on time; creating the speaker is what takes long, so asking for this is enough on every platform. */
    fun prepare() {}

    /** Gets [utterance] ready, so that saying it later starts without delay, also on a slow phone. */
    fun prepare(utterance: Utterance) {}

    /** Stops speaking immediately. */
    fun stop()

    /** Frees the speech engine. */
    fun release()
}

/** Speaker that says nothing (tests, iOS stub). */
object SilentSpeaker : Speaker {
    override fun speak(utterance: Utterance, interrupt: Boolean) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}
