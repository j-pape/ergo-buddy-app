package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import java.io.File
import java.security.MessageDigest
import nl.ergobuddy.core.bingo.BingoCue
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.race.RaceCoach
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.ramp.RampCue
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.TargetState
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins what the Dutch coach says, text and clip ids, for a broad set of events. The recorded clips live outside the repository and are found by
 * these ids. On a failure compare `build/pinned/voice-*.txt` with the output of the code before the change.
 */
class PinnedVoiceTest {
    private fun line(u: Utterance?): String = if (u == null) "-" else "${u.clipIds?.joinToString(",") ?: "?"}|${u.text}"

    private fun workouts(): List<Workout> = listOf(200, 263).flatMap { ftp ->
        val ctx = ResolveContext(EffectiveFtp(ftp, false), HeartRateZones())
        WorkoutLibrary.all.map { it.resolve(ctx) }
    } + DemoWorkouts.pyramid + RampProtocol.warmup + RampProtocol.cooldown + Workout(
        "own",
        listOf(
            Block("Mijn blok 12.3", BlockKind.INTERVAL, BlockDuration.Distance(1234), Target.StrokeRate(23, 25), shortCues = false),
            Block("Rust", BlockKind.REST, BlockDuration.Time(75)),
            Block("Blok 1000", BlockKind.INTERVAL, BlockDuration.Time(3700), Target.Split(59, 120)),
            Block("Hard", BlockKind.INTERVAL, BlockDuration.Time(15), Target.Power(0, 401), shortCues = true),
            Block("Hard", BlockKind.INTERVAL, BlockDuration.Time(59), Target.HeartRate(91, 203)),
        ),
    )

    private fun blockLines(): List<String> = workouts().flatMap { w ->
        w.blocks.indices.flatMap { i ->
            listOf(null, PowerDisplay.WATT, PowerDisplay.SPLIT).flatMap { VoiceTemplates.of(Language.DUTCH).blockLines(w.blocks, i, it).map(::line) }
        }
    }

    private fun events(): List<String> {
        val out = mutableListOf<String>()
        val blocks = listOf(
            Block("Warming-up", BlockKind.WARMUP, BlockDuration.Time(300), Target.Power(110, 140)),
            Block("Drempel 1", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Power(210, 230)),
            Block("Rust", BlockKind.REST, BlockDuration.Time(120)),
            Block("Afstand", BlockKind.INTERVAL, BlockDuration.Distance(2000), Target.Split(110, 114)),
        )
        val base = WorkoutEngine(Workout("t", blocks)).start(0)
        for (index in blocks.indices) {
            val state = base.copy(blockIndex = index, block = blocks[index], nextBlock = blocks.getOrNull(index + 1))
            for (type in MotivationType.entries) for (variant in 0..4) for (together in listOf(false, true)) {
                for (params in listOf(emptyMap(), mapOf("next_block" to index + 1, "seconds" to 2), mapOf("next_block" to index + 1, "meters" to 200))) {
                    val event = MotivationEvent(type, "${type.name.lowercase()}_$variant", MotivationPriority.NORMAL, index, params)
                    out += line(VoiceTemplates.of(Language.DUTCH).compose(event, state, blocks, together))
                }
            }
        }
        return out
    }

    private fun corrections(): List<String> {
        val out = mutableListOf<String>()
        val targets = listOf(Target.Power(200, 230), Target.HeartRate(140, 150), Target.Split(110, 114), Target.StrokeRate(22, 24))
        for (target in targets) {
            val block = Block("Interval", BlockKind.INTERVAL, BlockDuration.Time(240), target)
            val base = WorkoutEngine(Workout("t", listOf(block))).start(0)
            for (amount in 1..40) for (sign in listOf(-1, 1)) for (display in listOf(null, PowerDisplay.WATT, PowerDisplay.SPLIT)) {
                val below = sign < 0
                val value = when (target.metric) {
                    TargetMetric.POWER -> if (below) 200.0 - amount else 230.0 + amount
                    TargetMetric.HEART_RATE -> if (below) 140.0 - amount else 150.0 + amount
                    TargetMetric.SPLIT -> if (below) 110.0 - amount else 114.0 + amount
                    TargetMetric.STROKE_RATE -> if (below) 22.0 - amount else 24.0 + amount
                }
                val tooEasy = if (target.metric == TargetMetric.SPLIT) !below else below
                val status = if (tooEasy) TargetStatus.TOO_LOW else TargetStatus.TOO_HIGH
                val type = if (tooEasy) MotivationType.WENT_OUT_OF_RANGE_LOW else MotivationType.WENT_OUT_OF_RANGE_HIGH
                val raw = (sign * amount).toDouble()
                val state = base.copy(target = TargetState(target.metric, value, 0.0, 0.0, status, if (tooEasy) -amount.toDouble() else amount.toDouble(), raw))
                for (variant in 0..2) {
                    val event = MotivationEvent(type, "${type.name.lowercase()}_$variant", MotivationPriority.LOW, 0)
                    out += line(VoiceTemplates.of(Language.DUTCH).compose(event, state, listOf(block), display = display))
                }
            }
        }
        return out
    }

