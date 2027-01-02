package nl.ergobuddy

import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.language.Language
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.speech.SpeechSettings
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks with Android TextToSpeech in the voice of [language]. While speaking it asks for transient audio focus that allows ducking, so music keeps playing
 * quieter. If no voice for the language is installed it logs a warning and stays silent: speaking the texts with a foreign voice would be worse than nothing.
 */
class AndroidSpeaker(
    context: Context,
    private val settings: SpeechSettings = SpeechSettings(),
    override val language: Language = Language.CANONICAL,
) : Speaker {
    private val voiceTags = VoicePack.of(language).deviceVoiceTags
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(false)
        .build()
    private val pending = AtomicInteger(0)
    private val earlyQueue = ArrayList<Pair<String, Boolean>>()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var unavailable = false
    private var counter = 0

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                Log.w(TAG, "TextToSpeech could not start (status $status); no spoken motivation")
                unavailable = true
            } else {
                // the first that the phone has: for English a British voice, else another English one
                val tag = voiceTags.firstOrNull { engine.setLanguage(Locale.forLanguageTag(it)) >= TextToSpeech.LANG_AVAILABLE }
                if (tag == null) {
                    Log.w(TAG, "No voice available for $voiceTags; no spoken motivation")
                    unavailable = true
                } else {
                    engine.setAudioAttributes(attributes)
                    applyVoice(engine)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) = finished()
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = finished()
                    })
                    ready = true
                    synchronized(earlyQueue) { earlyQueue.forEach { (t, i) -> speakNow(t, i) }; earlyQueue.clear() }
                }
            }
        }
    }

    override fun speak(utterance: Utterance, interrupt: Boolean) {
        val text = utterance.text
        if (unavailable) return
        if (!ready) {
            synchronized(earlyQueue) { earlyQueue.add(text to interrupt) }
            return
        }
        speakNow(text, interrupt)
    }

    private fun speakNow(text: String, interrupt: Boolean) {
        val engine = tts ?: return
        applyVoice(engine) // also after an engine restart: never trust the system default rate
        if (interrupt) pending.set(0)
        if (pending.getAndIncrement() == 0) audio.requestAudioFocus(focusRequest)
        val mode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        if (engine.speak(text, mode, Bundle(), "ergo-${counter++}") != TextToSpeech.SUCCESS) finished()
    }

    private fun applyVoice(engine: TextToSpeech) {
        engine.setSpeechRate(settings.rate)
        engine.setPitch(settings.pitch)
    }

    private fun finished() {
        if (pending.decrementAndGet() <= 0) {
            pending.set(0)
            audio.abandonAudioFocusRequest(focusRequest)
        }
    }

    override fun stop() {
        tts?.stop()
        pending.set(0)
        audio.abandonAudioFocusRequest(focusRequest)
    }

    override fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private companion object {
        const val TAG = "AndroidSpeaker"
    }
}
