package nl.ergobuddy.core.voice

import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.Deviation
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.present.ShownTarget
import nl.ergobuddy.core.present.deviationOf
import nl.ergobuddy.core.present.MetricUnit
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.motivation.MotivationPriority

/** One piece of a spoken sentence: its Dutch [text] and the id of the recorded clip, or null if there is no recording for it (e.g. a number above 400). */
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
 * The spoken lines of the coach: every [MotivationEvent] key and variant as a sequence of fixed fragments and slots (numbers, durations, block names).
 * This table is the single source of truth: the Dutch text for the device voice, the clip ids for the recorded voice and the list of clips to record
 * ([requiredClips], exported to tools/voice/phrases.nl.json) all come from here.
 *
 * Fragments are long where the text is fixed and cut at natural boundaries around the slots, so the joined clips sound like one sentence.
 */
object VoiceTemplates {
    const val MAX_NUMBER = 400
    const val MAX_BLOCK_NUMBER = 30
    const val MAX_MINUTES = 60

    private sealed interface Part {
        data class Say(val text: String) : Part
        data object BlockNoName : Part
        data object BlockNameOnly : Part
        data object BlockDuration : Part
        data object BlockTarget : Part
        data object NextName : Part
        data object Count : Part
        data object DeviationPhrase : Part
    }

    private fun say(t: String) = Part.Say(t)

    private val blockStartTail = listOf(Part.BlockDuration, Part.BlockTarget)

    private val templates: Map<MotivationType, List<List<Part>>> = mapOf(
        MotivationType.BLOCK_START to listOf(
            listOf(Part.BlockNoName) + blockStartTail,
            listOf(say("Daar gaan we:"), Part.BlockNameOnly) + blockStartTail,
            listOf(Part.BlockNoName) + blockStartTail + say("Je kunt het!"),
        ),
        MotivationType.HALFWAY to listOf(
            listOf(say("Halverwege, goed bezig!")),
            listOf(say("De helft zit erop. Blijf lekker doorgaan!")),
            listOf(say("Halverwege dit blok. Sterk bezig!")),
            listOf(say("Halverwege, lekker bezig!")),
        ),
        MotivationType.NEXT_BLOCK_PREVIEW to listOf(
            listOf(say("Nog dertig seconden, straks"), Part.NextName),
            listOf(say("Dertig seconden te gaan. Daarna volgt"), Part.NextName),
            listOf(say("Houd vol, nog dertig seconden. Dan komt"), Part.NextName),
        ),
        MotivationType.LAST_10_SECONDS to listOf(
            listOf(say("Nog tien seconden, geef alles!")),
            listOf(say("Tien seconden te gaan, bijna klaar!")),
            listOf(say("Nog tien seconden. Hou vol!")),
        ),
        MotivationType.COUNTDOWN to listOf(listOf(Part.Count)),
        MotivationType.WENT_OUT_OF_RANGE_LOW to listOf(
            listOf(say("Iets harder, je zit"), Part.DeviationPhrase),
            listOf(say("Zet er wat meer druk op, je zit"), Part.DeviationPhrase),
            listOf(say("Een tikkeltje meer gas, je zit"), Part.DeviationPhrase),
        ),
        MotivationType.WENT_OUT_OF_RANGE_HIGH to listOf(
            listOf(say("Rustiger aan, je zit"), Part.DeviationPhrase),
            listOf(say("Haal even wat gas terug, je zit"), Part.DeviationPhrase),
            listOf(say("Niet te snel, je zit"), Part.DeviationPhrase),
        ),
        MotivationType.BACK_IN_RANGE to listOf(
            listOf(say("Mooi, je zit weer in de zone!")),
            listOf(say("Dat is het, weer op koers!")),
            listOf(say("Perfect, hou dit vast!")),
        ),
        MotivationType.WORKOUT_DONE to listOf(
            listOf(say("Workout klaar. Goed gedaan!")),
            listOf(say("Dat zit erop. Topprestatie!")),
            listOf(say("Klaar! Je mag trots zijn.")),
        ),
    )

    // a stroke rate target is not about pushing harder: its own lines
    private val spmLow = listOf("Iets vaker halen, je zit", "Iets vlugger, je zit", "Kom iets omhoog, je zit")
    private val spmHigh = listOf("Iets rustiger halen, je zit", "Neem de tijd, je zit", "Kom iets omlaag, je zit")

    // distance blocks and fast interval series
    private const val PREVIEW_METERS = "Nog tweehonderd meter, straks"
    private const val LAST_METERS = "Nog honderd meter, geef alles!"
    private const val GO = "Aan!"
    private val distanceWords = mapOf(
        250 to "tweehonderdvijftig meter", 500 to "vijfhonderd meter", 750 to "zevenhonderdvijftig meter", 1000 to "duizend meter",
        2000 to "tweeduizend meter", 3000 to "drieduizend meter", 5000 to "vijf kilometer", 10000 to "tien kilometer",
    )
    private const val MAX_SPM_DEVIATION = 10
    private val SPM_TARGETS = 16..30

