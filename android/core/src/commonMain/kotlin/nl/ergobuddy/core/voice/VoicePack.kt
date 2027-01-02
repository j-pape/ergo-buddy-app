package nl.ergobuddy.core.voice

import nl.ergobuddy.core.bingo.BingoCue
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.Deviation
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.workout.TargetMetric

/** A piece of a line: fixed words or a slot that [VoiceTemplates] fills in. */
sealed interface Part {
    data class Say(val text: String) : Part
    /** "Blok drie, drempel." */
    data object BlockNoName : Part
    data object BlockNameOnly : Part
    data object BlockDuration : Part
    data object BlockTarget : Part
    data object NextName : Part
    data object Count : Part
    data object DeviationPhrase : Part
}

/**
 * Everything of the coach that belongs to one language: the sentences, the number words, the forms of the units and where the recorded clips are.
 * Which of them is said when is decided by [VoiceTemplates]. A new language adds one of these.
 *
 * Sentences with a number or another slot in them are given as a whole, as the list of clips they are made of, so that a language can order its words as
 * it likes. Clip ids are built by [fixed], [numberSeg] and the like and are the same in every language: each language has its own [clipDirectory].
 */
abstract class VoicePack {
    abstract val language: Language

    /** The recorded clips in the app's resources, without a slash at the end. */
    abstract val clipDirectory: String

    /** The voice of the phone that speaks when a clip is missing (BCP 47). */
    abstract val deviceVoiceTag: String

    /** The voices of the phone that will do, the best first. Without any of them the Dutch coach uses the phone's default, the English one says nothing. */
    open val deviceVoiceTags: List<String> get() = listOf(deviceVoiceTag)

    /** The split times that are one clip (none where a split is said as its numbers). */
    open val splitClips: List<Seg> get() = emptyList()

    /** Further clips of a language, recorded besides those that every language has. */
    open val extraClips: List<Seg> get() = emptyList()

    /** Finishes a line that was put together from pieces, for a language that has to mark where its sentences end and begin. */
    open fun sentences(segs: List<Seg>): List<Seg> = segs

    /** The number as words. */
    abstract fun numberWords(n: Int): String

    // ---- the lines of a workout

    /**
     * The variants per type of event, as many as `MotivationConfig.variants` says. The first of [MotivationType.BLOCK_START] and of
     * [MotivationType.NEXT_BLOCK_PREVIEW], and the second of [MotivationType.LAST_10_SECONDS], are the ones said in a rest, warm-up or cool-down: they
     * must not cheer. The third of [MotivationType.NEXT_BLOCK_PREVIEW] is replaced by the first there.
     */
    abstract val lines: Map<MotivationType, List<List<Part>>>

    /** The lines for a stroke rate target (too low, too high), said instead of those for [MotivationType.WENT_OUT_OF_RANGE_LOW] and `_HIGH`. */
    abstract val strokeRateLow: List<String>
    abstract val strokeRateHigh: List<String>

    /** The preview and the last stretch of a distance block. */
    abstract val previewMeters: String
    abstract val lastMeters: String

    /** The start of an effort in a fast series. */
    abstract val go: String

    /** 3, 2 and 1 of a countdown. */
    abstract val countWords: Map<Int, String>

    /** Block names that are always recorded. */
    abstract val defaultBlockNames: List<String>

    // ---- numbers, times and targets

    abstract fun blockNumber(n: Int): Seg

    /** The number of a block and its name as one clip. */
    abstract fun blockNumberName(n: Int, spokenName: String): Seg

    /** The distances that have a clip of their own. */
    abstract val recordedDistances: List<Int>
    abstract fun distance(meters: Int): Seg
    abstract fun minutes(m: Int): Seg
    abstract fun seconds(s: Int): Seg

    /** A split time as speech. */
    abstract fun splitTime(sec: Int): List<Seg>

    abstract fun strokeRate(spm: Int): Seg

    /** A power range in watts; [combined] = both are on the steps that are recorded as one piece with their words. */
    abstract fun powerRange(minW: Int, maxW: Int, combined: Boolean): List<Seg>
    abstract fun heartRateRange(minBpm: Int, maxBpm: Int, combined: Boolean): List<Seg>

    /** The pieces of [powerRange] and [heartRateRange] that are recorded for the value [v]. */
    abstract fun powerRangeClips(v: Int): List<Seg>
    abstract fun heartRateRangeClips(v: Int): List<Seg>

    /** A split range from the two times. */
    abstract fun splitRange(first: List<Seg>, second: List<Seg>): List<Seg>

    /** "six watts under the zone"; [metric] is the one the numbers are in. */
    abstract fun deviation(metric: TargetMetric?, deviation: Deviation): List<Seg>

    /** The single words and unit forms that are clips of their own, in the order they are recorded: [fragments] before [deviationFragments]. */
    abstract val fragments: List<String>
    abstract val deviationFragments: List<String>

    /** The clips of amount and unit in one piece. */
    abstract fun deviationClips(): List<Seg>

    // ---- ramp test

    abstract fun rampStep(step: Int, watts: Int): List<Seg>
    abstract val rampStepWord: String
    abstract val rampWarning: String
    abstract val rampEasier: String
    abstract val rampEnded: String
    abstract val rampAborted: String
    abstract val rampLinkLost: String
    abstract val rampCooldown: String

    // ---- games

    /** The sentence of a race cue; null when it has none (a distance without a sentence). */
    abstract fun raceText(cue: RaceCue): String?

    /** The distances [raceText] has a sentence with "to go" for. */
    abstract val raceDistancesToGo: Collection<Int>

    /** The order of Commando as said and shown, with or without "commando" in front. */
    abstract fun commandOrder(word: CommandWord, withCommand: Boolean): String
    abstract val commandMeasuring: String
    abstract val commandFollowed: String
    abstract val commandIgnored: String
    abstract val commandFooled: String
    abstract val commandOut: String

    /** How many orders the rower held. */
    abstract fun commandHeld(orders: Int): List<Seg>

    /** The pieces of [commandHeld] that are not numbers. */
    abstract val commandHeldFragments: List<String>

    abstract fun tugText(cue: TugCue): String
    abstract fun diveText(cue: DiveCue): String
    abstract fun climbText(cue: ClimbCue): String
    abstract fun knockoutText(cue: KnockoutCue): String
    abstract fun slingshotText(cue: SlingshotCue): String
    abstract fun bingoText(cue: BingoCue): String

    // ---- clips

    /** A fixed piece of text. */
    fun fixed(text: String) = Seg("t_" + slug(text), text)

    fun numberSeg(n: Int) = Seg(if (n in 0..VoiceTemplates.MAX_NUMBER) "n_$n" else null, numberWords(n))

    companion object {
        /** The part of a clip id that is made of a text. */
        fun slug(text: String): String = buildString {
            for (c in text.lowercase()) {
                val m = when (c) { 'é', 'è', 'ë' -> 'e'; 'ï' -> 'i'; 'ö' -> 'o'; 'ü' -> 'u'; else -> c }
                if (m in 'a'..'z' || m in '0'..'9') append(m) else if (isNotEmpty() && last() != '_') append('_')
            }
        }.trim('_')

        fun of(language: Language): VoicePack = when (language) {
            Language.DUTCH -> DutchVoicePack
            Language.ENGLISH -> EnglishVoicePack
        }
    }
}