    private fun cues(): List<String> = buildList {
        for (s in 0..4) add(line(VoiceTemplates.of(Language.DUTCH).countdown(s)))
        for (step in 1..30) add(line(VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.StepStart(step, 40 + step * 13, true))))
        add(line(VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.StepStart(1, 100, false))))
        listOf(RampCue.Warning, RampCue.Easier, RampCue.CooldownStart).forEach { add(line(VoiceTemplates.of(Language.DUTCH).composeRamp(it))) }
        RampEndReason.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).composeRamp(RampCue.RampEnded(it)))) }
        for (kind in RaceCue.Kind.entries) for (m in listOf(0, 500, 1000, 2000, 3000, 4000, 5000) + RaceCoach.HALFWAY_WITH_DISTANCE) add(line(VoiceTemplates.of(Language.DUTCH).race(RaceCue(kind, m))))
        for (w in CommandWord.entries) for (c in listOf(true, false)) {
            add(VoiceTemplates.of(Language.DUTCH).commandOrderLine(w, c) ?: "-")
            add(line(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(w, c))))
        }
        listOf(CommandCue.Measuring, CommandCue.Followed, CommandCue.Ignored, CommandCue.Fooled, CommandCue.Out).forEach { add(line(VoiceTemplates.of(Language.DUTCH).command(it))) }
        for (n in listOf(0, 1, 2, 21, 101, 500)) add(line(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Held(n))))
        TugCue.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).tug(it))) }
        DiveCue.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).dive(it))) }
        (listOf(ClimbCue.Push, ClimbCue.RollBack, ClimbCue.OneMinute, ClimbCue.Done) + ClimbPeak.entries.map { ClimbCue.Top(it) })
            .forEach { add(line(VoiceTemplates.of(Language.DUTCH).climb(it))) }
        KnockoutCue.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).knockout(it))) }
        SlingshotCue.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).slingshot(it))) }
        BingoCue.entries.forEach { add(line(VoiceTemplates.of(Language.DUTCH).bingo(it))) }
        for (n in 0..999) add(VoiceTemplates.of(Language.DUTCH).spokenName("Blok $n"))
        add(VoiceTemplates.of(Language.DUTCH).spokenName("Tabata 2.8 99999999999"))
    }

    private fun check(name: String, lines: List<String>, expected: String) {
        val text = lines.joinToString("\n")
        File("build/pinned").apply { mkdirs() }.resolve("voice-$name.txt").writeText(text)
        val hash = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, "${lines.size} $hash", name)
    }

    @Test
    fun blockLinesAreUnchanged() = check("block-lines", blockLines(), "62616 26d60fe9b81d8bf0d1e70db9803e0f891ec259b149510a45e01669ae379fb373")

    @Test
    fun eventsAreUnchanged() = check("events", events(), "1080 abe3063036abee28d9f909f3191c506ad9d2f2c7759bff54c40dca2403d0d713")

    @Test
    fun correctionsAreUnchanged() = check("corrections", corrections(), "2880 213d0fae951e33037553099434afb43c25ec870b03fce7a580f61307b3037c48")

    @Test
    fun cuesAreUnchanged() = check("cues", cues(), "1259 a503ce217275461436da07f028eb59d449659108a0aa222b6a00a7d7040a52f3")
}
