package nl.ergobuddy.ios

import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.language.Language
import kotlinx.cinterop.ObjCSignatureOverride
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.speech.SpeechSettings
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.darwin.NSObject

/**
 * The voice of the phone (AVSpeechSynthesizer, in [language]) as the fallback of the recorded voice, like `AndroidSpeaker`. Ducks other audio while it speaks.
 * [SpeechSettings.rate] is 1.0 = normal speed; AVSpeechUtterance's rate is 0..1 with the default in the middle, so the rate is scaled around the default.
 */
internal class IosDeviceVoice(
    private val settings: SpeechSettings = SpeechSettings(),
    override val language: Language = Language.CANONICAL,
) : Speaker {
    private val synthesizer = AVSpeechSynthesizer()
    private var pending = 0
    private val voice: AVSpeechSynthesisVoice? by lazy {
        val tags = VoicePack.of(language).deviceVoiceTags
        tags.firstNotNullOfOrNull { AVSpeechSynthesisVoice.voiceWithLanguage(it) }
            ?: AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>().firstOrNull { it.language.startsWith(language.tag) && language != Language.CANONICAL }
    }

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = finished()
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) = finished()
    }

    init { synthesizer.delegate = delegate }

    override fun speak(utterance: Utterance, interrupt: Boolean) {
        if (interrupt && pending > 0) {
            // the cancelled sentences are reported through the delegate; start over with a clean count and session
            pending = 0
            synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            IosAudio.end()
        }
        // without a voice iOS speaks with that of the phone's own language: fine for Dutch as before, not for English sentences
        if (voice == null && language != Language.CANONICAL) return
        val u = AVSpeechUtterance.speechUtteranceWithString(utterance.text)
        u.voice = voice
        u.rate = (AVSpeechUtteranceDefaultSpeechRate * settings.rate).coerceIn(0.1f, 0.6f)
        u.pitchMultiplier = settings.pitch
        if (pending++ == 0) IosAudio.begin()
        synthesizer.speakUtterance(u)
    }

    private fun finished() {
        if (pending == 0) return
        if (--pending == 0) IosAudio.end()
    }

    override fun stop() {
        synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        if (pending > 0) { pending = 0; IosAudio.end() }
    }

    override fun release() = stop()
}
