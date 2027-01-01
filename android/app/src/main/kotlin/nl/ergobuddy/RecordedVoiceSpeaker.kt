package nl.ergobuddy

import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.language.Language
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.voice.ClipLibrary
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.speech.SpeechSettings
import nl.ergobuddy.speech.VoiceKind
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks with the pre-recorded neural voice. The clips of a sentence are decoded to PCM (and cached), joined in memory with the configured gap
 * (default none) and played as ONE AudioTrack buffer: sample-exact joins, so the sentence flows like one continuous recording, which a player playlist
 * (decoder restarts, Opus pre-skip) cannot guarantee. Ducks other audio while speaking.
 *
 * When any clip of a sentence is missing, decoding fails, or the recorded voice is switched off, the WHOLE sentence goes to [fallback] (the device
 * voice): voices are never mixed within one sentence.
 */
class RecordedVoiceSpeaker(
    private val context: Context,
    private val fallback: Speaker,
    private val settings: SpeechSettings = SpeechSettings(),
    override val language: Language = fallback.language,
) : Speaker {
    private val clips = VoicePack.of(language).clipDirectory
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(false)
        .build()

    // one worker thread plays the sentences in order; an interrupt bumps the generation, which drops queued sentences and stops the current one
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "voice").apply { isDaemon = true } }
    private val generation = AtomicInteger(0)
    private val pending = AtomicInteger(0)
    @Volatile private var current: AudioTrack? = null
    @Volatile private var available: Set<String> = emptySet()
    private val library = ClipLibrary { it in available }
    private val cache = object : LinkedHashMap<String, ShortArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ShortArray>?) = size > MAX_CACHED_CLIPS
    }

    init {
        // the clip list comes from the manifest next to the clips; until it is loaded every sentence uses the device voice
        worker.execute {
            try {
                val json = JSONObject(runBlocking { Res.readBytes("$clips/manifest.json") }.decodeToString())
                val clips = json.getJSONArray("clips")
                available = (0 until clips.length()).map { clips.getJSONObject(it).getString("id") }.toHashSet()
                // warm up the countdown: it must start on time
                listOf("t_drie", "t_twee", "t_een").forEach { runCatching { decoded(it) } }
            } catch (e: Exception) {
                Log.w(TAG, "Recorded voice manifest not available; using the device voice", e)
            }
        }
    }

    override fun speak(utterance: Utterance, interrupt: Boolean) {
        val ids = if (settings.voice == VoiceKind.RECORDED) utterance.clipsIn(library) else null
        if (ids == null) {
            if (interrupt) stopClips()
            fallback.speak(utterance, interrupt)
            return
        }
        if (interrupt) {
            stopClips()
            fallback.stop()
        }
        val gen = generation.get()
        pending.incrementAndGet()
        worker.execute {
            try {
                if (gen == generation.get()) play(ids, gen)
            } catch (e: Exception) {
                Log.w(TAG, "Playing recorded clips failed; using the device voice for this sentence", e)
                fallback.speak(utterance, false)
            } finally {
                if (pending.decrementAndGet() == 0) audio.abandonAudioFocusRequest(focusRequest)
            }
        }
    }

    override fun prepare(utterance: Utterance) {
        if (settings.voice != VoiceKind.RECORDED) return
        worker.execute { utterance.clipsIn(library)?.forEach { id -> runCatching { decoded(id) } } }
    }

    private fun play(ids: List<String>, gen: Int) {
        val gap = ShortArray(settings.gapMs * SAMPLE_RATE / 1000)
        val parts = ids.map { decoded(it) }
        val pcm = ShortArray(parts.sumOf { it.size } + gap.size * (parts.size - 1).coerceAtLeast(0))
        var pos = 0
        parts.forEachIndexed { i, p ->
            if (i > 0 && gap.isNotEmpty()) { gap.copyInto(pcm, pos); pos += gap.size }
            p.copyInto(pcm, pos); pos += p.size
        }
        if (gen != generation.get() || pcm.isEmpty()) return
        audio.requestAudioFocus(focusRequest)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            current = track
            track.play()
            val deadline = System.currentTimeMillis() + pcm.size * 1000L / SAMPLE_RATE + 1500
            while (gen == generation.get() && track.playbackHeadPosition < pcm.size && System.currentTimeMillis() < deadline) Thread.sleep(8)
            track.stop()
        } finally {
            current = null
            track.release()
        }
    }

    private fun stopClips() {
        generation.incrementAndGet()
        runCatching { current?.stop() }
    }

    /** Decoded 48 kHz mono PCM of a clip, cached. Runs on the worker thread. */
    private fun decoded(id: String): ShortArray {
        synchronized(cache) { cache[id]?.let { return it } }
        val pcm = decode(runBlocking { Res.readBytes("$clips/$id.ogg") })
        synchronized(cache) { cache[id] = pcm }
        return pcm
    }

    private fun decode(bytes: ByteArray): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position >= bytes.size) return -1
                val n = minOf(size, bytes.size - position.toInt())
                System.arraycopy(bytes, position.toInt(), buffer, offset, n)
                return n
            }
            override fun getSize(): Long = bytes.size.toLong()
            override fun close() = Unit
        })
        try {
            extractor.selectTrack(0)
            val format = extractor.getTrackFormat(0)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            var out = ShortArray(SAMPLE_RATE)
            var n = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    val shorts = buf.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                    val count = info.size / 2
                    if (n + count > out.size) out = out.copyOf(maxOf(out.size * 2, n + count))
                    shorts.position(info.offset / 2)
                    shorts.get(out, n, count)
                    n += count
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    check(f.getInteger(MediaFormat.KEY_SAMPLE_RATE) == SAMPLE_RATE && f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) { "unexpected clip format $f" }
                }
            }
            codec.stop()
            codec.release()
            return out.copyOf(n)
        } finally {
            extractor.release()
        }
    }

    override fun stop() {
        stopClips()
        fallback.stop()
    }

    override fun release() {
        stopClips()
        worker.shutdown()
        fallback.release()
    }

    private companion object {
        const val TAG = "RecordedVoiceSpeaker"
        const val SAMPLE_RATE = 48_000
        const val MAX_CACHED_CLIPS = 200
    }
}
