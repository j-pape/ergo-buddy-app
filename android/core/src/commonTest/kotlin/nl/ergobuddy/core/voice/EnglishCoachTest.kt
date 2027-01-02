package nl.ergobuddy.core.voice

import nl.ergobuddy.core.bingo.BingoCue
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.Deviation
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.ramp.RampCue
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnglishCoachTest {
    private val english = VoiceTemplates.of(Language.ENGLISH)
    private val dutch = VoiceTemplates.of(Language.DUTCH)
    private val clips = english.requiredClips()
    private val dutchClips = dutch.requiredClips()

    private fun stateOf(blocks: List<Block>) = WorkoutEngine(Workout("", blocks)).start(0)

    private fun say(
        type: MotivationType, variant: Int, blocks: List<Block>, index: Int = 0, workoutId: String? = null, templates: VoiceTemplates = english,
        params: Map<String, Int> = emptyMap(), display: PowerDisplay? = null,
    ): Utterance? = templates.compose(
        MotivationEvent(type, "${type.name.lowercase()}_$variant", MotivationPriority.NORMAL, index, params), stateOf(blocks), blocks, display = display, workoutId = workoutId,
    )

    private fun block(name: String, seconds: Int, target: Target? = null, kind: BlockKind = BlockKind.INTERVAL) = Block(name, kind, BlockDuration.Time(seconds), target)

    /** Every sentence of the events for every block of the library, in both languages next to each other. */
    private fun libraryLines(): List<Pair<Utterance?, Utterance?>> = buildList {
        val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones(190))
        for (t in WorkoutLibrary.all) {
            val blocks = t.resolve(context).blocks
            for (i in blocks.indices) for (type in MotivationType.entries) for (v in 0..3) {
                val params = mapOf("next_block" to i + 1, "seconds" to 3)
                for (display in listOf(null, PowerDisplay.SPLIT)) {
                    add(say(type, v, blocks, i, t.id, english, params, display) to say(type, v, blocks, i, t.id, dutch, params, display))
                }
            }
        }
    }

    @Test
    fun everyEventAndVariantHasAnEnglishLine() {
        val dutchLines = VoicePack.of(Language.DUTCH).lines
        val englishLines = VoicePack.of(Language.ENGLISH).lines
        assertEquals(dutchLines.keys, englishLines.keys)
        for ((type, variants) in dutchLines) assertEquals(variants.size, englishLines.getValue(type).size, "$type")
        assertEquals(VoicePack.of(Language.DUTCH).strokeRateLow.size, VoicePack.of(Language.ENGLISH).strokeRateLow.size)
        assertEquals(VoicePack.of(Language.DUTCH).strokeRateHigh.size, VoicePack.of(Language.ENGLISH).strokeRateHigh.size)
        for ((en, nl) in libraryLines()) assertEquals(nl == null, en == null, "${nl?.text} / ${en?.text}")
    }

    @Test
    fun whatIsRecordedInDutchIsRecordedInEnglish() {
        val library = ClipLibrary { it in clips }
        val dutchLibrary = ClipLibrary { it in dutchClips }
        for ((en, nl) in libraryLines()) {
            if (en == null || nl == null || nl.clipsIn(dutchLibrary) == null) continue
            assertNotNull(en.clipsIn(library), "not recorded: ${en.text} ${en.segs}")
        }
        // one text per clip id
        // (a capital at the start of a sentence, and the full stop where a piece without a clip for the end of one ends it, change nothing to the recording)
        for ((en, _) in libraryLines()) for (seg in en?.segs.orEmpty()) seg.id?.let { id -> clips[id]?.let { assertEquals(it.lowercase().trimEnd('.'), seg.text.lowercase().trimEnd('.'), id) } }
        assertTrue(clips.keys.all { Regex("[a-z0-9_]+").matches(it) })
        assertEquals(clips.size, clips.values.toSet().size, clips.entries.groupBy { it.value }.filter { it.value.size > 1 }.toString())
        assertTrue(clips.size in 1400..1700, "clips ${clips.size}")
    }

    @Test
    fun everyCueOfTheGamesHasAnEnglishLine() {
        for (kind in RaceCue.Kind.entries) for (metres in listOf(0, 500, 1000, 2000, 3000, 4000, 5000)) {
            val cue = RaceCue(kind, metres)
            assertEquals(dutch.race(cue) == null, english.race(cue) == null, "$cue")
        }
        val cues = TugCue.entries.map { english.tug(it) } + DiveCue.entries.map { english.dive(it) } + KnockoutCue.entries.map { english.knockout(it) } +
            SlingshotCue.entries.map { english.slingshot(it) } + BingoCue.entries.map { english.bingo(it) } +
            (listOf(ClimbCue.Push, ClimbCue.RollBack, ClimbCue.OneMinute, ClimbCue.Done) + ClimbPeak.entries.map { ClimbCue.Top(it) }).map { english.climb(it) } +
            CommandWord.entries.flatMap { w -> listOf(true, false).mapNotNull { english.command(CommandCue.Order(w, it)) } } +
            listOf(CommandCue.Measuring, CommandCue.Followed, CommandCue.Ignored, CommandCue.Fooled, CommandCue.Out, CommandCue.Held(1), CommandCue.Held(12)).map { english.command(it)!! } +
            listOf(RampCue.Warning, RampCue.Easier, RampCue.CooldownStart, RampCue.RampEnded(RampEndReason.NO_DATA), RampCue.RampEnded(RampEndReason.LINK_LOST)).map { english.composeRamp(it)!! } +
            (1..3).map { english.countdown(it) }
        for (u in cues) assertNotNull(u.clipsIn(ClipLibrary { it in clips }), u.text)
    }

    /** The order on the screen and the order that is said are the same text. */
    @Test
    fun commandoShowsWhatItSays() {
        for (word in CommandWord.entries) for (with in listOf(true, false)) {
            assertEquals(english.commandOrderLine(word, with), english.command(CommandCue.Order(word, with))?.text)
        }
        assertEquals("Command: quicker and harder!", english.commandOrderLine(CommandWord.FASTER_AND_STRONGER, true))
        assertEquals("Lighter!", english.commandOrderLine(CommandWord.SOFTER, false))
        assertNull(english.commandOrderLine(CommandWord.STOP, false))
    }

    @Test
    fun restWarmUpAndCoolDownDoNotCheer() {
        val cheering = listOf("You've got this!", "Here we go", "Stay with it", "Give it everything", "Hang in there")
        for (kind in listOf(BlockKind.REST, BlockKind.WARMUP, BlockKind.COOLDOWN)) {
            val blocks = listOf(block("Rust", 120, kind = kind), block("Drempel", 240))
            for (type in listOf(MotivationType.BLOCK_START, MotivationType.LAST_10_SECONDS, MotivationType.NEXT_BLOCK_PREVIEW)) for (v in 0..2) {
                val params = if (type == MotivationType.NEXT_BLOCK_PREVIEW) mapOf("next_block" to 1) else emptyMap()
                val text = say(type, v, blocks, params = params)?.text ?: continue
                assertTrue(cheering.none { it in text }, "$kind $type $v: $text")
            }
        }
        val warmUp = listOf(block("Warming-up", 300, kind = BlockKind.WARMUP))
        assertEquals("Ten seconds to go, nearly there!", say(MotivationType.LAST_10_SECONDS, 0, warmUp)?.text)
    }

    @Test
    fun britishNumbers() {
        assertEquals("zero", EnglishNumbers.words(0))
        assertEquals("one", EnglishNumbers.words(1))
        assertEquals("thirteen", EnglishNumbers.words(13))
        assertEquals("twenty", EnglishNumbers.words(20))
        assertEquals("twenty-four", EnglishNumbers.words(24))
        assertEquals("one hundred", EnglishNumbers.words(100))
        assertEquals("one hundred and one", EnglishNumbers.words(101))
        assertEquals("one hundred and ten", EnglishNumbers.words(110))
        assertEquals("two hundred and thirty", EnglishNumbers.words(230))
        assertEquals("three hundred and twenty-one", EnglishNumbers.words(321))
        assertEquals("four hundred", EnglishNumbers.words(400))
        assertEquals("1000", EnglishNumbers.words(1000))
        val all = (0..400).map(EnglishNumbers::words)
        assertEquals(401, all.toSet().size)
        assertTrue(all.all { w -> Regex("[a-z -]+").matches(w) })
        assertTrue((101..399).filter { it % 100 != 0 }.all { " hundred and " in EnglishNumbers.words(it) })
        assertTrue((0..400).all { "n_$it" in clips })
    }

    @Test
    fun splitsAreOneClipWithOhForTheNought() {
        val pack = VoicePack.of(Language.ENGLISH)
        assertEquals(listOf(Seg("sl_110", "one fifty")), pack.splitTime(110))
        assertEquals(listOf(Seg("sl_124", "two oh four")), pack.splitTime(124))
        assertEquals("two minutes", pack.splitTime(120).single().text)
        assertEquals(listOf("three", "oh", "five"), pack.splitTime(185).map { it.text })
        assertTrue((80..179).filter { it % 60 != 0 }.all { "sl_$it" in clips })
    }

    @Test
    fun oneWattAndTwelveWatts() {
        val pack = VoicePack.of(Language.ENGLISH)
        fun text(metric: TargetMetric, kind: DeviationKind, amount: Int) = pack.deviation(metric, Deviation(kind, amount)).joinToString(" ") { it.text }
        assertEquals("one watt below the zone.", text(TargetMetric.POWER, DeviationKind.BELOW, 1))
        assertEquals("twelve watts above the zone.", text(TargetMetric.POWER, DeviationKind.ABOVE, 12))
        assertEquals("one second too slow.", text(TargetMetric.SPLIT, DeviationKind.SLOWER, 1))
        assertEquals("two strokes a minute too low.", text(TargetMetric.STROKE_RATE, DeviationKind.BELOW, 2))
        assertEquals("one beat above the zone.", text(TargetMetric.HEART_RATE, DeviationKind.ABOVE, 1))
        for (metric in listOf(TargetMetric.POWER, TargetMetric.HEART_RATE, TargetMetric.SPLIT, TargetMetric.STROKE_RATE)) for (kind in DeviationKind.entries) {
            for (amount in 1..if (metric == TargetMetric.STROKE_RATE) 10 else 25) {
                val segs = pack.deviation(metric, Deviation(kind, amount))
                assertTrue(segs.all { it.id in clips }, "$metric $kind $amount: $segs")
            }
        }
    }

    /** The sentences that the owner listens to before the recording (docs/engelse-proefzinnen.md). */
    @Test
    fun theTrialSentences() {
        val id = WorkoutLibrary.drempel3x8.id
        val rest = block("Rust", 60, kind = BlockKind.REST)
        fun three(third: Block) = listOf(rest, rest, third)
        assertEquals(
            "Block three, threshold. Four minutes between two hundred and ten and two hundred and thirty watts. You've got this!",
            say(MotivationType.BLOCK_START, 2, three(block("Drempel", 240, Target.Power(210, 230))), 2, id)?.text,
        )
        assertEquals(
            "Here we go: Steady state. Twenty minutes with your heart rate between one hundred and thirty and one hundred and forty beats per minute.",
            say(MotivationType.BLOCK_START, 1, listOf(block("Duur", 1200, Target.HeartRate(130, 140))), 0, id)?.text,
        )
        assertEquals(
            "Block two, tempo. Six minutes with a split between one fifty and two oh four.",
            say(MotivationType.BLOCK_START, 0, listOf(rest, block("Tempo", 360, Target.Split(110, 124))), 1, id)?.text,
        )
        val twelfth = List(11) { rest } + Block("Versnelling 1", BlockKind.INTERVAL, BlockDuration.Time(30), Target.StrokeRate(28, 28))
        assertEquals("Block twelve, Pick-up one. Thirty seconds at rate twenty-eight.", say(MotivationType.BLOCK_START, 0, twelfth, 11, id)?.text)
        val next = listOf(block("Drempel", 240), rest)
        assertEquals("Halfway there. Looking strong!", say(MotivationType.HALFWAY, 0, next)?.text)
        assertEquals("Thirty seconds to go. Next up: Rest.", say(MotivationType.NEXT_BLOCK_PREVIEW, 0, next, workoutId = id, params = mapOf("next_block" to 1))?.text)
        assertEquals(
            "Stay with it, thirty seconds more. Then: Light paddle.",
            say(MotivationType.NEXT_BLOCK_PREVIEW, 2, listOf(block("Drempel", 240), block("Los", 60)), workoutId = WorkoutLibrary.losroeien15.id, params = mapOf("next_block" to 1))?.text,
        )
        assertEquals("Ten seconds left. Give it everything!", say(MotivationType.LAST_10_SECONDS, 0, next)?.text)
        assertEquals(listOf("Three.", "Two.", "One."), listOf(3, 2, 1).map { english.countdown(it).text })
        assertEquals("You're dropping below the step. Hang on!", english.composeRamp(RampCue.Warning)?.text)
        assertEquals("Lovely, you're right back in the zone!", say(MotivationType.BACK_IN_RANGE, 0, next)?.text)
        assertEquals("Step seven, one hundred and fifty watts.", english.composeRamp(RampCue.StepStart(7, 150, true))?.text)
        assertEquals("The connection dropped. Your FTP may be higher.", english.composeRamp(RampCue.RampEnded(RampEndReason.LINK_LOST))?.text)
        assertEquals("Gotcha!", english.command(CommandCue.Fooled)?.text)
        assertEquals(
            listOf("You've reached Roseberry Topping!", "You've reached Mont Ventoux!", "You've reached Mont Blanc!", "You've reached Mount Teide!", "You've reached Denali!"),
            listOf(ClimbPeak.VAALSERBERG, ClimbPeak.MONT_VENTOUX, ClimbPeak.MONT_BLANC, ClimbPeak.TEIDE, ClimbPeak.DENALI).map { english.climb(ClimbCue.Top(it)).text },
        )
        assertEquals("You lasted twenty-one orders.", english.command(CommandCue.Held(21))?.text)
        assertEquals("That's it, all done. Brilliant work!", say(MotivationType.WORKOUT_DONE, 1, next)?.text)
    }

    /** Every line the coach can say in a workout or ramp test: each sentence ends with its mark and the next one starts with a capital. */
    @Test
    fun everyPieceEndsAsASentence() {
        val lines = libraryLines().mapNotNull { it.first } + (1..60).mapNotNull { english.composeRamp(RampCue.StepStart(it, 100 + 5 * it, true)) }
        assertTrue(lines.size > 1000)
        for (u in lines) {
            val text = u.text
            assertNull(Regex("""[.!?] \p{Ll}""").find(text), text)
            assertNull(Regex("""[^.!?] You've got this!""").find(text), text)
            assertTrue(text.last() in ".!?", text)
        }
    }

    @Test
    fun theEndOfASentenceHasItsOwnClip() {
        val id = WorkoutLibrary.drempel3x8.id
        val rest = block("Rust", 60, kind = BlockKind.REST)
        val split = say(MotivationType.BLOCK_START, 2, listOf(rest, rest, block("Drempel", 480, Target.Split(113, 117))), 2, id)!!
        assertEquals("Block three, threshold. Eight minutes with a split between one fifty-three and one fifty-seven. You've got this!", split.text)
        assertEquals(listOf("sl_113", "t_and", "slc_117"), split.segs.map { it.id }.filter { it!!.startsWith("sl") || it == "t_and" })
        val three = say(MotivationType.BLOCK_START, 0, listOf(rest, rest, block("Rust", 180, kind = BlockKind.REST)), 2, id)!!
        assertEquals("Block three, rest. Three minutes.", three.text)
        assertEquals("mc_3", three.segs.last().id)
        val half = say(MotivationType.BLOCK_START, 0, listOf(block("Rust", 90, kind = BlockKind.REST)), 0, id)!!
        assertEquals("Block one, rest. One minute thirty.", half.text)
        assertEquals("rs_7", english.composeRamp(RampCue.StepStart(7, 150, true))!!.segs.first().id)
        assertEquals("Step forty-one, four hundred watts.", english.composeRamp(RampCue.StepStart(41, 400, true))!!.text)
        // the Dutch lines are as they were
        assertEquals("Stap zeven honderdvijftig watt.", dutch.composeRamp(RampCue.StepStart(7, 150, true))!!.text)
    }

    @Test
    fun noDutchWordIsLeft() {
        fun words(texts: Collection<String>) = texts.flatMap { Regex("[\\p{L}']+").findAll(it).map { m -> m.value.lowercase() } }.toSet()
        // words that both languages write the same, and names
        val shared = setOf(
            "in", "is", "over", "tempo", "sprint", "interval", "stop", "ramp", "ftp", "bingo", "triple", "warm", "test", "snowdon", "ben", "nevis", "mont", "ventoux", "blanc",
            "mount", "everest", "matterhorn", "kilimanjaro", "denali", "teide", "olympus",
            "we", "up", "down", "hard", "harder", "zone", "perfect", "workout", "per", "split", "watt",
        )
        assertEquals(emptySet(), words(clips.values).intersect(words(dutchClips.values)) - shared)
    }
}