    // fixed words around the slots
    private const val AND = "en"
    private const val POWER_RANGE = "tussen"
    private const val POWER_UNIT_END = "watt."
    private const val HR_RANGE = "met je hartslag tussen"
    private const val HR_UNIT_END = "slagen per minuut."
    private const val SPLIT_RANGE = "met een split tussen"
    private val countWords = mapOf(3 to "Drie.", 2 to "Twee.", 1 to "Eén.")

    private fun deviationUnit(metric: TargetMetric?, d: Deviation): String {
        val one = d.amount == 1
        return when (metric) {
            TargetMetric.POWER -> if (d.kind == DeviationKind.BELOW) "watt onder de zone." else "watt boven de zone."
            TargetMetric.HEART_RATE -> when {
                d.kind == DeviationKind.BELOW -> if (one) "slag onder de zone." else "slagen onder de zone."
                else -> if (one) "slag boven de zone." else "slagen boven de zone."
            }
            TargetMetric.SPLIT -> when {
                d.kind == DeviationKind.SLOWER -> if (one) "seconde te langzaam." else "seconden te langzaam."
                else -> if (one) "seconde te snel." else "seconden te snel."
            }
            TargetMetric.STROKE_RATE -> when {
                d.kind == DeviationKind.BELOW -> if (one) "slag onder je tempo." else "slagen onder je tempo."
                else -> if (one) "slag boven je tempo." else "slagen boven je tempo."
            }
            null -> ""
        }
    }

    private val allDeviationUnits = listOf(
        "watt onder de zone.", "watt boven de zone.",
        "slag onder de zone.", "slagen onder de zone.", "slag boven de zone.", "slagen boven de zone.",
        "seconde te langzaam.", "seconden te langzaam.", "seconde te snel.", "seconden te snel.",
        "slag onder je tempo.", "slagen onder je tempo.", "slag boven je tempo.", "slagen boven je tempo.",
    )

    // ---- segment builders (ids are stable; see tools/voice)

    fun slug(text: String): String = buildString {
        for (c in text.lowercase()) {
            val m = when (c) { 'é', 'è', 'ë' -> 'e'; 'ï' -> 'i'; 'ö' -> 'o'; 'ü' -> 'u'; else -> c }
            if (m in 'a'..'z' || m in '0'..'9') append(m) else if (isNotEmpty() && last() != '_') append('_')
        }
    }.trim('_')

    private fun fixed(text: String) = Seg("t_" + slug(text), text)
    private fun num(n: Int) = Seg(if (n in 0..MAX_NUMBER) "n_$n" else null, DutchNumbers.words(n))
    private fun blockNo(n: Int) = Seg(if (n in 1..MAX_BLOCK_NUMBER) "blok_$n" else null, "Blok ${DutchNumbers.words(n)},")

    /** Block name as spoken: digits as words ("Drempel 1" becomes "Drempel één"). */
    fun spokenName(name: String): String =
        // names are free text: a number too large to be one stays as digits
        Regex("\\d+").replace(name) { match -> match.value.toIntOrNull()?.let(DutchNumbers::words) ?: match.value }

    private fun nameSeg(name: String): Seg {
        val spoken = spokenName(name)
        return Seg("b_" + slug(spoken), "$spoken.")
    }

    private fun distance(meters: Int) = Seg(if (meters in distanceWords) "d_$meters" else null, distanceWords[meters] ?: "$meters meter")
    private fun spmTarget(spm: Int) = Seg(if (spm in SPM_TARGETS) "sp_$spm" else null, "op tempo ${DutchNumbers.words(spm)}.")

    // ---- longer fragments for the common cases: fewer joins, so the sentence flows like one

    private const val MAX_COMBINED_BLOCK = 10
    private val POWER_STEP_RANGE = 60..360
    private val HR_STEP_RANGE = 100..200
    private const val MAX_COMBINED_DEVIATION = 25

    /**
     * "Blok drie, drempel." as one clip for blocks 1..10 with a common name, otherwise as two clips. In a workout with fast interval series
     * only the name is said beyond the recorded block numbers.
     */
    private fun blockNoName(n: Int, name: String, fastSeries: Boolean): List<Seg> = when {
        n > MAX_BLOCK_NUMBER && fastSeries -> listOf(nameSeg(name))
        n in 1..MAX_COMBINED_BLOCK && name in combinedNames -> listOf(blockNoNameSeg(n, name))
        else -> listOf(blockNo(n), nameSeg(name))
    }

