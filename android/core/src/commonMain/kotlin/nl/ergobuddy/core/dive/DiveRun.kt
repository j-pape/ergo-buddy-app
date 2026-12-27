package nl.ergobuddy.core.dive

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.voice.DiveCue
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * One run of Schatduiken. The submarine sails at a fixed speed along a fixed [course]; the rower only decides the depth: the effort (the share of the own
 * FTP, smoothed by the frame) sets the depth to go to, 45 % at the bottom and 105 % at the surface, and the submarine goes there at most [SUB_RATE]
 * depth units a second and slows down softly near it, so no single stroke can make it jump. Only rocks and walls can be touched (20 points off and half a
 * second of blinking, in which nothing is touched), coins give 10 points and chests 50. The score is never below 0.
 *
 * Nothing is allocated while it runs, apart from the spoken lines when there is one. [update] keeps its own steps of 50 ms, so how often it is called does
 * not matter for what happens.
 */
class DiveRun(val course: DiveCourse, private val demoPhase: Int = 0) : GameRun {
    override val durationMs: Long = course.route.durationS * 1000L

    /** The depth of the submarine now (0 surface, 100 bed) and the speed it changes at, in depth units a second: a scene can go on from them between two updates. */
    var depth = 50f; private set
    var depthRate = 0f; private set
    var points = 0; private set
    var coins = 0; private set
    var chests = 0; private set
    var rocksHit = 0; private set

    /** The moment (on the clock of the run) until which the submarine blinks after a rock, and when the last rock, coin or chest was taken. */
    var blinkUntilMs = -1L; private set
    var lastTakenMs = -1L; private set
    var lastTakenChest = false; private set
    var lastHitMs = -1L; private set

    /** How much of the sailing time the submarine kept to the middle band of the water (depth 35 to 65); for the line on the result. */
    val middleShare: Float get() = if (steps == 0) 0f else middleSteps.toFloat() / steps

    private val taken = BooleanArray(course.prizes.size)
    private var firstRock = 0
    private var firstPrize = 0
    private var target = 50f
    private var lastMs = 0L

    private var steps = 0
    private var middleSteps = 0
    private var halfwaySaid = false
    private var thirtySaid = false
    private var doneSaid = false
    private var startSaid = false
    private var lastChestSaidMs = -100_000L
    private var lastRockSaidMs = -100_000L
    private var chestPending = false
    private var rockPending = false

    /** The moment of the last step, on the clock of the run (a scene goes on from [depth] with [depthRate] from here). */
    val updatedMs: Long get() = lastMs

    /** The place along the route at [elapsedMs]. */
    fun distance(elapsedMs: Long): Float = elapsedMs / 1000f * DiveCourse.SPEED

    override fun update(elapsedMs: Long, effort: Effort) {
        followStrokes(elapsedMs, effort)
        target = depthFor(effort, elapsedMs)
        while (lastMs < elapsedMs) {
            val stepMs = min(STEP_MS, elapsedMs - lastMs)
            lastMs += stepMs
            step(lastMs, stepMs / 1000f)
        }
    }

    // ---- the steering: the effort of the last stroke(s), held against small differences, and what is left of it when the rower stops

    private var heldEffort: Double? = null
    private var lastCount = -1
    private var lastStrokeMs = -1L
    private var strokeMs = 2_700.0

    /** Notes when strokes come, and from that how long a stroke of this rower takes (about two thirds old, one third new). */
    private fun followStrokes(elapsedMs: Long, effort: Effort) {
        val count = effort.strokes
        if (lastCount < 0) {
            lastCount = count
            effort.lastStrokeAgoMs?.let { lastStrokeMs = elapsedMs - it }
            return
        }
        if (count > lastCount) {
            val at = elapsedMs - (effort.lastStrokeAgoMs ?: 0L)
            if (lastStrokeMs >= 0 && count - lastCount == 1) {
                val interval = at - lastStrokeMs
                if (interval in 800L..8_000L) strokeMs = strokeMs * 0.6 + interval * 0.4
            }
            lastStrokeMs = at
            lastCount = count
        }
    }

    /**
     * The depth to go to. The effort follows the last stroke (the frame smooths it lightly) and only moves when it differs by more than [DEAD_PERCENT] from what is
     * held, so a spread of a few percent between strokes hardly moves the boat. Without a stroke for 1,4 times a stroke of the rower (at least 3,5 s) the effort
     * falls away in [FALL_MS] to nothing and the boat sinks to the bed; the next stroke steers it again at once. Before the first stroke of the run nothing is
     * known and the boat stays where it is (for [NO_START_MS]).
     */
    private fun depthFor(effort: Effort, elapsedMs: Long): Float {
        effort.percent?.let { e ->
            val held = heldEffort
            heldEffort = when {
                held == null -> e
                e - held > DEAD_PERCENT -> e - DEAD_PERCENT
                held - e > DEAD_PERCENT -> e + DEAD_PERCENT
                else -> held
            }
        }
        val allowed = maxOf(QUIET_MIN_MS.toDouble(), QUIET_FACTOR * strokeMs)
        val quiet = if (lastStrokeMs >= 0) (elapsedMs - lastStrokeMs).toDouble() else elapsedMs - (NO_START_MS - allowed)
        val fall = ((quiet - allowed) / FALL_MS).coerceIn(0.0, 1.0)
        val held = heldEffort ?: if (fall > 0.0) MIDDLE_EFFORT else return target
        return ((105.0 - held * (1.0 - fall)) / 60.0 * 100.0).toFloat().coerceIn(MIN_DEPTH, MAX_DEPTH)
    }

