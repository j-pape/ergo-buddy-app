package nl.ergobuddy.speech

/** Which voice speaks: pre-recorded neural voice clips, or the device's own text-to-speech. */
enum class VoiceKind { RECORDED, DEVICE }

/**
 * How the voice sounds. The speaker always sets these explicitly: the system default speech rate of a phone can be far too fast (seen: 2.7x on one
 * phone). A later settings screen can expose [rate] as "Spreeksnelheid".
 *
 * @property rate 1.0 = normal speed of the engine; below 1 is slower
 * @property pitch 1.0 = normal pitch
 * @property voice recorded clips (default; falls back to the device voice per sentence when a clip is missing) or the device voice only
 * @property gapMs pause between the clips of one sentence
 */
data class SpeechSettings(
    val rate: Float = DEFAULT_RATE,
    val pitch: Float = DEFAULT_PITCH,
    val voice: VoiceKind = VoiceKind.RECORDED,
    val gapMs: Int = DEFAULT_GAP_MS,
) {
    init {
        require(rate in 0.3f..2.0f) { "rate out of range: $rate" }
        require(pitch in 0.5f..2.0f) { "pitch out of range: $pitch" }
        require(gapMs in 0..500) { "gapMs out of range: $gapMs" }
    }

    companion object {
        const val DEFAULT_RATE = 0.9f
        const val DEFAULT_PITCH = 1.0f
        const val DEFAULT_GAP_MS = 0
    }
}