    private fun blockNoNameSeg(n: Int, name: String): Seg {
        val spoken = spokenName(name)
        return Seg("bn_${n}_${slug(spoken)}", "Blok ${DutchNumbers.words(n)}, $spoken.")
    }

    private fun onStep(v: Int, range: IntRange) = v in range && v % 5 == 0
    private fun powerFrom(w: Int) = Seg("tp_$w", "$POWER_RANGE ${DutchNumbers.words(w)}")
    private fun powerTo(w: Int) = Seg("ep_$w", "$AND ${DutchNumbers.words(w)} watt.")
    private fun hrFrom(b: Int) = Seg("th_$b", "$HR_RANGE ${DutchNumbers.words(b)}")
    private fun hrTo(b: Int) = Seg("eh_$b", "$AND ${DutchNumbers.words(b)} slagen per minuut.")

    /** "zes watt onder de zone." as one clip for small amounts, otherwise number and unit as two clips. */
    private fun deviationSegs(unit: String, amount: Int): List<Seg> =
        if (amount in 1..MAX_COMBINED_DEVIATION) listOf(deviationSeg(unit, amount)) else listOf(num(amount), fixed(unit))

    private fun deviationSeg(unit: String, amount: Int) = Seg("dv_${slug(unit)}_$amount", "${DutchNumbers.words(amount)} $unit")

    private fun minutes(m: Int) = Seg(if (m in 1..MAX_MINUTES) "m_$m" else null, if (m == 1) "één minuut" else "${DutchNumbers.words(m)} minuten")
    private fun seconds(s: Int) = Seg(if (s in 1..59) "s_$s" else null, if (s == 1) "één seconde" else "${DutchNumbers.words(s)} seconden")

    private fun duration(sec: Int): List<Seg> {
        if (sec < 60) return listOf(seconds(sec))
        val m = sec / 60
        val rest = sec % 60
        return if (rest == 0) listOf(minutes(m)) else listOf(minutes(m), num(rest))
    }

