package nl.ergobuddy.core.voice

import nl.ergobuddy.core.bingo.BingoCue
import nl.ergobuddy.core.language.ContentNames
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.MetricUnit
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.present.ShownTarget
import nl.ergobuddy.core.present.deviationOf
import nl.ergobuddy.core.race.RaceCoach
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.ramp.RampCue
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/** One piece of a spoken sentence: its [text] and the id of the recorded clip, or null if there is no recording for it (e.g. a number above 400). */
data class Seg(val id: String?, val text: String)

/** Something to say: a sequence of segments. Speak it with the recorded clips when all exist, otherwise as one sentence with the device voice. */
data class Utterance(val segs: List<Seg>) {
    /** The whole sentence as text (for the device voice and for display). */
    val text: String get() = segs.joinToString(" ") { it.text }

    /** The clip ids, or null when a piece has no clip id. */
    val clipIds: List<String>? get() = if (segs.all { it.id != null }) segs.map { it.id!! } else null

    /** The clip ids if every piece exists in [library]; otherwise null (never mix voices within one sentence). */
    fun clipsIn(library: ClipLibrary): List<String>? = clipIds?.takeIf { ids -> ids.all { library.has(it) } }
}

/** Which recorded clips are available. */
fun interface ClipLibrary {
    fun has(id: String): Boolean
}

/**
 * The spoken lines of the coach in one language: which line an event gets, how its slots are filled and which clips it is made of. The sentences and
 * words themselves are in the [VoicePack]. The list of clips to record ([requiredClips], exported to tools/voice/phrases.<language>.json) comes from
 * here as well.
 *
 * Block names of built-in workouts are said in the language of the pack (see [ContentNames]); tell which workout is rowed with `workoutId`.
 */
class VoiceTemplates private constructor(val pack: VoicePack) {
    private val names = ContentNames.of(pack.language)

    /** Block name as spoken: digits as words ("Drempel 1" becomes "Drempel één"). */
    fun spokenName(name: String): String =
        // names are free text: a number too large to be one stays as digits
        Regex("\\d+").replace(name) { match -> match.value.toIntOrNull()?.let(pack::numberWords) ?: match.value }

    private fun nameSeg(name: String): Seg {
        val spoken = spokenName(name)
        return Seg("b_" + VoicePack.slug(spoken), "$spoken.")
    }

    private fun fixed(text: String) = pack.fixed(text)

    /**
     * "Blok drie, drempel." as one clip for blocks 1..10 with a common name, otherwise as two clips. In a workout with fast interval series
     * only the name is said beyond the recorded block numbers.
     */
    private fun blockNoName(n: Int, name: String, fastSeries: Boolean): List<Seg> = when {
        n > MAX_BLOCK_NUMBER && fastSeries -> listOf(nameSeg(name))
        n in 1..MAX_COMBINED_BLOCK && name in combinedNames -> listOf(pack.blockNumberName(n, spokenName(name)))
        else -> listOf(pack.blockNumber(n), nameSeg(name))
    }

    private fun onStep(v: Int, range: IntRange) = v in range && v % 5 == 0

    private fun duration(sec: Int): List<Seg> {
        if (sec < 60) return listOf(pack.seconds(sec))
        val m = sec / 60
        val rest = sec % 60
        return if (rest == 0) listOf(pack.minutes(m)) else listOf(pack.minutes(m), pack.numberSeg(rest))
    }

    /**
     * The target as speech in [display]: a power target is said as a split when the rower reads splits, and a split target in watts when the rower reads
     * watts, with the same numbers the screen shows (see [ShownTarget]). The split is said fast first ("tussen één vijftig en één achtenvijftig"), as
     * the recorded phrase for a split target always did.
     */
    private fun targetSegs(t: Target?, display: PowerDisplay? = null): List<Seg> {
        val shown = t?.let { ShownTarget.of(it, display) }?.takeIf { it.converted }
        return when {
            shown == null -> targetSegsAsMade(t)
            shown.unit == MetricUnit.SEC_PER_500 ->
                pack.splitRange(pack.splitTime(shown.hard), pack.splitTime(shown.easy ?: SLOWEST_SAID_SEC))
            else -> powerRangeSegs(shown.easy ?: 0, shown.hard)
        }
    }

