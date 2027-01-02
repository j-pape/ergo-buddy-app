package nl.ergobuddy.core.voice

import nl.ergobuddy.core.bingo.BingoCue
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.Deviation
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.workout.TargetMetric

/**
 * The English coach (British). The wording is the owner's approved one: do not rewrite it here. Built like [DutchVoicePack]: the source of the text for the
 * device voice, of the clip ids and of the list of clips to record (tools/voice/phrases.en.json). A split is one clip for the usual times, so that a sentence
 * with a split range has few joins.
 *
 * The pieces of a line are made into whole sentences ([sentences]): a duration, distance or split that ends one gets its full stop and, where there is one,
 * a clip of its own that is recorded as the end of a sentence; what starts one gets its capital.
 */
object EnglishVoicePack : VoicePack() {
    override val language = Language.ENGLISH
    override val clipDirectory = "files/voice/en"
    override val deviceVoiceTag = "en-GB"
    // without a British voice any other English one; "en" is whichever the phone has
    override val deviceVoiceTags = listOf("en-GB", "en-US", "en")

    override fun numberWords(n: Int): String = EnglishNumbers.words(n)

    private fun say(t: String) = Part.Say(t)

    private val blockStartTail = listOf(Part.BlockDuration, Part.BlockTarget)

    override val lines: Map<MotivationType, List<List<Part>>> = mapOf(
        MotivationType.BLOCK_START to listOf(
            listOf(Part.BlockNoName) + blockStartTail,
            listOf(say("Here we go:"), Part.BlockNameOnly) + blockStartTail,
            listOf(Part.BlockNoName) + blockStartTail + say("You've got this!"),
        ),
        MotivationType.HALFWAY to listOf(
            listOf(say("Halfway there. Looking strong!")),
            listOf(say("That's half of it done. Keep it flowing!")),
            listOf(say("Halfway through this block. Great work!")),
            listOf(say("Halfway, and going nicely!")),
        ),
        MotivationType.NEXT_BLOCK_PREVIEW to listOf(
            listOf(say("Thirty seconds to go. Next up:"), Part.NextName),
            listOf(say("Thirty seconds left. After that:"), Part.NextName),
            listOf(say("Stay with it, thirty seconds more. Then:"), Part.NextName),
        ),
        MotivationType.LAST_10_SECONDS to listOf(
            listOf(say("Ten seconds left. Give it everything!")),
            listOf(say("Ten seconds to go, nearly there!")),
            listOf(say("Last ten seconds. Hang in there!")),
        ),
        MotivationType.COUNTDOWN to listOf(listOf(Part.Count)),
        MotivationType.WENT_OUT_OF_RANGE_LOW to listOf(
            listOf(say("Push a little harder, you're"), Part.DeviationPhrase),
            listOf(say("Put some more pressure on, you're"), Part.DeviationPhrase),
            listOf(say("Just a touch more, you're"), Part.DeviationPhrase),
        ),
        MotivationType.WENT_OUT_OF_RANGE_HIGH to listOf(
            listOf(say("Ease off a touch, you're"), Part.DeviationPhrase),
            listOf(say("Back it off a little, you're"), Part.DeviationPhrase),
            listOf(say("Steady now, you're"), Part.DeviationPhrase),
        ),
        MotivationType.BACK_IN_RANGE to listOf(
            listOf(say("Lovely, you're right back in the zone!")),
            listOf(say("That's it, back on track!")),
            listOf(say("Perfect, hold it there!")),
        ),
        MotivationType.WORKOUT_DONE to listOf(
            listOf(say("Workout complete. Well done!")),
            listOf(say("That's it, all done. Brilliant work!")),
            listOf(say("Finished! You should be proud of that.")),
        ),
    )

    override val strokeRateLow = listOf("Bring the rate up a little, you're", "Slightly quicker strokes, you're", "Nudge the rate up, you're")
    override val strokeRateHigh = listOf("Bring the rate down a little, you're", "Take your time, you're", "Let the rate drop a touch, you're")

    override val previewMeters = "Two hundred metres to go. Next up:"
    override val lastMeters = "Last hundred metres, give it everything!"
    override val go = "Go!"

    override val countWords = mapOf(3 to "Three.", 2 to "Two.", 1 to "One.")

    override val defaultBlockNames = listOf("Warm-up", "Rest", "Cool-down", "Interval", "Steady state", "Tempo", "Threshold", "Build", "Sprint", "Recovery")

