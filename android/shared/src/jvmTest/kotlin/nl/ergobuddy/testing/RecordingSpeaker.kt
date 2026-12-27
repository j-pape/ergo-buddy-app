package nl.ergobuddy.testing

import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.speech.Speaker

/** A speaker that writes down what it was asked: the sentences, and `STOP` for every stop. */
class RecordingSpeaker : Speaker {
    val events = ArrayList<String>()
    override fun speak(utterance: Utterance, interrupt: Boolean) { events += utterance.text }
    override fun stop() { events += STOP }
    override fun release() = Unit

    /** The sentences said, without the stops. */
    val said: List<String> get() = events.filter { it != STOP }

    companion object { const val STOP = "<stop>" }
}