    private fun powerRangeSegs(minW: Int, maxW: Int): List<Seg> =
        pack.powerRange(minW, maxW, onStep(minW, POWER_STEP_RANGE) && onStep(maxW, POWER_STEP_RANGE))

    private fun targetSegsAsMade(t: Target?): List<Seg> = when (t) {
        is Target.Power -> powerRangeSegs(t.minW, t.maxW)
        is Target.HeartRate -> pack.heartRateRange(t.minBpm, t.maxBpm, onStep(t.minBpm, HR_STEP_RANGE) && onStep(t.maxBpm, HR_STEP_RANGE))
        is Target.Split -> pack.splitRange(pack.splitTime(t.fastestSec), pack.splitTime(t.slowestSec))
        is Target.StrokeRate -> listOf(pack.strokeRate((t.minSpm + t.maxSpm) / 2))
        null -> emptyList()
    }

    /**
     * Everything that may be said for block [index] at a moment known beforehand: the preview of it, its start line, half way and the last ten
     * seconds, in every variant, and the countdown words, as they are said in a group. For a voice that has to have them ready.
     */
    fun blockLines(blocks: List<Block>, index: Int, display: PowerDisplay? = null, workoutId: String? = null): List<Utterance> {
        if (index !in blocks.indices) return emptyList()
        val state = WorkoutEngine(Workout("", blocks)).start(0)
        fun variants(type: MotivationType, block: Int, params: Map<String, Int>) = (0..3).mapNotNull {
            compose(MotivationEvent(type, "${type.name.lowercase()}_$it", MotivationPriority.NORMAL, block, params), state, blocks, together = true, display = display, workoutId = workoutId)
        }
        val preview = if (index > 0) variants(MotivationType.NEXT_BLOCK_PREVIEW, index - 1, mapOf("next_block" to index)) else emptyList()
        val during = listOf(MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.LAST_10_SECONDS).flatMap { variants(it, index, emptyMap()) }
        return (during + preview + (1..3).map(::countdown)).distinct()
    }

    /** "Drie", "twee" or "een" on its own, for the countdown before a group workout. */
    fun countdown(seconds: Int): Utterance = Utterance(listOf(count(seconds)))

    private fun count(seconds: Int?) = fixed(pack.countWords[seconds] ?: pack.countWords.getValue(1))