    // fixed words around the slots
    private const val AND = "and"
    private const val POWER_RANGE = "between"
    private const val POWER_UNIT_END = "watts."
    private const val HR_RANGE = "with your heart rate between"
    private const val HR_UNIT_END = "beats per minute."
    private const val SPLIT_RANGE = "with a split between"
    private const val OH = "oh"

    override val fragments = listOf(AND, POWER_RANGE, POWER_UNIT_END, HR_RANGE, HR_UNIT_END, SPLIT_RANGE, OH)

    /** A name as it goes on after "Block three, ": without its capital, but "FTP test" keeps its letters. */
    private fun inSentence(name: String) = if (name.length > 1 && name[1].isUpperCase()) name else name.replaceFirstChar { it.lowercase() }

    override fun blockNumber(n: Int) = Seg(if (n in 1..VoiceTemplates.MAX_BLOCK_NUMBER) "blok_$n" else null, "Block ${numberWords(n)},")

    override fun blockNumberName(n: Int, spokenName: String) = Seg("bn_${n}_${slug(spokenName)}", "Block ${numberWords(n)}, ${inSentence(spokenName)}.")

    private val distanceWords = mapOf(
        250 to "two hundred and fifty metres", 500 to "five hundred metres", 750 to "seven hundred and fifty metres", 1000 to "one thousand metres",
        2000 to "two thousand metres", 3000 to "three thousand metres", 5000 to "five kilometres", 10000 to "ten kilometres",
    )
    override val recordedDistances = distanceWords.keys.toList()

    override fun distance(meters: Int) = Seg(if (meters in distanceWords) "d_$meters" else null, distanceWords[meters] ?: "$meters metres")

    override fun minutes(m: Int) =
        Seg(if (m in 1..VoiceTemplates.MAX_MINUTES) "m_$m" else null, if (m == 1) "one minute" else "${numberWords(m)} minutes")

    override fun seconds(s: Int) = Seg(if (s in 1..59) "s_$s" else null, if (s == 1) "one second" else "${numberWords(s)} seconds")

    /** The splits with a clip of their own: 1:20 to 2:59, the whole minutes excepted (those are said as "two minutes"). */
    private val RECORDED_SPLITS = (80..179).filter { it % 60 != 0 }

    private fun splitWords(m: Int, s: Int) = "${numberWords(m)} ${if (s < 10) "$OH " else ""}${numberWords(s)}"

    private fun splitClip(sec: Int) = Seg("sl_$sec", splitWords(sec / 60, sec % 60))

    override val splitClips: List<Seg> by lazy { RECORDED_SPLITS.map(::splitClip) }

    /** "two minutes", "one fifty" or "two oh four". */
    override fun splitTime(sec: Int): List<Seg> {
        val m = sec / 60
        val s = sec % 60
        return when {
            s == 0 -> listOf(minutes(m))
            sec in RECORDED_SPLITS -> listOf(splitClip(sec))
            s < 10 -> listOf(numberSeg(m), fixed(OH), numberSeg(s))
            else -> listOf(numberSeg(m), numberSeg(s))
        }
    }

    override fun strokeRate(spm: Int) = Seg(if (spm in VoiceTemplates.SPM_TARGETS) "sp_$spm" else null, "at rate ${numberWords(spm)}.")

    private fun powerFrom(w: Int) = Seg("tp_$w", "$POWER_RANGE ${numberWords(w)}")
    private fun powerTo(w: Int) = Seg("ep_$w", "$AND ${numberWords(w)} $POWER_UNIT_END")
    private fun hrFrom(b: Int) = Seg("th_$b", "$HR_RANGE ${numberWords(b)}")
    private fun hrTo(b: Int) = Seg("eh_$b", "$AND ${numberWords(b)} $HR_UNIT_END")

    override fun powerRange(minW: Int, maxW: Int, combined: Boolean): List<Seg> =
        if (combined) listOf(powerFrom(minW), powerTo(maxW))
        else listOf(fixed(POWER_RANGE), numberSeg(minW), fixed(AND), numberSeg(maxW), fixed(POWER_UNIT_END))

    override fun heartRateRange(minBpm: Int, maxBpm: Int, combined: Boolean): List<Seg> =
        if (combined) listOf(hrFrom(minBpm), hrTo(maxBpm))
        else listOf(fixed(HR_RANGE), numberSeg(minBpm), fixed(AND), numberSeg(maxBpm), fixed(HR_UNIT_END))

