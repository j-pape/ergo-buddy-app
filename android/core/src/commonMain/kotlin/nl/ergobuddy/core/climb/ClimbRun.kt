package nl.ergobuddy.core.climb

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.game.StopRule
import nl.ergobuddy.core.voice.ClimbCue
import nl.ergobuddy.core.voice.ClimbPeak
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.math.exp
import kotlin.math.min

/** What a stored game of Bergop says beyond the height: the tops that were reached and the mean effort. */
object ClimbDetail {
    const val TOPS = "tops"
    const val AVG_EFFORT = "avgEffort"
    const val RULES = 1
}

/**
 * One game of Bergop: a rock that climbs through eleven tops for ten minutes, by the effort of the rower as a share of the own FTP. A port of the prototype of
 * the design (`step` of `page.html`): the average climbing speed follows from [ClimbModel.speedAtFoot], each stroke (one per 2,4 s, timed by the game) pushes
 * the rock by 1,35 times the average gain and in between it rolls back by 0,35 times; a reached top is a safe point under which the rock never rolls again.
 *
 * Two ways to move it on, both to a time since the start: [update] with the effort of the moment (the frame, about ten times a second) and [advanceTo] with
 * the last known effort (the scene, every frame, so that the figure moves smoothly). Neither allocates. Main thread only.
 */
class ClimbRun : GameRun {
    override val durationMs: Long = ClimbModel.DURATION_MS
    override val endHoldMs: Long = 4_000L
    override fun demoEffortPercent(elapsedMs: Long): Double = 100.0
    override fun timeLeftMs(elapsedMs: Long): Long? = (durationMs - elapsedMs).coerceAtLeast(0L)

    // what the game is
    var height = 0.0; private set
    private var floor = 0.0

    /** How many tops are reached (the first [topsReached] of [ClimbModel.TOPS]). */
    var topsReached = 0; private set

    /** Seconds left of the message of the top that was reached last, and the index of that top. */
    var flash = 0.0; private set
    var flashTop = -1; private set
    var time = 0.0; private set

    // the look
    val gait = Pusher.Gait(0.0)
    val pose = Pusher.Pose()
    /** Ground that went by, in drawing units (the ground and the flags move by it). */
    var dist = 0.0; private set
    /** How the boulder has turned, in radians. */
    var turn = 0.0; private set
    /** Drawing units per metre of climbing: a hard stroke rolls further, never more than one long step. */
    var k = 1.1; private set
    var brace = 0.0; private set
    var cheer = 0.0; private set
    var phase = 0.0; private set
    /** True while the rock rolls back because the rower is too calm. */
    var rollingBack = false; private set
    /** The effort of the moment as a share of the FTP; 0 without data. */
    var effort = 0.0; private set
    val slope: Double get() = ClimbModel.slopeDegrees(height)

    private var stroke = 0.0
    private var count = 0
    private var gain = 0.0
    private var rate = 1.0
    private var simMs = 0L
    private var effortSum = 0.0
    private val stop = StopRule()

    // the coach: what is to be said, taken by [spoken]
    private val said = ArrayList<ClimbCue>(4)
    private var pushSaid = false
    private var lastPushMs = Long.MIN_VALUE / 2
    private var lastRollBackMs = Long.MIN_VALUE / 2
    private var wasRollingBack = false
    private var minuteSaid = false
    private var doneSaid = false

    private fun say(cue: ClimbCue) { said += cue }

    override fun spoken(voice: VoiceTemplates): List<Utterance> {
        if (said.isEmpty()) return emptyList()
        val out = said.map(voice::climb)
        said.clear()
        return out
    }

    private fun scaleFor(m: Double) = if (m > 0.5) STRIDE * (1 - exp(-m / 22)) / m else 1.6

    override fun update(elapsedMs: Long, effort: Effort) {
        stop.follow(elapsedMs, effort)
        // a rower who stops: the effort fades ([StopRule]) and the rock rolls back
        this.effort = stop.percent(elapsedMs, effort) / 100.0
        advanceTo(elapsedMs)
    }

    /** Moves the game on to [elapsedMs] with the last effort; a jump of more than a few seconds is caught up in steps of 50 ms. */
    fun advanceTo(elapsedMs: Long) {
        val target = min(elapsedMs, durationMs)
        while (simMs < target) {
            val step = min(MAX_STEP_MS, target - simMs)
            step(step / 1000.0)
            simMs += step
            coach()
        }
    }