    /**
     * Builds the utterance for an event, or null if there is nothing sensible to say (e.g. range feedback without a deviation).
     * [state] is the state the event was produced from, [blocks] the workout's blocks.
     *
     * [together] is for a group, where the others may hear the same line at the same moment in the same room: only what is the same for everybody
     * is said, so of the targets only a stroke rate (the others are each rower's own, and stay on the screen).
     */
    fun compose(
        event: MotivationEvent, state: WorkoutState, blocks: List<Block>, together: Boolean = false, display: PowerDisplay? = null, workoutId: String? = null,
    ): Utterance? {
        val variant = event.key.substringAfterLast('_').toIntOrNull() ?: 0
        val list = pack.lines[event.type] ?: return null
        val planned = blocks.getOrNull(event.blockIndex)
        // a heart rate block held against the power that stands in for it is announced with that power: the block of the moment, or the one ahead
        val block = if (planned?.heartRateStandIn == null) planned else when (event.blockIndex) {
            state.blockIndex -> state.block
            state.blockIndex + 1 -> state.nextBlock ?: planned
            else -> planned
        }
        // Rest, warming-up and cool-down are not for cheering: those get the plain lines only.
        val calm = block != null && block.kind in CALM_KINDS
        // in a rest there is nothing to encourage at all, also not on the way through a rest over a distance
        if (block?.kind == BlockKind.REST && (event.type == MotivationType.HALFWAY || event.type == MotivationType.LAST_10_SECONDS)) return null
        var parts = list[(if (calm) calmVariant(event.type, variant) else variant).coerceIn(0, list.size - 1)]

        if (event.type == MotivationType.BLOCK_START && block?.shortCues == true) return Utterance(pack.sentences(shortStart(blocks, event.blockIndex, together, display, workoutId)))
        val inMeters = event.params["meters"] != null
        if (inMeters && event.type == MotivationType.LAST_10_SECONDS) return if (calm) null else Utterance(listOf(fixed(pack.lastMeters)))
        if (inMeters && event.type == MotivationType.NEXT_BLOCK_PREVIEW) parts = listOf(Part.Say(pack.previewMeters), Part.NextName)
        val spmTarget = state.target?.metric == TargetMetric.STROKE_RATE
        if (spmTarget && event.type == MotivationType.WENT_OUT_OF_RANGE_LOW) parts = listOf(Part.Say(pack.strokeRateLow[variant.coerceIn(0, pack.strokeRateLow.size - 1)]), Part.DeviationPhrase)
        if (spmTarget && event.type == MotivationType.WENT_OUT_OF_RANGE_HIGH) parts = listOf(Part.Say(pack.strokeRateHigh[variant.coerceIn(0, pack.strokeRateHigh.size - 1)]), Part.DeviationPhrase)

        val segs = ArrayList<Seg>()
        for (p in parts) {
            when (p) {
                is Part.Say -> segs.add(fixed(p.text))
                Part.BlockNoName -> segs.addAll(blockNoName(event.blockIndex + 1, names.blockName(workoutId, (block ?: return null).name), blocks.any { it.shortCues }))
                Part.BlockNameOnly -> segs.add(nameSeg(names.blockName(workoutId, (block ?: return null).name)))
                Part.BlockDuration -> {
                    val b = block ?: return null
                    val meters = b.distanceM
                    if (meters != null) segs.add(pack.distance(meters)) else segs.addAll(duration(b.durationSec))
                }
                Part.BlockTarget -> {
                    val b = block ?: return null
                    // a very short block: the line has to be over before the countdown, so the target stays on the screen
                    if (b.distanceM != null || b.durationSec >= TARGET_SAID_FROM_SEC) segs.addAll(targetSegs(spokenTarget(b.target, together), display))
                }
                Part.NextName -> segs.add(nameSeg(names.blockName(workoutId, (blocks.getOrNull(event.params["next_block"] ?: -1) ?: return null).name)))
                Part.Count -> segs.add(count(event.params["seconds"]))
                Part.DeviationPhrase -> {
                    val ts = state.target ?: return null
                    // the numbers of the screen: a power target read as split is corrected in seconds, a split target read as watts in watts
                    val shown = block?.target?.let { ShownTarget.of(it, display) }?.takeIf { it.converted }
                    val d = deviationOf(ts, shown) ?: return null
                    val metric = when (shown?.unit) { MetricUnit.SEC_PER_500 -> TargetMetric.SPLIT; MetricUnit.WATT -> TargetMetric.POWER; else -> ts.metric }
                    segs.addAll(pack.deviation(metric, d))
                }
            }
        }
        return Utterance(pack.sentences(segs))
    }

    /** The variant of a calm block: the plain one, or in a preview one of the two that do not cheer. */
    private fun calmVariant(type: MotivationType, variant: Int): Int = when (type) {
        MotivationType.BLOCK_START -> 0
        MotivationType.NEXT_BLOCK_PREVIEW -> if (variant == 2) 0 else variant
        // "Tien seconden te gaan, bijna klaar!": the other two ask for more
        MotivationType.LAST_10_SECONDS -> 1
        else -> variant
    }


    /** Start of a block in a fast series: "Rust." or "Aan!"; only the first effort of the series also gets the target. */
    private fun shortStart(blocks: List<Block>, index: Int, together: Boolean, display: PowerDisplay?, workoutId: String?): List<Seg> {
        val block = blocks[index]
        if (block.kind == BlockKind.REST) return listOf(nameSeg(names.blockName(workoutId, block.name)))
        val previousWork = blocks.subList(0, index).lastOrNull { it.kind != BlockKind.REST }
        return listOf(fixed(pack.go)) + if (previousWork?.shortCues == true) emptyList() else targetSegs(spokenTarget(block.target, together), display)
    }

    private fun spokenTarget(target: Target?, together: Boolean): Target? = if (together && target !is Target.StrokeRate) null else target

    // ---- ramp test cues

    private val rampTexts get() = with(pack) { listOf(rampStepWord, rampWarning, rampEasier, rampEnded, rampAborted, rampLinkLost, rampCooldown) }