    override fun powerRangeClips(v: Int) = listOf(powerFrom(v), powerTo(v))

    override fun heartRateRangeClips(v: Int) = listOf(hrFrom(v), hrTo(v))

    override fun splitRange(first: List<Seg>, second: List<Seg>): List<Seg> = listOf(fixed(SPLIT_RANGE)) + first + fixed(AND) + second

    private const val MAX_COMBINED_DEVIATION = 25
    private const val MAX_SPM_DEVIATION = 10

    private fun deviationUnit(metric: TargetMetric?, d: Deviation): String {
        val one = d.amount == 1
        val below = d.kind == DeviationKind.BELOW
        return when (metric) {
            TargetMetric.POWER -> "${if (one) "watt" else "watts"} ${if (below) "below" else "above"} the zone."
            TargetMetric.HEART_RATE -> "${if (one) "beat" else "beats"} ${if (below) "below" else "above"} the zone."
            TargetMetric.SPLIT -> "${if (one) "second" else "seconds"} too ${if (d.kind == DeviationKind.SLOWER) "slow" else "fast"}."
            TargetMetric.STROKE_RATE -> "${if (one) "stroke" else "strokes"} a minute too ${if (below) "low" else "high"}."
            null -> ""
        }
    }

    override val deviationFragments = listOf(
        "watt below the zone.", "watts below the zone.", "watt above the zone.", "watts above the zone.",
        "beat below the zone.", "beats below the zone.", "beat above the zone.", "beats above the zone.",
        "second too slow.", "seconds too slow.", "second too fast.", "seconds too fast.",
        "stroke a minute too low.", "strokes a minute too low.", "stroke a minute too high.", "strokes a minute too high.",
    )

    private fun deviationSeg(unit: String, amount: Int) = Seg("dv_${slug(unit)}_$amount", "${numberWords(amount)} $unit")

    override fun deviation(metric: TargetMetric?, deviation: Deviation): List<Seg> {
        val unit = deviationUnit(metric, deviation)
        val amount = deviation.amount
        return if (amount in 1..MAX_COMBINED_DEVIATION) listOf(deviationSeg(unit, amount)) else listOf(numberSeg(amount), fixed(unit))
    }

    override fun deviationClips(): List<Seg> = deviationFragments.flatMap { unit ->
        // a singular unit only goes with 1, a plural one with 2 and up
        val singular = unit.substringBefore(' ') in setOf("watt", "beat", "second", "stroke")
        val max = if (" a minute " in unit) MAX_SPM_DEVIATION else MAX_COMBINED_DEVIATION
        (if (singular) 1..1 else 2..max).map { deviationSeg(unit, it) }
    }

    // ---- ramp test

    override val rampStepWord = "Step"
    override val rampWarning = "You're dropping below the step. Hang on!"
    override val rampEasier = "Ease off, you're above the step."
    override val rampEnded = "Ramp complete, well done!"
    override val rampAborted = "The connection dropped. There's no result."
    override val rampLinkLost = "The connection dropped. Your FTP may be higher."
    override val rampCooldown = "Now row easy and cool down."

    /** "Step seven," is one clip for the steps a ramp test gets to. */
    private val RECORDED_STEPS = 1..40

    private fun stepSeg(step: Int) = Seg("rs_$step", "$rampStepWord ${numberWords(step)},")

    override fun rampStep(step: Int, watts: Int): List<Seg> {
        val head = if (step in RECORDED_STEPS) listOf(stepSeg(step)) else listOf(fixed(rampStepWord), numberSeg(step).let { it.copy(text = "${it.text},") })
        return head + numberSeg(watts) + fixed(POWER_UNIT_END)
    }

    // ---- the ends of sentences

    // what has a clip of its own for the end of a sentence; anything else that ends one is said with its ordinary clip
    private val CLOSING_MINUTES = 1..15
    private val CLOSING_SECONDS = (5..55 step 5).toList()
    private val CLOSING_REST_SECONDS = listOf(15, 30, 45) // the "thirty" of "one minute thirty."

