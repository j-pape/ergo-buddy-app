package nl.ergobuddy.ios

import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.language.Language
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.ergobuddy.core.voice.ClipLibrary
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.speech.SpeechSettings
import nl.ergobuddy.speech.VoiceKind
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFile
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioPlayerNodeCompletionDataPlayedBack
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToURL
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

/**
 * Speaks with the pre-recorded coach voice on iOS: the clips of a sentence are decoded by the system (AVAudioFile), joined by scheduling their buffers back to back on one
 * AVAudioPlayerNode (sample-exact, like the one AudioTrack buffer on Android) and played with other audio ducked. When any clip of a sentence is missing or cannot be
 * decoded, the WHOLE sentence goes to [fallback] (the voice of the phone): voices are never mixed within one sentence. So without the clips the app still speaks.
 *
 * Clip format: iOS cannot decode Ogg Opus, which is what the `.ogg` files in `files/voice/nl` holds. The clips are looked for as `files/voice/nl/<id>.caf` (the same Opus audio in a CAF
 * container, made without re-encoding by `iosApp/tools/voice-to-caf.mjs`, see docs/ios.md) and are added to the resources at build time. Missing .caf files mean: voice of the phone.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosRecordedVoiceSpeaker(
    private val fallback: Speaker,
    private val settings: SpeechSettings = SpeechSettings(),
    override val language: Language = fallback.language,
) : Speaker {
    private val clips = VoicePack.of(language).clipDirectory
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var available: Set<String> = emptySet()
    private val library = ClipLibrary { it in available }
    private val cache = LinkedHashMap<String, AVAudioPCMBuffer>()
    private val loading = HashMap<String, Deferred<AVAudioPCMBuffer>>()
    private val manifestRead: Job
    private var generation = 0
    private val engine = AVAudioEngine()
    private val player = AVAudioPlayerNode()
    private var attachedFormat: platform.AVFAudio.AVAudioFormat? = null
    private var playing = 0

    init {
        IosAudio.onInterrupted { stopClips(); fallback.stop() }
        manifestRead = scope.launch {
            runCatching {
                val manifest = Json.parseToJsonElement(Res.readBytes("$clips/manifest.json").decodeToString()).jsonObject
                available = manifest["clips"]!!.jsonArray.map { (it as JsonObject)["id"]!!.jsonPrimitive.content }.toHashSet()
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
        if (interrupt) { stopClips(); fallback.stop() }
        val gen = generation
        scope.launch {
            val buffers = runCatching { ids.map { load(it) } }.getOrNull()
            if (gen != generation) return@launch // an interrupt came while the clips were loading
            if (buffers == null || buffers.isEmpty()) { fallback.speak(utterance, false); return@launch }
            if (!play(buffers, gen)) fallback.speak(utterance, false)
        }
    }

    override fun prepare(utterance: Utterance) {
        if (settings.voice != VoiceKind.RECORDED) return
        scope.launch {
            manifestRead.join()
            val buffers = utterance.clipsIn(library)?.mapNotNull { runCatching { load(it) }.getOrNull() }
            // the engine started ahead of the first word, so that the word does not wait for it
            buffers?.firstOrNull()?.let { b -> runCatching { if (!player.playing) ready(b.format) } }
        }
    }

    override fun countdownStarts(goInMs: Long, goLines: List<Utterance>) {
        IosAudio.hold(goInMs + HOLD_AFTER_GO_MS)
        super.countdownStarts(goInMs, goLines)
    }

    /** The decoded clip, cached; throws when the file is not there or cannot be decoded. Reading and decoding happen off the main thread, once per clip. */
    private suspend fun load(id: String): AVAudioPCMBuffer {
        cache[id]?.let { return it }
        val job = loading.getOrPut(id) { scope.async { withContext(Dispatchers.Default) { decode(id) } } }
        try {
            val buffer = job.await()
            if (id !in cache && cache.size >= MAX_CACHED_CLIPS) cache.remove(cache.keys.first())
            cache[id] = buffer
            return buffer
        } finally {
            loading.remove(id)
        }
    }

    private suspend fun decode(id: String): AVAudioPCMBuffer {
        val bytes = Res.readBytes("$clips/$id.caf")
        val dir = NSTemporaryDirectory() + "ergo-voice/"
        NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        val path = "$dir$id.caf"
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val url = NSURL.fileURLWithPath(path)
        check(data.writeToURL(url, atomically = true)) { "clip $id could not be written" }
        val file = AVAudioFile(forReading = url, error = null) ?: error("clip $id cannot be read")
        val buffer = AVAudioPCMBuffer(pCMFormat = file.processingFormat, frameCapacity = file.length.toUInt()) ?: error("no buffer for clip $id")
        check(file.readIntoBuffer(buffer, error = null)) { "clip $id cannot be decoded" }
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
        return buffer
    }

    private fun play(buffers: List<AVAudioPCMBuffer>, gen: Int): Boolean {
        if (gen != generation) return true
        val format = buffers.first().format
        if (buffers.any { it.format != format }) return false // different formats cannot be joined on one node
        return runCatching {
            IosAudio.begin()
            playing++
            ready(format)
            buffers.forEachIndexed { i, b ->
                if (i == buffers.lastIndex) player.scheduleBuffer(b, null, 0u, AVAudioPlayerNodeCompletionDataPlayedBack) { finished(gen) }
                else player.scheduleBuffer(b, null)
            }
            if (!player.playing) player.play()
        }.onFailure { if (playing > 0) { playing--; IosAudio.end() } }.isSuccess
    }

    /** Connects the player for [format] and starts the engine when it does not run. */
    private fun ready(format: platform.AVFAudio.AVAudioFormat) {
        if (attachedFormat == null) engine.attachNode(player)
        if (attachedFormat != format) {
            if (attachedFormat != null) engine.disconnectNodeOutput(player)
            engine.connect(player, to = engine.mainMixerNode, format = format)
            attachedFormat = format
        }
        if (!engine.running) check(engine.startAndReturnError(null)) { "the audio engine did not start" }
    }

    private fun finished(gen: Int) {
        // called by the system on its own queue: back to the main thread
        platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
            if (gen != generation || playing == 0) return@dispatch_async
            playing--
            IosAudio.end()
        }
    }

    private fun stopClips() {
        generation++
        if (playing == 0) return
        player.stop()
        // only what the clips took: a countdown keeps holding the session
        repeat(playing) { IosAudio.end() }
        playing = 0
    }

    override fun stop() {
        stopClips()
        fallback.stop()
    }

    override fun release() {
        stopClips()
        IosAudio.reset()
        engine.stop()
        fallback.release()
    }

    private companion object {
        const val MAX_CACHED_CLIPS = 200
        /** The audio stays held this long after the go, for the first words of the game. */
        const val HOLD_AFTER_GO_MS = 3_000L
    }
}
