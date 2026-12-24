package nl.ergobuddy.core.fitness

import nl.ergobuddy.core.workout.BlockKind

internal const val DAY = FitnessConfig.DAY_MS

/** A block for [workout]: duration and the steady values rowed in it. */
internal data class Part(
    val kind: BlockKind,
    val seconds: Int,
    val power: Double = 150.0,
    val heart: Double? = 140.0,
    val paused: Boolean = false,
)

/** Warm-up of 5 minutes followed by the given blocks, sampled once a second (or every [sampleEverySec]). */
internal fun workout(
    vararg parts: Part,
    ftp: Int = 200,
    maxHr: Int? = 180,
    demo: Boolean = false,
    source: HeartRateSource = HeartRateSource.STRAP,
    warmupSec: Int = 300,
    sampleEverySec: Int = 1,
    power: ((tSec: Int, part: Part) -> Double)? = null,
): FitnessWorkout {
    val all = listOf(Part(BlockKind.WARMUP, warmupSec, 110.0, 115.0)) + parts
    val blocks = mutableListOf<FitnessBlock>()
    val samples = mutableListOf<FitnessSample>()
    var t = 0
    for (part in all) {
        blocks += FitnessBlock(part.kind, t, t + part.seconds, part.paused)
        for (s in t until t + part.seconds step sampleEverySec) {
            samples += FitnessSample(s, power?.invoke(s, part) ?: part.power, part.heart, 22.0)
        }
        t += part.seconds
    }
    return FitnessWorkout(0, "waterrower", source, demo, ftp, maxHr, 60, blocks, samples)
}

/** A measurement on [day] with the given watts at 140 bpm (HR0 80 without a resting heart rate: index = watts / 60). */
internal fun measurement(
    day: Double,
    watts: Double,
    heart: Double = 140.0,
    spm: Double? = 22.0,
    ftp: Int = 200,
    machine: String = "waterrower",
    source: HeartRateSource = HeartRateSource.STRAP,
) = FitnessMeasurement((day * DAY).toLong(), machine, source, watts, heart, spm, ftp)

/** 6 baseline and 5 recent measurements 3 days apart: days 0..15 and 18..30. */
internal fun history(base: Double, vararg later: Double): List<FitnessMeasurement> =
    (List(6) { base } + later.toList()).mapIndexed { i, w -> measurement(i * 3.0, w) }