    private fun closingId(id: String): String? {
        val kind = id.substringBefore('_')
        val n = id.substringAfter('_').toIntOrNull() ?: return null
        return when {
            kind == "sl" -> "slc_$n"
            kind == "m" && n in CLOSING_MINUTES -> "mc_$n"
            kind == "s" && n in CLOSING_SECONDS -> "sc_$n"
            kind == "n" && n in CLOSING_REST_SECONDS -> "nc_$n"
            kind == "d" -> "dc_$n"
            else -> null
        }
    }

    private fun closed(seg: Seg) = Seg(seg.id?.let { closingId(it) ?: it }, "${seg.text}.")

    override val extraClips: List<Seg> by lazy {
        RECORDED_SPLITS.map { closed(splitClip(it)) } + CLOSING_MINUTES.map { closed(minutes(it)) } + CLOSING_SECONDS.map { closed(seconds(it)) } +
            CLOSING_REST_SECONDS.map { closed(numberSeg(it)) } + recordedDistances.map { closed(distance(it)) } + RECORDED_STEPS.map(::stepSeg)
    }

    private fun Char.endsSentence() = this == '.' || this == '!' || this == '?'

    override fun sentences(segs: List<Seg>): List<Seg> {
        // a piece without punctuation ends its sentence when nothing follows, or what follows starts a new one
        val ended = segs.mapIndexed { i, seg ->
            val last = seg.text.last()
            val next = segs.getOrNull(i + 1)
            if (!last.endsSentence() && last != ':' && last != ',' && (next == null || next.text.first().isUpperCase())) closed(seg) else seg
        }
        return ended.mapIndexed { i, seg ->
            if (i == 0 || ended[i - 1].text.last().endsSentence()) seg.copy(text = seg.text.replaceFirstChar { it.uppercaseChar() }) else seg
        }
    }

    // ---- race

    private val toGoWords = mapOf(
        500 to "Five hundred metres", 1000 to "One thousand metres", 2000 to "Two thousand metres", 3000 to "Three thousand metres",
        4000 to "Four thousand metres", 5000 to "Five thousand metres",
    )
    override val raceDistancesToGo = toGoWords.keys

    override fun raceText(cue: RaceCue): String? = when (cue.kind) {
        RaceCue.Kind.RHYTHM -> "Find your rhythm."
        RaceCue.Kind.QUARTER -> "A quarter done!"
        RaceCue.Kind.HALFWAY -> "Halfway."
        RaceCue.Kind.HALFWAY_TO_GO -> toGoWords[cue.metres]?.let { "Halfway, ${it.lowercase()} to go." }
        RaceCue.Kind.TO_GO -> toGoWords[cue.metres]?.let { "$it to go." }
        RaceCue.Kind.OVERTAKE -> "You're passing your ghost!"
        RaceCue.Kind.FALLBACK -> "Your ghost is coming back at you."
        RaceCue.Kind.FINISH -> "Finished! Row easy and recover."
        RaceCue.Kind.RECORD -> "New personal best!"
        RaceCue.Kind.FIRST_HARD_DONE -> "First hard piece done, take it easy."
        RaceCue.Kind.HUNDRED_EASY -> "One hundred metres easy, then hard again."
        RaceCue.Kind.HARD_AGAIN -> "Hard again!"
    }

    // ---- the games

    private fun commandOrderText(word: CommandWord): String = when (word) {
        CommandWord.FASTER -> "Quicker"
        CommandWord.SLOWER -> "Slower"
        CommandWord.STRONGER -> "Harder"
        CommandWord.SOFTER -> "Lighter"
        CommandWord.FASTER_AND_STRONGER -> "Quicker and harder"
        CommandWord.FULL_POWER -> "Full power"
        CommandWord.STOP -> "Stop"
        CommandWord.HOLD -> "Hold it there"
    }

    override fun commandOrder(word: CommandWord, withCommand: Boolean): String {
        val order = commandOrderText(word)
        return if (withCommand) "Command: " + order.replaceFirstChar { it.lowercase() } + "!" else "$order!"
    }

    override val commandMeasuring = "We're measuring your normal pace. Just keep rowing."
    override val commandFollowed = "Nicely done!"
    override val commandIgnored = "Good listening!"
    override val commandFooled = "Gotcha!"
    override val commandOut = "You're out!"

    private const val COMMAND_HELD_LEAD = "You lasted"
    private const val COMMAND_HELD_TAIL = "orders."
    private const val COMMAND_HELD_ONE = "You lasted one order."

