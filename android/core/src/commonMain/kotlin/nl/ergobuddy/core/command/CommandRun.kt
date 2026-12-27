package nl.ergobuddy.core.command

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.voice.CommandCue
import nl.ergobuddy.core.voice.CommandWord
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.WorkoutSample

/**
 * One run of Commando on the shared frame: the engine of the strokes ([CommandEngine]) with the pace of the game around it. The series of orders comes from
 * [seed] (the same for a group, any number for a rower alone), the figures of a stroke from the effort of the frame (the power of the stroke as a share of the
 * FTP: every criterion is a ratio, so the unit does not matter). The game ends when the rower is out; the score is the number of orders done right.
 *
 * Pace: the first order comes after the normal level has been measured; after a verdict the reaction stays for [REACTION_MS] and the next order is given as
 * soon as the engine says the normal level is right again.
 */
class CommandRun(seed: Long, private val ftpWatts: Int) : GameRun {
    /** The FTP the effort is measured against, for showing power in watts. */
    val ftpW: Int get() = ftpWatts

    val engine = CommandEngine(CommandSeries(seed))
    override val durationMs: Long = 30 * 60_000L
    override var over: Boolean = false; private set
    override val endHoldMs: Long = 3_500L

    /** The order that is on, when it was given, and the verdict on the last one with the moment it came (for the reaction on the screen). */
    var call: CommandCall? = null; private set
    var issuedAtMs = 0L; private set
    var reaction: CommandJudgment? = null; private set
    var reactionAtMs = 0L; private set

    /** The normal level while the game measures it, as the figures of the screen: the strokes per minute and the watts. */
    val rate: Double? get() = engine.state().rate
    val powerW: Double? get() = engine.state().powerW?.let { it * ftpWatts / 100.0 }

    /** Orders done right. */
    val good: Int get() = engine.state().good

    /** The number of the order the rower is at: the one that is on, or the next. For a group: how far the rower came. */
    val reached: Int get() = call?.index ?: (reaction?.call?.index ?: (good + 1))

    private var seeded = false
    private var lastStrokes = 0
    private var started = false
    private var measuringSaid = false
    private var fell: CommandJudgment? = null
    private val queue = ArrayList<Utterance>(2)

    override fun update(elapsedMs: Long, effort: Effort) {
        if (over) return
        if (!seeded) { seeded = true; lastStrokes = effort.strokes; engine.onSample(WorkoutSample(0, strokeCount = effort.strokes)) }
        var judgment: CommandJudgment? = null
        if (effort.strokes != lastStrokes) {
            val at = (elapsedMs - (effort.lastStrokeAgoMs ?: 0L)).coerceAtLeast(0L)
            lastStrokes = effort.strokes
            effort.lastStrokePercent?.let { judgment = engine.onSample(WorkoutSample(at, powerW = it, strokeCount = effort.strokes)).judgment }
        }
        if (judgment == null) judgment = engine.tick(elapsedMs).judgment
        if (!measuringSaid && elapsedMs >= 0) { measuringSaid = true; VoiceTemplates.command(CommandCue.Measuring)?.let { queue += it } }
        judgment?.let { verdict(it, elapsedMs) }
        // the reaction goes when its time is over; then the next order may come
        if (reaction != null && !over && elapsedMs - reactionAtMs >= REACTION_MS) reaction = null
        if (call == null && reaction == null && !over) {
            val next = engine.issueNext(elapsedMs)
            if (next != null) {
                call = next; issuedAtMs = elapsedMs
                VoiceTemplates.command(CommandCue.Order(word(next.order), next.withCommand))?.let { queue += it }
            }
        }
    }

    private fun verdict(j: CommandJudgment, at: Long) {
        reaction = j; reactionAtMs = at; call = null
        val cue = when (j.outcome) {
            CommandOutcome.FOLLOWED -> CommandCue.Followed
            CommandOutcome.IGNORED -> CommandCue.Ignored
            CommandOutcome.FOOLED -> CommandCue.Fooled
            CommandOutcome.MISSED -> null
        }
        cue?.let { c -> VoiceTemplates.command(c)?.let { queue += it } }
        if (j.out) {
            fell = j; over = true
            VoiceTemplates.command(CommandCue.Out)?.let { queue += it }
        }
    }

    override fun spoken(): List<Utterance> {
        if (queue.isEmpty()) return emptyList()
        val out = queue.toList()
        queue.clear()
        return out
    }

    override fun outcome(complete: Boolean): GameOutcome {
        val f = fell
        val detail = JsonObject(
            mapOf(
                "reached" to JsonPrimitive(f?.call?.index ?: reached),
                "fell" to JsonPrimitive(f?.call?.index ?: 0),
                "fooled" to JsonPrimitive(f?.outcome == CommandOutcome.FOOLED),
            ),
        )
        return GameOutcome(good, complete, RULES, detail)
    }

    /** The simulated rower does what a good rower does with a commando order that asks for strength, and rows on otherwise. */
    override fun demoEffortPercent(elapsedMs: Long): Double {
        val c = call ?: return 75.0
        if (!c.withCommand || elapsedMs - issuedAtMs < 700) return 75.0
        return when (c.order) {
            CommandOrder.STRONGER, CommandOrder.FASTER_AND_STRONGER, CommandOrder.FASTER -> 100.0
            CommandOrder.FULL_POWER -> 112.0
            CommandOrder.SOFTER, CommandOrder.SLOWER -> 55.0
            CommandOrder.STOP, CommandOrder.HOLD -> 75.0
        }
    }

    companion object {
        const val RULES = 1
        const val REACTION_MS = 1_800L

        fun word(o: CommandOrder): CommandWord = when (o) {
            CommandOrder.FASTER -> CommandWord.FASTER
            CommandOrder.SLOWER -> CommandWord.SLOWER
            CommandOrder.STRONGER -> CommandWord.STRONGER
            CommandOrder.SOFTER -> CommandWord.SOFTER
            CommandOrder.FASTER_AND_STRONGER -> CommandWord.FASTER_AND_STRONGER
            CommandOrder.FULL_POWER -> CommandWord.FULL_POWER
            CommandOrder.STOP -> CommandWord.STOP
            CommandOrder.HOLD -> CommandWord.HOLD
        }
    }
}