    /** The line for a ramp test cue ("Stap zeven, honderdvijftig watt."), or null when nothing is said (a step that is skipped by the voice). */
    fun composeRamp(cue: RampCue): Utterance? = when (cue) {
        is RampCue.StepStart -> if (!cue.spoken) null else Utterance(pack.sentences(pack.rampStep(cue.step, cue.watts)))
        RampCue.Warning -> line(pack.rampWarning)
        RampCue.Easier -> line(pack.rampEasier)
        is RampCue.RampEnded -> line(
            when (cue.reason) {
                RampEndReason.NO_DATA -> pack.rampAborted
                RampEndReason.LINK_LOST -> pack.rampLinkLost
                else -> pack.rampEnded
            },
        )
        RampCue.CooldownStart -> line(pack.rampCooldown)
    }

    private fun line(text: String) = Utterance(listOf(fixed(text)))

    /** Names that also have one clip with the block number ("Blok drie, drempel."). */
    private val combinedNames: Set<String> by lazy {
        (pack.defaultBlockNames +
            DemoWorkouts.pyramid.blocks.map { names.blockName(WorkoutLibrary.pyramide4x4.id, it.name) } +
            RampProtocol.warmupBlocks.map { names.blockName(RampProtocol.WORKOUT_ID, it.name) }).toSet()
    }

    /**
     * The other block names of the library, each recorded once (said after a separate "Blok drie,"). The Tabata names ("Tabata 1.1") are left to the
     * device voice as before.
     */
    private val libraryNames: List<String> by lazy {
        WorkoutLibrary.all.filterNot { it.openEnded }.flatMap { t -> t.blocks.map { names.blockName(t.id, it.name) } }.distinct().filterNot { '.' in it }
    }

    // ---- race

    /** What the coach says for a race cue, as one clip; null for a cue without a sentence. */
    fun race(cue: RaceCue): Utterance? = pack.raceText(cue)?.let(::line)

    // ---- the games

    /** The order as said and shown: "Sneller!" or "Commando: sneller!"; "Stop" and "Houd vast" only with commando (without, null). */
    fun commandOrderLine(word: CommandWord, withCommand: Boolean): String? =
        if (!withCommand && (word == CommandWord.STOP || word == CommandWord.HOLD)) null else pack.commandOrder(word, withCommand)

    /** What the coach says in Commando; null for an order that does not exist without commando. */
    fun command(cue: CommandCue): Utterance? = when (cue) {
        is CommandCue.Order -> commandOrderLine(cue.word, cue.withCommand)?.let(::line)
        CommandCue.Measuring -> line(pack.commandMeasuring)
        CommandCue.Followed -> line(pack.commandFollowed)
        CommandCue.Ignored -> line(pack.commandIgnored)
        CommandCue.Fooled -> line(pack.commandFooled)
        CommandCue.Out -> line(pack.commandOut)
        is CommandCue.Held -> Utterance(pack.commandHeld(cue.orders))
    }

    /** What the coach says in Touwtrekken. */
    fun tug(cue: TugCue): Utterance = line(pack.tugText(cue))

    /** What the coach says in Schatduiken ("Halverwege." and "Nog dertig seconden." are the lines of Race and Bingo). */
    fun dive(cue: DiveCue): Utterance = line(pack.diveText(cue))

    /** What the coach says in Bergop. */
    fun climb(cue: ClimbCue): Utterance = line(pack.climbText(cue))

    /** What the coach says in the Afvalrace. */
    fun knockout(cue: KnockoutCue): Utterance = line(pack.knockoutText(cue))

    /** What the coach says in Slingshot, as one clip. */
    fun slingshot(cue: SlingshotCue): Utterance = line(pack.slingshotText(cue))

    /** What the coach says in Bingo, as one clip. */
    fun bingo(cue: BingoCue): Utterance = line(pack.bingoText(cue))