    override fun commandHeld(orders: Int): List<Seg> =
        if (orders == 1) listOf(fixed(COMMAND_HELD_ONE)) else listOf(fixed(COMMAND_HELD_LEAD), numberSeg(orders), fixed(COMMAND_HELD_TAIL))

    override val commandHeldFragments = listOf(COMMAND_HELD_ONE, COMMAND_HELD_LEAD, COMMAND_HELD_TAIL)

    override fun tugText(cue: TugCue): String = when (cue) {
        TugCue.PULL -> "Pull!"
        TugCue.TEAM_AHEAD -> "Your team's ahead!"
        TugCue.TEAM_BEHIND -> "Your team's behind, come on!"
        TugCue.TEN_SECONDS -> "Ten seconds to go!"
        TugCue.ROUND_WON -> "Round won!"
        TugCue.ROUND_LOST -> "Round lost."
        TugCue.TEAM_WON -> "Your team wins!"
        TugCue.TEAM_LOST -> "Better luck next time!"
        TugCue.SOLO_AHEAD -> "You're ahead!"
        TugCue.SOLO_BEHIND -> "You're behind, come on!"
        TugCue.SOLO_WON -> "You've won!"
    }

    override fun diveText(cue: DiveCue): String = when (cue) {
        DiveCue.DIVE -> "Dive, dive, dive!"
        DiveCue.TREASURE -> "Treasure found!"
        DiveCue.ROCK -> "Ouch, a rock!"
        DiveCue.HALFWAY -> "Halfway."
        DiveCue.THIRTY_SECONDS -> "Thirty seconds to go."
        DiveCue.DONE -> "All done, lovely diving!"
    }

    /** The name of a top as it is said after "You've reached ". */
    private fun peakName(peak: ClimbPeak): String = when (peak) {
        ClimbPeak.VAALSERBERG -> "Roseberry Topping"
        ClimbPeak.SNOWDON -> "Snowdon"
        ClimbPeak.BEN_NEVIS -> "Ben Nevis"
        ClimbPeak.MONT_VENTOUX -> "Mont Ventoux"
        ClimbPeak.OLYMPUS -> "Mount Olympus"
        ClimbPeak.TEIDE -> "Mount Teide"
        ClimbPeak.MATTERHORN -> "the Matterhorn"
        ClimbPeak.MONT_BLANC -> "Mont Blanc"
        ClimbPeak.KILIMANJARO -> "Kilimanjaro"
        ClimbPeak.DENALI -> "Denali"
        ClimbPeak.EVEREST -> "Mount Everest"
    }

    override fun climbText(cue: ClimbCue): String = when (cue) {
        ClimbCue.Push -> "Get pushing!"
        ClimbCue.RollBack -> "The boulder's rolling back!"
        is ClimbCue.Top -> "You've reached ${peakName(cue.peak)}!"
        ClimbCue.OneMinute -> "One minute to go."
        ClimbCue.Done -> "Done, what a climb!"
    }

    override fun knockoutText(cue: KnockoutCue): String = when (cue) {
        KnockoutCue.BOTTOM -> "You're in last place, push harder!"
        KnockoutCue.STAY -> "You're still in!"
        KnockoutCue.OUT -> "You're out. Row easy and recover."
        KnockoutCue.FINAL -> "Final!"
        KnockoutCue.WON -> "You win!"
    }

    override fun slingshotText(cue: SlingshotCue): String = when (cue) {
        SlingshotCue.ROUND_START -> "Pull that slingshot tight!"
        SlingshotCue.TEN_SECONDS -> "Ten seconds left, all you've got!"
        SlingshotCue.SHOT -> "Release!"
        SlingshotCue.REST -> "Take a breather."
        SlingshotCue.LAST_ROUND_NEXT -> "One more round."
        SlingshotCue.DONE -> "All done, great shooting!"
    }

    override fun bingoText(cue: BingoCue): String = when (cue) {
        BingoCue.NEW_DRAW -> "New draw!"
        BingoCue.BINGO -> "Bingo!"
        BingoCue.DOUBLE_BINGO -> "Double bingo!"
        BingoCue.TRIPLE_BINGO -> "Triple bingo!"
        BingoCue.THIRTY_SECONDS -> "Thirty seconds to go."
        BingoCue.ROUND_DONE -> "Round over, next draw coming up."
        BingoCue.DONE -> "All done, well played!"
    }
}