    /**
     * The lines of the coach, in the order the owner gave: "Duwen maar!" at the start and again when the rock climbs after having rolled back (not within
     * 30 s of the last time), a line per top (said before "De rots rolt terug!" when both come in the same step), "De rots rolt terug!" at most once in 20 s,
     * "Nog één minuut." and "Klaar, wat een klim!".
     */
    private fun coach() {
        if (!pushSaid && simMs >= 1_000) { pushSaid = true; lastPushMs = simMs; say(ClimbCue.Push) }
        if (topSpoken < topsReached) {
            while (topSpoken < topsReached) { say(ClimbCue.Top(ClimbPeak.entries[topSpoken])); topSpoken++ }
        }
        if (rollingBack && !wasRollingBack && simMs - lastRollBackMs >= ROLLBACK_GAP_MS) { lastRollBackMs = simMs; say(ClimbCue.RollBack) }
        if (!rollingBack && wasRollingBack && pushSaid && simMs - lastPushMs >= PUSH_GAP_MS && effort >= .5) { lastPushMs = simMs; say(ClimbCue.Push) }
        wasRollingBack = rollingBack
        if (!minuteSaid && simMs >= durationMs - 60_000) { minuteSaid = true; say(ClimbCue.OneMinute) }
        if (!doneSaid && simMs >= durationMs) { doneSaid = true; say(ClimbCue.Done) }
    }

    private var topSpoken = 0

    private fun step(dt: Double) {
        val before = stroke / ClimbModel.CYCLE_S
        time += dt; stroke += dt
        effortSum += effort * dt
        val now = ClimbModel.speedAtFoot(effort) / (1 + height / ClimbModel.K) // average climbing speed, m/s
        if (before == 0.0 && count == 0) { rate = now; gain = if (rate > 0) rate * ClimbModel.CYCLE_S * ClimbModel.PUSH else 0.0 }
        var ph = stroke / ClimbModel.CYCLE_S
        val was = height
        if (ph >= 1) {
            height += push(before, 1.0)
            stroke -= ClimbModel.CYCLE_S; count++
            rate = now; gain = if (rate > 0) rate * ClimbModel.CYCLE_S * ClimbModel.PUSH else 0.0
            ph = stroke / ClimbModel.CYCLE_S
            height += push(0.0, ph)
        } else height += push(before, ph)
        height -= (if (rate > 0) rate * ClimbModel.ROLLBACK else -rate * 1.0) * dt // between strokes it rolls back
        if (height < floor) height = floor
        k += (scaleFor(gain) - k) * min(1.0, dt * 3)
        val rolled = (height - was) * k
        dist += rolled
        while (topsReached < ClimbModel.TOPS.size && height >= ClimbModel.TOPS[topsReached].metres) {
            floor = ClimbModel.TOPS[topsReached].metres.toDouble(); flashTop = topsReached; topsReached++; flash = 2.0; cheer = 1.7
        }
        flash = maxOf(0.0, flash - dt); cheer = maxOf(0.0, cheer - dt)
        val braced = rate <= 0
        rollingBack = braced && height > floor
        brace += ((if (braced) 1.0 else 0.0) - brace) * min(1.0, dt * 4)
        turn += rolled / 34 // the boulder turns by exactly the distance it rolls
        phase = ph
        Pusher.step(gait, dist, count, ph, dt, braced)
    }

    private fun push(a: Double, b: Double) = gain * (Pusher.ease(b / ClimbModel.DRIVE) - Pusher.ease(a / ClimbModel.DRIVE))

    /** The share of the cheer (flag in the air) 0..1 at this moment. */
    fun cheerNow(): Double = if (cheer > 0) Pusher.ease(min((1.7 - cheer) / .35, cheer / .35)) else 0.0

    /** The pose of the figure now, in [pose]. */
    fun updatePose() = Pusher.pose(gait, dist, phase, slope, brace, cheerNow(), pose)

    /** The mean effort over the game so far as a percentage of the FTP. */
    fun averageEffortPercent(): Int = if (time <= 0) 0 else kotlin.math.round(effortSum / time * 100).toInt()

    override val over: Boolean get() = simMs >= durationMs

    override fun outcome(complete: Boolean): GameOutcome = GameOutcome(
        score = height.toInt(), complete = complete, rules = ClimbDetail.RULES,
        detail = JsonObject(mapOf(ClimbDetail.TOPS to JsonPrimitive(topsReached), ClimbDetail.AVG_EFFORT to JsonPrimitive(averageEffortPercent()))),
    )

    companion object {
        /** The longest stride of ground, in drawing units, that one stroke rolls. */
        const val STRIDE = 34.0
        private const val MAX_STEP_MS = 50L
        private const val ROLLBACK_GAP_MS = 20_000L
        private const val PUSH_GAP_MS = 30_000L
    }
}