    /** Every sentence of the games of 0.7.0: the clips to record. */
    private fun gameTexts070(): List<String> = buildList {
        for (w in CommandWord.entries) for (c in listOf(true, false)) commandOrderLine(w, c)?.let { add(it) }
        with(pack) { addAll(listOf(commandMeasuring, commandFollowed, commandIgnored, commandFooled, commandOut)) }
        addAll(pack.commandHeldFragments)
        TugCue.entries.forEach { add(pack.tugText(it)) }
        DiveCue.entries.forEach { add(pack.diveText(it)) }
        listOf(ClimbCue.Push, ClimbCue.RollBack, ClimbCue.OneMinute, ClimbCue.Done).forEach { add(pack.climbText(it)) }
        ClimbPeak.entries.forEach { add(pack.climbText(ClimbCue.Top(it))) }
        KnockoutCue.entries.forEach { add(pack.knockoutText(it)) }
    }

    /** Every sentence a race can say: the clips to record. */
    private fun raceTexts(): List<String> {
        val out = LinkedHashSet<String>()
        for (k in RaceCue.Kind.entries) {
            val metres = when (k) {
                RaceCue.Kind.TO_GO -> pack.raceDistancesToGo
                RaceCue.Kind.HALFWAY_TO_GO -> RaceCoach.HALFWAY_WITH_DISTANCE
                else -> setOf(0)
            }
            for (m in metres) pack.raceText(RaceCue(k, m))?.let { out += it }
        }
        return out.toList()
    }

    /** Everything that has to be recorded: clip id to the text to speak. Deterministic order. */
    fun requiredClips(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        fun add(s: Seg) { out[s.id!!] = s.text }
        for ((_, variants) in pack.lines) for (v in variants) for (p in v) if (p is Part.Say) add(fixed(p.text))
        pack.fragments.forEach { add(fixed(it)) }
        pack.countWords.values.forEach { add(fixed(it)) }
        rampTexts.forEach { add(fixed(it)) }
        pack.deviationFragments.forEach { add(fixed(it)) }
        for (w in POWER_STEP_RANGE step 5) pack.powerRangeClips(w).forEach(::add)
        for (b in HR_STEP_RANGE step 5) pack.heartRateRangeClips(b).forEach(::add)
        pack.deviationClips().forEach(::add)
        for (n in 1..MAX_BLOCK_NUMBER) add(pack.blockNumber(n))
        for (n in 0..MAX_NUMBER) add(pack.numberSeg(n))
        for (m in 1..MAX_MINUTES) add(pack.minutes(m))
        pack.splitClips.forEach(::add)
        pack.extraClips.forEach(::add)
        for (s in 1..59) add(pack.seconds(s))
        (pack.strokeRateLow + pack.strokeRateHigh + pack.previewMeters + pack.lastMeters + pack.go).forEach { add(fixed(it)) }
        raceTexts().forEach { add(fixed(it)) }
        gameTexts070().forEach { add(fixed(it)) }
        SlingshotCue.entries.forEach { add(fixed(pack.slingshotText(it))) }
        BingoCue.entries.forEach { add(fixed(pack.bingoText(it))) }
        pack.recordedDistances.forEach { add(pack.distance(it)) }
        for (spm in SPM_TARGETS) add(pack.strokeRate(spm))
        val combined = combinedNames.toList()
        (combined + libraryNames).distinct().forEach { add(nameSeg(it)) }
        for (n in 1..MAX_COMBINED_BLOCK) combined.forEach { add(pack.blockNumberName(n, spokenName(it))) }
        return out
    }

    companion object {
        const val MAX_NUMBER = 400
        const val MAX_BLOCK_NUMBER = 30
        const val MAX_MINUTES = 60
        internal val SPM_TARGETS = 16..30

        private const val MAX_COMBINED_BLOCK = 10
        private val POWER_STEP_RANGE = 60..360
        private val HR_STEP_RANGE = 100..200
        private const val SLOWEST_SAID_SEC = 300
        private const val TARGET_SAID_FROM_SEC = 12
        private val CALM_KINDS = setOf(BlockKind.REST, BlockKind.WARMUP, BlockKind.COOLDOWN)

        private val dutch by lazy { VoiceTemplates(DutchVoicePack) }
        private val english by lazy { VoiceTemplates(EnglishVoicePack) }

        /** The coach of [language]. */
        fun of(language: Language): VoiceTemplates = when (language) {
            Language.DUTCH -> dutch
            Language.ENGLISH -> english
        }
    }
}