    /** A split time as speech: "twee minuten", "één vijftig" or "twee nul vier". */
    private fun splitTime(sec: Int): List<Seg> {
        val m = sec / 60
        val s = sec % 60
        return when {
            s == 0 -> listOf(minutes(m))
            s < 10 -> listOf(num(m), num(0), num(s))
            else -> listOf(num(m), num(s))
        }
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
                listOf(fixed(SPLIT_RANGE)) + (shown.hard.let { splitTime(it) }) + fixed(AND) + (shown.easy?.let { splitTime(it) } ?: splitTime(SLOWEST_SAID_SEC))
            else -> powerRangeSegs(shown.easy ?: 0, shown.hard)
        }
    }

    private const val SLOWEST_SAID_SEC = 300

    private fun powerRangeSegs(minW: Int, maxW: Int): List<Seg> =
        if (onStep(minW, POWER_STEP_RANGE) && onStep(maxW, POWER_STEP_RANGE)) listOf(powerFrom(minW), powerTo(maxW))
        else listOf(fixed(POWER_RANGE), num(minW), fixed(AND), num(maxW), fixed(POWER_UNIT_END))

    private fun targetSegsAsMade(t: Target?): List<Seg> = when (t) {
        is Target.Power -> powerRangeSegs(t.minW, t.maxW)
        is Target.HeartRate ->
            if (onStep(t.minBpm, HR_STEP_RANGE) && onStep(t.maxBpm, HR_STEP_RANGE)) listOf(hrFrom(t.minBpm), hrTo(t.maxBpm))
            else listOf(fixed(HR_RANGE), num(t.minBpm), fixed(AND), num(t.maxBpm), fixed(HR_UNIT_END))
        is Target.Split -> listOf(fixed(SPLIT_RANGE)) + splitTime(t.fastestSec) + fixed(AND) + splitTime(t.slowestSec)
        is Target.StrokeRate -> listOf(spmTarget((t.minSpm + t.maxSpm) / 2))
        null -> emptyList()
    }

    /**
     * Everything that may be said for block [index] at a moment known beforehand: the preview of it, its start line, half way and the last ten
     * seconds, in every variant, and the countdown words, as they are said in a group. For a voice that has to have them ready.
     */
    fun blockLines(blocks: List<Block>, index: Int, display: PowerDisplay? = null): List<Utterance> {
        if (index !in blocks.indices) return emptyList()
        val state = WorkoutEngine(Workout("", blocks)).start(0)
        fun variants(type: MotivationType, block: Int, params: Map<String, Int>) = (0..3).mapNotNull {
            compose(MotivationEvent(type, "${type.name.lowercase()}_$it", MotivationPriority.NORMAL, block, params), state, blocks, together = true, display = display)
        }
        val preview = if (index > 0) variants(MotivationType.NEXT_BLOCK_PREVIEW, index - 1, mapOf("next_block" to index)) else emptyList()
        val during = listOf(MotivationType.BLOCK_START, MotivationType.HALFWAY, MotivationType.LAST_10_SECONDS).flatMap { variants(it, index, emptyMap()) }
        return (during + preview + (1..3).map(::countdown)).distinct()
    }

    /** "Drie", "twee" or "een" on its own, for the countdown before a group workout. */
    fun countdown(seconds: Int): Utterance = Utterance(listOf(fixed(countWords[seconds] ?: countWords.getValue(1))))

    /**
     * Builds the utterance for an event, or null if there is nothing sensible to say (e.g. range feedback without a deviation).
     * [state] is the state the event was produced from, [blocks] the workout's blocks.
     *
     * [together] is for a group, where the others may hear the same line at the same moment in the same room: only what is the same for everybody
     * is said, so of the targets only a stroke rate (the others are each rower's own, and stay on the screen).
     */
    fun compose(event: MotivationEvent, state: WorkoutState, blocks: List<Block>, together: Boolean = false, display: PowerDisplay? = null): Utterance? {
        val variant = event.key.substringAfterLast('_').toIntOrNull() ?: 0
        val list = templates[event.type] ?: return null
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

        if (event.type == MotivationType.BLOCK_START && block?.shortCues == true) return Utterance(shortStart(blocks, event.blockIndex, together, display))
        val inMeters = event.params["meters"] != null
        if (inMeters && event.type == MotivationType.LAST_10_SECONDS) return if (calm) null else Utterance(listOf(fixed(LAST_METERS)))
        if (inMeters && event.type == MotivationType.NEXT_BLOCK_PREVIEW) parts = listOf(say(PREVIEW_METERS), Part.NextName)
        val spmTarget = state.target?.metric == TargetMetric.STROKE_RATE
        if (spmTarget && event.type == MotivationType.WENT_OUT_OF_RANGE_LOW) parts = listOf(say(spmLow[variant.coerceIn(0, spmLow.size - 1)]), Part.DeviationPhrase)
        if (spmTarget && event.type == MotivationType.WENT_OUT_OF_RANGE_HIGH) parts = listOf(say(spmHigh[variant.coerceIn(0, spmHigh.size - 1)]), Part.DeviationPhrase)

        val segs = ArrayList<Seg>()
        for (p in parts) {
            when (p) {
                is Part.Say -> segs.add(fixed(p.text))
                Part.BlockNoName -> segs.addAll(blockNoName(event.blockIndex + 1, (block ?: return null).name, blocks.any { it.shortCues }))
                Part.BlockNameOnly -> segs.add(nameSeg((block ?: return null).name))
                Part.BlockDuration -> {
                    val b = block ?: return null
                    val meters = b.distanceM
                    if (meters != null) segs.add(distance(meters)) else segs.addAll(duration(b.durationSec))
                }
                Part.BlockTarget -> {
                    val b = block ?: return null
                    // a very short block: the line has to be over before the countdown, so the target stays on the screen
                    if (b.distanceM != null || b.durationSec >= TARGET_SAID_FROM_SEC) segs.addAll(targetSegs(spokenTarget(b.target, together), display))
                }
                Part.NextName -> segs.add(nameSeg((blocks.getOrNull(event.params["next_block"] ?: -1) ?: return null).name))
                Part.Count -> segs.add(fixed(countWords[event.params["seconds"]] ?: countWords.getValue(1)))
                Part.DeviationPhrase -> {
                    val ts = state.target ?: return null
                    // the numbers of the screen: a power target read as split is corrected in seconds, a split target read as watts in watts
                    val shown = block?.target?.let { ShownTarget.of(it, display) }?.takeIf { it.converted }
                    val d = deviationOf(ts, shown) ?: return null
                    val metric = when (shown?.unit) { MetricUnit.SEC_PER_500 -> TargetMetric.SPLIT; MetricUnit.WATT -> TargetMetric.POWER; else -> ts.metric }
                    segs.addAll(deviationSegs(deviationUnit(metric, d), d.amount))
                }
            }
        }
        return Utterance(segs)
    }

    /** The variant of a calm block: the plain one, or in a preview one of the two that do not cheer. */
    private fun calmVariant(type: MotivationType, variant: Int): Int = when (type) {
        MotivationType.BLOCK_START -> 0
        MotivationType.NEXT_BLOCK_PREVIEW -> if (variant == 2) 0 else variant
        // "Tien seconden te gaan, bijna klaar!": the other two ask for more
        MotivationType.LAST_10_SECONDS -> 1
        else -> variant
    }

    private val CALM_KINDS = setOf(BlockKind.REST, BlockKind.WARMUP, BlockKind.COOLDOWN)
    private const val TARGET_SAID_FROM_SEC = 12

    /** Start of a block in a fast series: "Rust." or "Aan!"; only the first effort of the series also gets the target. */
    private fun shortStart(blocks: List<Block>, index: Int, together: Boolean, display: PowerDisplay?): List<Seg> {
        val block = blocks[index]
        if (block.kind == BlockKind.REST) return listOf(nameSeg(block.name))
        val previousWork = blocks.subList(0, index).lastOrNull { it.kind != BlockKind.REST }
        return listOf(fixed(GO)) + if (previousWork?.shortCues == true) emptyList() else targetSegs(spokenTarget(block.target, together), display)
    }

    private fun spokenTarget(target: Target?, together: Boolean): Target? = if (together && target !is Target.StrokeRate) null else target

    // ---- ramp test cues (short on purpose: at 30 s steps the voice must not pile up)

    private const val RAMP_STEP = "Stap"
    private const val RAMP_WARNING = "Je zakt onder de stap. Houd vol!"
    private const val RAMP_EASIER = "Rustiger, je zit boven de stap."
    private const val RAMP_ENDED = "Ramp klaar, goed gedaan!"
    private const val RAMP_ABORTED = "De verbinding viel weg. Er is geen uitkomst."
    private const val RAMP_LINK_LOST = "De verbinding viel weg. Je FTP kan hoger zijn."
    private const val RAMP_COOLDOWN = "Roei nu rustig uit."
    private val rampTexts = listOf(RAMP_STEP, RAMP_WARNING, RAMP_EASIER, RAMP_ENDED, RAMP_ABORTED, RAMP_LINK_LOST, RAMP_COOLDOWN)

    /** The line for a ramp test cue ("Stap zeven, honderdvijftig watt."), or null when nothing is said (a step that is skipped by the voice). */
    fun composeRamp(cue: nl.ergobuddy.core.ramp.RampCue): Utterance? = when (cue) {
        is nl.ergobuddy.core.ramp.RampCue.StepStart -> if (!cue.spoken) null else Utterance(listOf(fixed(RAMP_STEP), num(cue.step), num(cue.watts), fixed(POWER_UNIT_END)))
        nl.ergobuddy.core.ramp.RampCue.Warning -> Utterance(listOf(fixed(RAMP_WARNING)))
        nl.ergobuddy.core.ramp.RampCue.Easier -> Utterance(listOf(fixed(RAMP_EASIER)))
        is nl.ergobuddy.core.ramp.RampCue.RampEnded -> Utterance(listOf(fixed(when (cue.reason) { nl.ergobuddy.core.ramp.RampEndReason.NO_DATA -> RAMP_ABORTED; nl.ergobuddy.core.ramp.RampEndReason.LINK_LOST -> RAMP_LINK_LOST; else -> RAMP_ENDED })))
        nl.ergobuddy.core.ramp.RampCue.CooldownStart -> Utterance(listOf(fixed(RAMP_COOLDOWN)))
    }

    /** Block names that are always recorded, in addition to those of the given workouts. */
    val defaultBlockNames = listOf("Warming-up", "Rust", "Cooldown", "Cooling-down", "Interval", "Duur", "Tempo", "Drempel", "Opbouw", "Sprint", "Herstel")

    private val commonExtraNames = DemoWorkouts.pyramid.blocks.map { it.name } + nl.ergobuddy.core.ramp.RampProtocol.warmupBlocks.map { it.name }

    /** Names that also have one clip with the block number ("Blok drie, drempel."). */
    private val combinedNames: Set<String> = (defaultBlockNames + commonExtraNames).toSet()

    /**
     * The other block names of the library, each recorded once (said after a separate "Blok drie,"). The Tabata names ("Tabata 1.1") are left to the
     * device voice as before.
     */
    private val libraryNames: List<String> by lazy {
        WorkoutLibrary.all.filterNot { it.openEnded }.flatMap { t -> t.blocks.map { it.name } }.distinct().filterNot { '.' in it }
    }

    // ---- race

    private val toGoWords = mapOf(
        500 to "vijfhonderd meter", 1000 to "duizend meter", 2000 to "tweeduizend meter", 3000 to "drieduizend meter",
        4000 to "vierduizend meter", 5000 to "vijfduizend meter",
    )

    /** The sentence of a race cue, one clip each. */
    private fun raceText(cue: nl.ergobuddy.core.race.RaceCue): String? = when (cue.kind) {
        nl.ergobuddy.core.race.RaceCue.Kind.RHYTHM -> "Zoek je ritme."
        nl.ergobuddy.core.race.RaceCue.Kind.QUARTER -> "Een kwart zit erop!"
        nl.ergobuddy.core.race.RaceCue.Kind.HALFWAY -> "Halverwege."
        nl.ergobuddy.core.race.RaceCue.Kind.HALFWAY_TO_GO -> toGoWords[cue.metres]?.let { "Halverwege, nog $it." }
        nl.ergobuddy.core.race.RaceCue.Kind.TO_GO -> toGoWords[cue.metres]?.let { "Nog $it." }
        nl.ergobuddy.core.race.RaceCue.Kind.OVERTAKE -> "Je haalt je spook in!"
        nl.ergobuddy.core.race.RaceCue.Kind.FALLBACK -> "Je spook komt terug."
        nl.ergobuddy.core.race.RaceCue.Kind.FINISH -> "Finish! Roei rustig uit."
        nl.ergobuddy.core.race.RaceCue.Kind.RECORD -> "Nieuw persoonlijk record!"
        nl.ergobuddy.core.race.RaceCue.Kind.FIRST_HARD_DONE -> "Eerste harde stuk klaar, rustig aan."
        nl.ergobuddy.core.race.RaceCue.Kind.HUNDRED_EASY -> "Nog honderd meter rustig, dan weer hard."
        nl.ergobuddy.core.race.RaceCue.Kind.HARD_AGAIN -> "Weer hard!"
    }

    /** What the coach says for a race cue, as one clip; null for a cue without a sentence. */
    fun race(cue: nl.ergobuddy.core.race.RaceCue): Utterance? = raceText(cue)?.let { Utterance(listOf(fixed(it))) }

    // ---- the games of 0.7.0

    private fun commandOrderText(word: CommandWord): String = when (word) {
        CommandWord.FASTER -> "Sneller"
        CommandWord.SLOWER -> "Langzamer"
        CommandWord.STRONGER -> "Krachtiger"
        CommandWord.SOFTER -> "Minder krachtig"
        CommandWord.FASTER_AND_STRONGER -> "Sneller en krachtiger"
        CommandWord.FULL_POWER -> "Vol kracht"
        CommandWord.STOP -> "Stop"
        CommandWord.HOLD -> "Houd vast"
    }

    /** The order as said and shown: "Sneller!" or "Commando: sneller!"; "Stop" and "Houd vast" only with commando (without, null). */
    fun commandOrderLine(word: CommandWord, withCommand: Boolean): String? {
        val order = commandOrderText(word)
        return when {
            withCommand -> "Commando: " + order.replaceFirstChar { it.lowercase() } + "!"
            word == CommandWord.STOP || word == CommandWord.HOLD -> null
            else -> "$order!"
        }
    }

    private const val COMMAND_MEASURING = "We meten je normale tempo. Roei rustig door."
    private const val COMMAND_HELD_LEAD = "Je hield het"
    private const val COMMAND_HELD_TAIL = "bevelen vol."
    private const val COMMAND_HELD_ONE = "Je hield het één bevel vol."

    /** What the coach says in Commando; null for an order that does not exist without commando. */
    fun command(cue: CommandCue): Utterance? = when (cue) {
        is CommandCue.Order -> commandOrderLine(cue.word, cue.withCommand)?.let { Utterance(listOf(fixed(it))) }
        CommandCue.Measuring -> Utterance(listOf(fixed(COMMAND_MEASURING)))
        CommandCue.Followed -> Utterance(listOf(fixed("Goed zo!")))
        CommandCue.Ignored -> Utterance(listOf(fixed("Goed gehoord!")))
        CommandCue.Fooled -> Utterance(listOf(fixed("Gefopt!")))
        CommandCue.Out -> Utterance(listOf(fixed("Je bent af!")))
        // "Je hield het" + the number + "bevelen vol."; one order is a whole sentence ("één bevel")
        is CommandCue.Held -> if (cue.orders == 1) Utterance(listOf(fixed(COMMAND_HELD_ONE)))
        else Utterance(listOf(fixed(COMMAND_HELD_LEAD), num(cue.orders), fixed(COMMAND_HELD_TAIL)))
    }

    private fun tugText(cue: TugCue): String = when (cue) {
        TugCue.PULL -> "Trek!"
        TugCue.TEAM_AHEAD -> "Jullie liggen voor!"
        TugCue.TEAM_BEHIND -> "Jullie liggen achter, kom op!"
        TugCue.TEN_SECONDS -> "Nog tien seconden!"
        TugCue.ROUND_WON -> "Ronde gewonnen!"
        TugCue.ROUND_LOST -> "Ronde verloren."
        TugCue.TEAM_WON -> "Jullie hebben gewonnen!"
        TugCue.TEAM_LOST -> "Volgende keer beter!"
        TugCue.SOLO_AHEAD -> "Je ligt voor!"
        TugCue.SOLO_BEHIND -> "Je ligt achter, kom op!"
        TugCue.SOLO_WON -> "Je hebt gewonnen!"
    }

    /** What the coach says in Touwtrekken. */
    fun tug(cue: TugCue): Utterance = Utterance(listOf(fixed(tugText(cue))))

    private fun diveText(cue: DiveCue): String = when (cue) {
        DiveCue.DIVE -> "Duiken maar!"
        DiveCue.TREASURE -> "Schat gevonden!"
        DiveCue.ROCK -> "Au, een rots!"
        DiveCue.HALFWAY -> "Halverwege."
        DiveCue.THIRTY_SECONDS -> "Nog dertig seconden."
        DiveCue.DONE -> "Klaar, mooi gedoken!"
    }

    /** What the coach says in Schatduiken ("Halverwege." and "Nog dertig seconden." are the lines of Race and Bingo). */
    fun dive(cue: DiveCue): Utterance = Utterance(listOf(fixed(diveText(cue))))

    /** The name of a top as it is said after "Je bent op ". */
    private fun peakName(peak: ClimbPeak): String = when (peak) {
        ClimbPeak.VAALSERBERG -> "de Vaalserberg"
        ClimbPeak.SNOWDON -> "Snowdon"
        ClimbPeak.BEN_NEVIS -> "de Ben Nevis"
        ClimbPeak.MONT_VENTOUX -> "de Mont Ventoux"
        ClimbPeak.OLYMPUS -> "de Olympus"
        ClimbPeak.TEIDE -> "de Teide"
        ClimbPeak.MATTERHORN -> "de Matterhorn"
        ClimbPeak.MONT_BLANC -> "de Mont Blanc"
        ClimbPeak.KILIMANJARO -> "de Kilimanjaro"
        ClimbPeak.DENALI -> "de Denali"
        ClimbPeak.EVEREST -> "de Mount Everest"
    }

    private fun climbText(cue: ClimbCue): String = when (cue) {
        ClimbCue.Push -> "Duwen maar!"
        ClimbCue.RollBack -> "De rots rolt terug!"
        is ClimbCue.Top -> "Je bent op ${peakName(cue.peak)}!"
        ClimbCue.OneMinute -> "Nog één minuut."
        ClimbCue.Done -> "Klaar, wat een klim!"
    }

    /** What the coach says in Bergop. */
    fun climb(cue: ClimbCue): Utterance = Utterance(listOf(fixed(climbText(cue))))

    private fun knockoutText(cue: KnockoutCue): String = when (cue) {
        KnockoutCue.BOTTOM -> "Je zit onderaan, iets harder!"
        KnockoutCue.STAY -> "Je blijft erin!"
        KnockoutCue.OUT -> "Je bent af. Roei rustig uit."
        KnockoutCue.FINAL -> "Finale!"
        KnockoutCue.WON -> "Gewonnen!"
    }

    /** What the coach says in the Afvalrace. */
    fun knockout(cue: KnockoutCue): Utterance = Utterance(listOf(fixed(knockoutText(cue))))

    /** Every sentence of the games of 0.7.0: the clips to record. */
    private fun gameTexts070(): List<String> = buildList {
        for (w in CommandWord.entries) for (c in listOf(true, false)) commandOrderLine(w, c)?.let { add(it) }
        add(COMMAND_MEASURING); add("Goed zo!"); add("Goed gehoord!"); add("Gefopt!"); add("Je bent af!")
        add(COMMAND_HELD_ONE); add(COMMAND_HELD_LEAD); add(COMMAND_HELD_TAIL)
        TugCue.entries.forEach { add(tugText(it)) }
        DiveCue.entries.forEach { add(diveText(it)) }
        add(climbText(ClimbCue.Push)); add(climbText(ClimbCue.RollBack)); add(climbText(ClimbCue.OneMinute)); add(climbText(ClimbCue.Done))
        ClimbPeak.entries.forEach { add(climbText(ClimbCue.Top(it))) }
        KnockoutCue.entries.forEach { add(knockoutText(it)) }
    }

    /** Every sentence a race can say: the clips to record. */
    private fun raceTexts(): List<String> {
        val kinds = nl.ergobuddy.core.race.RaceCue.Kind.entries
        val out = LinkedHashSet<String>()
        for (k in kinds) {
            val metres = when (k) {
                nl.ergobuddy.core.race.RaceCue.Kind.TO_GO -> toGoWords.keys
                nl.ergobuddy.core.race.RaceCue.Kind.HALFWAY_TO_GO -> nl.ergobuddy.core.race.RaceCoach.HALFWAY_WITH_DISTANCE
                else -> setOf(0)
            }
            for (m in metres) raceText(nl.ergobuddy.core.race.RaceCue(k, m))?.let { out += it }
        }
        return out.toList()
    }

    // ---- Slingshot and Bingo

    private fun slingshotText(cue: nl.ergobuddy.core.slingshot.SlingshotCue): String = when (cue) {
        nl.ergobuddy.core.slingshot.SlingshotCue.ROUND_START -> "Trek de katapult strak!"
        nl.ergobuddy.core.slingshot.SlingshotCue.TEN_SECONDS -> "Nog tien seconden, alles eruit!"
        nl.ergobuddy.core.slingshot.SlingshotCue.SHOT -> "Los!"
        nl.ergobuddy.core.slingshot.SlingshotCue.REST -> "Rust even uit."
        nl.ergobuddy.core.slingshot.SlingshotCue.LAST_ROUND_NEXT -> "Nog één ronde."
        nl.ergobuddy.core.slingshot.SlingshotCue.DONE -> "Klaar, goed geschoten!"
    }

    private fun bingoText(cue: nl.ergobuddy.core.bingo.BingoCue): String = when (cue) {
        nl.ergobuddy.core.bingo.BingoCue.NEW_DRAW -> "Nieuwe trekking!"
        nl.ergobuddy.core.bingo.BingoCue.BINGO -> "Bingo!"
        nl.ergobuddy.core.bingo.BingoCue.DOUBLE_BINGO -> "Dubbele bingo!"
        nl.ergobuddy.core.bingo.BingoCue.TRIPLE_BINGO -> "Triple bingo!"
        nl.ergobuddy.core.bingo.BingoCue.THIRTY_SECONDS -> "Nog dertig seconden."
        nl.ergobuddy.core.bingo.BingoCue.ROUND_DONE -> "Ronde klaar, volgende trekking straks."
        nl.ergobuddy.core.bingo.BingoCue.DONE -> "Klaar, goed gespeeld!"
    }

    /** What the coach says in Slingshot, as one clip. */
    fun slingshot(cue: nl.ergobuddy.core.slingshot.SlingshotCue): Utterance = Utterance(listOf(fixed(slingshotText(cue))))

    /** What the coach says in Bingo, as one clip. */
    fun bingo(cue: nl.ergobuddy.core.bingo.BingoCue): Utterance = Utterance(listOf(fixed(bingoText(cue))))

    /** Everything that has to be recorded: clip id to the text to speak. Deterministic order. */
    fun requiredClips(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        fun add(s: Seg) { out[s.id!!] = s.text }
        for ((_, variants) in templates) for (v in variants) for (p in v) if (p is Part.Say) add(fixed(p.text))
        listOf(AND, POWER_RANGE, POWER_UNIT_END, HR_RANGE, HR_UNIT_END, SPLIT_RANGE).forEach { add(fixed(it)) }
        countWords.values.forEach { add(fixed(it)) }
        rampTexts.forEach { add(fixed(it)) }
        allDeviationUnits.forEach { add(fixed(it)) }
        for (w in POWER_STEP_RANGE step 5) { add(powerFrom(w)); add(powerTo(w)) }
        for (b in HR_STEP_RANGE step 5) { add(hrFrom(b)); add(hrTo(b)) }
        // singular units only go with 1, plural ones with 2 and up
        for (unit in allDeviationUnits) {
            val singular = unit.startsWith("slag ") || unit.startsWith("seconde ")
            val max = if (unit.endsWith("je tempo.")) MAX_SPM_DEVIATION else MAX_COMBINED_DEVIATION
            for (n in (if (singular) 1..1 else (if (unit.startsWith("watt ")) 1 else 2)..max)) add(deviationSeg(unit, n))
        }
        for (n in 1..MAX_BLOCK_NUMBER) add(blockNo(n))
        for (n in 0..MAX_NUMBER) add(num(n))
        for (m in 1..MAX_MINUTES) add(minutes(m))
        for (s in 1..59) add(seconds(s))
        (spmLow + spmHigh + PREVIEW_METERS + LAST_METERS + GO).forEach { add(fixed(it)) }
        raceTexts().forEach { add(fixed(it)) }
        gameTexts070().forEach { add(fixed(it)) }
        nl.ergobuddy.core.slingshot.SlingshotCue.entries.forEach { add(fixed(slingshotText(it))) }
        nl.ergobuddy.core.bingo.BingoCue.entries.forEach { add(fixed(bingoText(it))) }
        distanceWords.keys.forEach { add(distance(it)) }
        for (spm in SPM_TARGETS) add(spmTarget(spm))
        val names = combinedNames.toList()
        (names + libraryNames).distinct().forEach { add(nameSeg(it)) }
        for (n in 1..MAX_COMBINED_BLOCK) names.forEach { add(blockNoNameSeg(n, it)) }
        return out
    }
}