    private fun step(t: Long, dt: Float) {
        val d = target - depth
        var v = d * 2.5f
        if (v > SUB_RATE) v = SUB_RATE
        if (v < -SUB_RATE) v = -SUB_RATE
        depth = (depth + v * dt).coerceIn(MIN_DEPTH, MAX_DEPTH)
        depthRate = v
        steps++
        if (depth in 35f..65f) middleSteps++
        val x = distance(t)
        // rocks: the ones that are behind are skipped for good
        val rocks = course.rocks
        while (firstRock < rocks.size && rocks[firstRock].x1 < x - DiveCourse.SUB_HALF_X - 100f) firstRock++
        var i = firstRock
        while (i < rocks.size && rocks[i].x0 < x + DiveCourse.SUB_HALF_X) {
            val r = rocks[i++]
            val w = if (r.x1 - r.x0 <= DiveCourse.SLAB) 0f else (r.x1 - r.x0) * DiveCourse.ROCK_EDGE
            if (r.x0 + w < x + DiveCourse.SUB_HALF_X && r.x1 - w > x - DiveCourse.SUB_HALF_X && r.d0 < depth + DiveCourse.SUB_HALF_D && r.d1 > depth - DiveCourse.SUB_HALF_D && t >= blinkUntilMs) {
                points = (points - ROCK_COST).coerceAtLeast(0)
                rocksHit++
                blinkUntilMs = t + BLINK_MS
                lastHitMs = t
                rockPending = true
            }
        }
        val prizes = course.prizes
        while (firstPrize < prizes.size && prizes[firstPrize].x < x - 100f) firstPrize++
        var j = firstPrize
        while (j < prizes.size && prizes[j].x < x + 60f) {
            val p = prizes[j]
            if (!taken[j]) {
                val hx = if (p.chest) DiveCourse.CHEST_HALF_X else DiveCourse.COIN_HALF_X
                val hd = if (p.chest) DiveCourse.CHEST_HALF_D else DiveCourse.COIN_HALF_D
                if (abs(p.x - x) < DiveCourse.SUB_HALF_X * 0.8f + hx && abs(p.depth - depth) < DiveCourse.SUB_HALF_D + hd) {
                    taken[j] = true
                    if (p.chest) { points += CHEST_POINTS; chests++; chestPending = true } else { points += COIN_POINTS; coins++ }
                    lastTakenMs = t
                    lastTakenChest = p.chest
                }
            }
            j++
        }
    }

    /** True when prize [index] of the course has been taken (for the scene, which does not draw it any more). */
    fun isTaken(index: Int): Boolean = taken[index]

    override fun spoken(): List<Utterance> {
        var out: ArrayList<Utterance>? = null
        fun add(u: Utterance) { (out ?: ArrayList<Utterance>(2).also { out = it }).add(u) }
        val t = lastMs
        if (!startSaid && t >= 0) { startSaid = true; add(VoiceTemplates.dive(DiveCue.DIVE)) }
        if (chestPending) {
            chestPending = false
            if (t - lastChestSaidMs >= MIN_GAP_MS) { lastChestSaidMs = t; add(VoiceTemplates.dive(DiveCue.TREASURE)) }
        }
        if (rockPending) {
            rockPending = false
            if (t - lastRockSaidMs >= ROCK_GAP_MS) { lastRockSaidMs = t; add(VoiceTemplates.dive(DiveCue.ROCK)) }
        }
        if (!halfwaySaid && t >= durationMs / 2) { halfwaySaid = true; add(VoiceTemplates.dive(DiveCue.HALFWAY)) }
        if (!thirtySaid && t >= durationMs - 30_000L) { thirtySaid = true; add(VoiceTemplates.dive(DiveCue.THIRTY_SECONDS)) }
        if (!doneSaid && t >= durationMs) { doneSaid = true; add(VoiceTemplates.dive(DiveCue.DONE)) }
        return out ?: emptyList()
    }

    override fun outcome(complete: Boolean): GameOutcome {
        val detail: JsonObject = buildJsonObject {
            put("option", course.route.id)
            put("coins", coins)
            put("chests", chests)
            put("rocks", rocksHit)
            put("middle", (middleShare * 100f + 0.5f).toInt())
        }
        return GameOutcome(points, complete, RULES, detail)
    }

    /** The simulated rower rows a slow wave around the middle (a share of the FTP), a little different per run. */
    override fun demoEffortPercent(elapsedMs: Long): Double = 75.0 + 22.0 * sin(elapsedMs / 1000.0 / 5.0 + demoPhase)

    companion object {
        const val RULES = 1
        const val COIN_POINTS = 10
        const val CHEST_POINTS = 50
        const val ROCK_COST = 20
        const val BLINK_MS = 500L
        const val STEP_MS = 50L
        /** How fast the boat rises and sinks, in depth units a second; the routes are made for [DiveCourse.MAX_RATE] and are easier for a boat that is faster. */
        const val SUB_RATE = 24f

        /** An effort that differs less than this from the one held (percent of the FTP) does not move the boat. */
        const val DEAD_PERCENT = 2.0

        /** No stroke for this many strokes of the rower (and at least [QUIET_MIN_MS]) is stopping; then the effort fades in [FALL_MS]. */
        const val QUIET_FACTOR = 1.4
        const val QUIET_MIN_MS = 3_500L
        const val FALL_MS = 2_500.0

        /** A rower who has not made one stroke in the first 15 s has not started; then the boat sinks too. */
        const val NO_START_MS = 15_000.0
        private const val MIDDLE_EFFORT = 75.0
        const val MIN_DEPTH = 6f
        const val MAX_DEPTH = 94f
        private const val MIN_GAP_MS = 4_000L
        private const val ROCK_GAP_MS = 8_000L
    }
}
