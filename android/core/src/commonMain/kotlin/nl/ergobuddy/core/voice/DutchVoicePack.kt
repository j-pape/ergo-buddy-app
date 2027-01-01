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
 * The Dutch coach. The source of the Dutch text for the device voice, of the clip ids of the recorded voice and of the list of clips to record
 * (tools/voice/phrases.nl.json). Fragments are long where the text is fixed and cut at natural boundaries around the slots, so the joined clips sound
 * like one sentence. Changing a text changes a clip id or what has to be recorded.
 */
object DutchVoicePack : VoicePack() {
    override val language = Language.DUTCH
    override val clipDirectory = "files/voice/nl"
    override val deviceVoiceTag = "nl-NL"

    override fun numberWords(n: Int): String = DutchNumbers.words(n)

    private fun say(t: String) = Part.Say(t)

    private val blockStartTail = listOf(Part.BlockDuration, Part.BlockTarget)

    override val lines: Map<MotivationType, List<List<Part>>> = mapOf(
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
    override val strokeRateLow = listOf("Iets vaker halen, je zit", "Iets vlugger, je zit", "Kom iets omhoog, je zit")
    override val strokeRateHigh = listOf("Iets rustiger halen, je zit", "Neem de tijd, je zit", "Kom iets omlaag, je zit")

    // distance blocks and fast interval series
    override val previewMeters = "Nog tweehonderd meter, straks"
    override val lastMeters = "Nog honderd meter, geef alles!"
    override val go = "Aan!"

    override val countWords = mapOf(3 to "Drie.", 2 to "Twee.", 1 to "Eén.")

    override val defaultBlockNames = listOf("Warming-up", "Rust", "Cooldown", "Cooling-down", "Interval", "Duur", "Tempo", "Drempel", "Opbouw", "Sprint", "Herstel")

    // fixed words around the slots
    private const val AND = "en"
    private const val POWER_RANGE = "tussen"
    private const val POWER_UNIT_END = "watt."
    private const val HR_RANGE = "met je hartslag tussen"
    private const val HR_UNIT_END = "slagen per minuut."
    private const val SPLIT_RANGE = "met een split tussen"

    override val fragments = listOf(AND, POWER_RANGE, POWER_UNIT_END, HR_RANGE, HR_UNIT_END, SPLIT_RANGE)

    override fun blockNumber(n: Int) = Seg(if (n in 1..VoiceTemplates.MAX_BLOCK_NUMBER) "blok_$n" else null, "Blok ${numberWords(n)},")

    override fun blockNumberName(n: Int, spokenName: String) = Seg("bn_${n}_${slug(spokenName)}", "Blok ${numberWords(n)}, $spokenName.")

    private val distanceWords = mapOf(
        250 to "tweehonderdvijftig meter", 500 to "vijfhonderd meter", 750 to "zevenhonderdvijftig meter", 1000 to "duizend meter",
        2000 to "tweeduizend meter", 3000 to "drieduizend meter", 5000 to "vijf kilometer", 10000 to "tien kilometer",
    )
    override val recordedDistances = distanceWords.keys.toList()

    override fun distance(meters: Int) = Seg(if (meters in distanceWords) "d_$meters" else null, distanceWords[meters] ?: "$meters meter")

    override fun minutes(m: Int) =
        Seg(if (m in 1..VoiceTemplates.MAX_MINUTES) "m_$m" else null, if (m == 1) "één minuut" else "${numberWords(m)} minuten")

    override fun seconds(s: Int) = Seg(if (s in 1..59) "s_$s" else null, if (s == 1) "één seconde" else "${numberWords(s)} seconden")

    /** "twee minuten", "één vijftig" or "twee nul vier". */
    override fun splitTime(sec: Int): List<Seg> {
        val m = sec / 60
        val s = sec % 60
        return when {
            s == 0 -> listOf(minutes(m))
            s < 10 -> listOf(numberSeg(m), numberSeg(0), numberSeg(s))
            else -> listOf(numberSeg(m), numberSeg(s))
        }
    }

    override fun strokeRate(spm: Int) = Seg(if (spm in VoiceTemplates.SPM_TARGETS) "sp_$spm" else null, "op tempo ${numberWords(spm)}.")

    // longer fragments for the common cases: fewer joins, so the sentence flows like one
    private fun powerFrom(w: Int) = Seg("tp_$w", "$POWER_RANGE ${numberWords(w)}")
    private fun powerTo(w: Int) = Seg("ep_$w", "$AND ${numberWords(w)} watt.")
    private fun hrFrom(b: Int) = Seg("th_$b", "$HR_RANGE ${numberWords(b)}")
    private fun hrTo(b: Int) = Seg("eh_$b", "$AND ${numberWords(b)} slagen per minuut.")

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

    override val deviationFragments = listOf(
        "watt onder de zone.", "watt boven de zone.",
        "slag onder de zone.", "slagen onder de zone.", "slag boven de zone.", "slagen boven de zone.",
        "seconde te langzaam.", "seconden te langzaam.", "seconde te snel.", "seconden te snel.",
        "slag onder je tempo.", "slagen onder je tempo.", "slag boven je tempo.", "slagen boven je tempo.",
    )

    private fun deviationSeg(unit: String, amount: Int) = Seg("dv_${slug(unit)}_$amount", "${numberWords(amount)} $unit")

    /** "zes watt onder de zone." as one clip for small amounts, otherwise number and unit as two clips. */
    override fun deviation(metric: TargetMetric?, deviation: Deviation): List<Seg> {
        val unit = deviationUnit(metric, deviation)
        val amount = deviation.amount
        return if (amount in 1..MAX_COMBINED_DEVIATION) listOf(deviationSeg(unit, amount)) else listOf(numberSeg(amount), fixed(unit))
    }

    override fun deviationClips(): List<Seg> = deviationFragments.flatMap { unit ->
        // singular units only go with 1, plural ones with 2 and up
        val singular = unit.startsWith("slag ") || unit.startsWith("seconde ")
        val max = if (unit.endsWith("je tempo.")) MAX_SPM_DEVIATION else MAX_COMBINED_DEVIATION
        (if (singular) 1..1 else (if (unit.startsWith("watt ")) 1 else 2)..max).map { deviationSeg(unit, it) }
    }

    // ---- ramp test cues (short on purpose: at 30 s steps the voice must not pile up)

    override val rampStepWord = "Stap"
    override val rampWarning = "Je zakt onder de stap. Houd vol!"
    override val rampEasier = "Rustiger, je zit boven de stap."
    override val rampEnded = "Ramp klaar, goed gedaan!"
    override val rampAborted = "De verbinding viel weg. Er is geen uitkomst."
    override val rampLinkLost = "De verbinding viel weg. Je FTP kan hoger zijn."
    override val rampCooldown = "Roei nu rustig uit."

    override fun rampStep(step: Int, watts: Int) = listOf(fixed(rampStepWord), numberSeg(step), numberSeg(watts), fixed(POWER_UNIT_END))

    // ---- race

    private val toGoWords = mapOf(
        500 to "vijfhonderd meter", 1000 to "duizend meter", 2000 to "tweeduizend meter", 3000 to "drieduizend meter",
        4000 to "vierduizend meter", 5000 to "vijfduizend meter",
    )
    override val raceDistancesToGo = toGoWords.keys

    override fun raceText(cue: RaceCue): String? = when (cue.kind) {
        RaceCue.Kind.RHYTHM -> "Zoek je ritme."
        RaceCue.Kind.QUARTER -> "Een kwart zit erop!"
        RaceCue.Kind.HALFWAY -> "Halverwege."
        RaceCue.Kind.HALFWAY_TO_GO -> toGoWords[cue.metres]?.let { "Halverwege, nog $it." }
        RaceCue.Kind.TO_GO -> toGoWords[cue.metres]?.let { "Nog $it." }
        RaceCue.Kind.OVERTAKE -> "Je haalt je spook in!"
        RaceCue.Kind.FALLBACK -> "Je spook komt terug."
        RaceCue.Kind.FINISH -> "Finish! Roei rustig uit."
        RaceCue.Kind.RECORD -> "Nieuw persoonlijk record!"
        RaceCue.Kind.FIRST_HARD_DONE -> "Eerste harde stuk klaar, rustig aan."
        RaceCue.Kind.HUNDRED_EASY -> "Nog honderd meter rustig, dan weer hard."
        RaceCue.Kind.HARD_AGAIN -> "Weer hard!"
    }

    // ---- the games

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

    override fun commandOrder(word: CommandWord, withCommand: Boolean): String {
        val order = commandOrderText(word)
        return if (withCommand) "Commando: " + order.replaceFirstChar { it.lowercase() } + "!" else "$order!"
    }

    override val commandMeasuring = "We meten je normale tempo. Roei rustig door."
    override val commandFollowed = "Goed zo!"
    override val commandIgnored = "Goed gehoord!"
    override val commandFooled = "Gefopt!"
    override val commandOut = "Je bent af!"

    private const val COMMAND_HELD_LEAD = "Je hield het"
    private const val COMMAND_HELD_TAIL = "bevelen vol."
    private const val COMMAND_HELD_ONE = "Je hield het één bevel vol."

    // "Je hield het" + the number + "bevelen vol."; one order is a whole sentence ("één bevel")
    override fun commandHeld(orders: Int): List<Seg> =
        if (orders == 1) listOf(fixed(COMMAND_HELD_ONE)) else listOf(fixed(COMMAND_HELD_LEAD), numberSeg(orders), fixed(COMMAND_HELD_TAIL))

    override val commandHeldFragments = listOf(COMMAND_HELD_ONE, COMMAND_HELD_LEAD, COMMAND_HELD_TAIL)

    override fun tugText(cue: TugCue): String = when (cue) {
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

    override fun diveText(cue: DiveCue): String = when (cue) {
        DiveCue.DIVE -> "Duiken maar!"
        DiveCue.TREASURE -> "Schat gevonden!"
        DiveCue.ROCK -> "Au, een rots!"
        DiveCue.HALFWAY -> "Halverwege."
        DiveCue.THIRTY_SECONDS -> "Nog dertig seconden."
        DiveCue.DONE -> "Klaar, mooi gedoken!"
    }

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

    override fun climbText(cue: ClimbCue): String = when (cue) {
        ClimbCue.Push -> "Duwen maar!"
        ClimbCue.RollBack -> "De rots rolt terug!"
        is ClimbCue.Top -> "Je bent op ${peakName(cue.peak)}!"
        ClimbCue.OneMinute -> "Nog één minuut."
        ClimbCue.Done -> "Klaar, wat een klim!"
    }

    override fun knockoutText(cue: KnockoutCue): String = when (cue) {
        KnockoutCue.BOTTOM -> "Je zit onderaan, iets harder!"
        KnockoutCue.STAY -> "Je blijft erin!"
        KnockoutCue.OUT -> "Je bent af. Roei rustig uit."
        KnockoutCue.FINAL -> "Finale!"
        KnockoutCue.WON -> "Gewonnen!"
    }

    override fun slingshotText(cue: SlingshotCue): String = when (cue) {
        SlingshotCue.ROUND_START -> "Trek de katapult strak!"
        SlingshotCue.TEN_SECONDS -> "Nog tien seconden, alles eruit!"
        SlingshotCue.SHOT -> "Los!"
        SlingshotCue.REST -> "Rust even uit."
        SlingshotCue.LAST_ROUND_NEXT -> "Nog één ronde."
        SlingshotCue.DONE -> "Klaar, goed geschoten!"
    }

    override fun bingoText(cue: BingoCue): String = when (cue) {
        BingoCue.NEW_DRAW -> "Nieuwe trekking!"
        BingoCue.BINGO -> "Bingo!"
        BingoCue.DOUBLE_BINGO -> "Dubbele bingo!"
        BingoCue.TRIPLE_BINGO -> "Triple bingo!"
        BingoCue.THIRTY_SECONDS -> "Nog dertig seconden."
        BingoCue.ROUND_DONE -> "Ronde klaar, volgende trekking straks."
        BingoCue.DONE -> "Klaar, goed gespeeld!"
    }
}
