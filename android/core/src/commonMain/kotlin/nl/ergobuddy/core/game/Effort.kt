package nl.ergobuddy.core.game

import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.workout.StrokeFreshness
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.floor
import kotlin.math.min

/** The FTP an effort is measured against: [watts] and whether it is a guess ([estimated], the screens say "geschat"). */
data class FtpBasis(val watts: Int, val estimated: Boolean) {
    companion object {
        /**
         * The FTP of the rower: the own value when there is one; else an estimate from the recent workouts ([FtpFromWorkouts]); else the estimate from sex and
         * weight of the profile. Never null, never below 1 W.
         */
        fun of(profile: UserProfile, sessions: List<SessionRecord> = emptyList()): FtpBasis {
            profile.ftpW?.let { return FtpBasis(it.coerceAtLeast(1), estimated = false) }
            FtpFromWorkouts.estimate(sessions)?.let { return FtpBasis(it, estimated = true) }
            return profile.effectiveFtp().let { FtpBasis(it.value.coerceAtLeast(1), it.estimated) }
        }
    }
}

/** An estimate of the FTP from what was rowed lately, for a rower who has no FTP (yet). */
object FtpFromWorkouts {
    /** Only the newest sessions are looked at. */
    const val LOOKBACK = 10
    const val MIN_DURATION_SEC = 20 * 60
    const val MIN_W = 50
    const val MAX_W = 500

    /**
     * The best average power of the last [LOOKBACK] real workouts of 20 minutes or more, brought to an hour: 95 % of a 20 to 40 minute average (as in the
     * FTP test), the average itself from 40 minutes on. Games, demo rows and stopped workouts do not count. Null when there is no such workout.
     */
    fun estimate(sessions: List<SessionRecord>): Int? {
        val candidates = sessions.asSequence()
            .filter { it.game == null && !it.isDemo && it.completed && it.durationSec >= MIN_DURATION_SEC && (it.avgPowerW ?: 0) > 0 }
            .sortedByDescending { it.startedAtMs }.take(LOOKBACK).toList()
        if (candidates.isEmpty()) return null
        val best = candidates.maxOf { if (it.durationSec >= 40 * 60) it.avgPowerW!!.toDouble() else it.avgPowerW!! * 0.95 }
        return floor(best + 0.5).toInt().coerceIn(MIN_W, MAX_W)
    }
}

/** One stroke of the rower as a share of the own FTP: [percent] is 100 at the FTP. */
data class StrokeEffort(val timeMs: Long, val watts: Int, val percent: Double)

/**
 * The effort of the moment: [percent] is the smoothed effort of the last strokes as a percentage of the own FTP, null when there is no data (no stroke yet,
 * or none for [EffortMeter.staleMs]). [watts] is the same effort in watts (for the split on the screen), [lastStrokePercent] the latest stroke alone.
 */
data class Effort(
    val percent: Double?, val watts: Double?, val lastStrokePercent: Double?, val strokes: Int, val estimatedFtp: Boolean,
    /** How long ago the latest stroke was credited, on the clock of the samples; null without data. A game that works with single strokes places it in time with this. */
    val lastStrokeAgoMs: Long? = null,
) {
    /** What a game steers by: no data counts as no effort (a game that rewards rest then lets the rower rest, one that rewards work gives nothing). */
    val percentOrZero: Double get() = percent ?: 0.0
    val hasData: Boolean get() = percent != null
}

/**
 * The effort per stroke of every game that steers by effort: power divided by the own FTP, smoothed over the strokes. Works the same for a PM5, an FTMS rower
 * and a WaterRower, because it only reads the stroke counter and the power of the samples (as Slingshot does): each packet credits the strokes the counter
 * went up by (at most [MAX_STROKES_PER_PACKET]); over a gap the mean of the power before and after is used. A counter that goes back starts over without
 * a credit. Smoothing: `smooth = (1 - w) * smooth + w * stroke` with [newWeight] = w (0.4 means about the mean of the last three strokes); the first
 * stroke starts the value at its own effort. Without a stroke for [staleMs] the effort is "no data" (a dash on the screen), as on the workout screen.
 * Pure: the app feeds it samples and asks the effort at a time of the same clock.
 */
class EffortMeter(
    val ftp: FtpBasis,
    private val newWeight: Double = 0.4,
    private val staleMs: Long = StrokeFreshness.DEFAULT_STALE_MS,
) {
    private var lastCount: Int? = null
    private var lastPower: Int? = null
    private var smooth: Double? = null
    private var lastPercent: Double? = null
    private var lastStrokeMs = Long.MIN_VALUE
    private var strokes = 0

    /** Reads [sample]; the strokes it credited (usually none or one). */
    fun onSample(sample: WorkoutSample): List<StrokeEffort> {
        var out: List<StrokeEffort> = emptyList()
        val power = sample.powerW?.let { floor(it + 0.5).toInt() }
        val count = sample.strokeCount
        if (count != null) {
            val previous = lastCount
            lastCount = count
            if (previous != null && count > previous && power != null) {
                val d = min(count - previous, MAX_STROKES_PER_PACKET)
                val each = if (d == 1) power else ((lastPower ?: power) + power + 1) / 2
                val list = ArrayList<StrokeEffort>(d)
                repeat(d) { list += credit(sample.timeMs, each) }
                out = list
            }
        }
        if (power != null) lastPower = power
        return out
    }

    private fun credit(timeMs: Long, watts: Int): StrokeEffort {
        val pct = watts * 100.0 / ftp.watts
        smooth = smooth?.let { (1 - newWeight) * it + newWeight * pct } ?: pct
        lastPercent = pct
        lastStrokeMs = timeMs
        strokes++
        return StrokeEffort(timeMs, watts, pct)
    }

    /** The effort at [nowMs] on the clock of the samples. */
    fun effort(nowMs: Long): Effort {
        val s = smooth
        val stale = s == null || nowMs - lastStrokeMs > staleMs
        return if (stale) Effort(null, null, null, strokes, ftp.estimated)
        else Effort(s, s!! * ftp.watts / 100.0, lastPercent, strokes, ftp.estimated, nowMs - lastStrokeMs)
    }

    /** Forgets everything (a new game on the same meter). */
    fun reset() {
        lastCount = null; lastPower = null; smooth = null; lastPercent = null; lastStrokeMs = Long.MIN_VALUE; strokes = 0
    }

    companion object {
        /** A packet credits at most this many strokes: a bigger jump of the counter is a glitch, not rowing. */
        const val MAX_STROKES_PER_PACKET = 3
    }
}
