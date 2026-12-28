package nl.ergobuddy.core.race

import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState

object RaceConfig {
    /**
     * Power is believed for this long after the last stroke (the workout default is 6.5 s). A boat that is not pulled must not coast: at 1:45 a
     * longer hold gives about 30 m for free.
     */
    const val STALE_MS = 4_000L

    /**
     * In an easy leg the ordinary hold of a workout: easy paddling at 14 strokes a minute has 4.3 s between strokes and a WaterRower may report only
     * every 2 s, which a hold of 4 s would cut (the boat would stutter). The easy leg costs no hard time either way.
     */
    const val EASY_STALE_MS = nl.ergobuddy.core.workout.StrokeFreshness.DEFAULT_STALE_MS

    /** No sample for this long (the Bluetooth link) counts in the result but is never a record. */
    const val SILENCE_MS = 5_000L

    /** The speed that projects the finish: the mean of the last [RECENT_METRES] and the smoothed speed of now. */
    const val RECENT_METRES = 250.0

    /** A live rower is drawn this far past their last report, no further. */
    const val EXTRAPOLATE_MS = RaceTrack.MAX_EXTRAPOLATE_MS
}

enum class RaceStatus { WAITING, RUNNING, FINISHED, STOPPED }

/** Everything a race screen shows, at one moment. Distances are along the course; "hard" skips the easy leg of a broken 2k. */
data class RaceState(
    val status: RaceStatus,
    /** Milliseconds since the go; 0 before. */
    val elapsedMs: Long,
    val leg: Int,
    val legMetres: Double,
    val courseMetres: Double,
    val hardMetres: Double,
    val remainingMetres: Double,
    val remainingHardMetres: Double,
    val inEasyLeg: Boolean,
    val legTimesMs: List<Long>,
    /** Exact time over the whole course in ms (shown in tenths); null until the end. */
    val finishMs: Long?,
    /** The time that counts: the hard legs added up; null until the end. */
    val scoredMs: Long?,
    /** Smoothed speed in metres per second from the smoothed power; null without power. */
    val speedMps: Double?,
    val splitSec: Double?,
    val powerW: Double?,
    val spm: Double?,
    /** Expected whole time at the end; null while there is no speed to say. */
    val projectedFinishMs: Long?,
    /** Expected time that counts (hard legs added up). */
    val projectedScoredMs: Long?,
    /** The ghost (best time or target time) at this moment, or null without ghost. */
    val ghostCourseMetres: Double?,
    val ghostGap: RaceGap?,
    /** The link was silent for 5 s or more at some point: this race is no record. */
    val dataGap: Boolean,
    val longestSilenceMs: Long,
    /** What the machine itself counted since the go. Shown nowhere and used for nothing; logged so it can be compared with ours. */
    val machineMetres: Double?,
)

/** What is kept of a race. */
data class RaceRun(
    val courseId: String,
    val status: RaceStatus,
    val finishMs: Long?,
    val scoredMs: Long?,
    val legTimesMs: List<Long>,
    /** Times at every 100 m along the course (a ghost for next time); null unless finished. */
    val checkpointsMs: List<Long>?,
    /** Metres rowed (our own count); for a race that was stopped, where it stopped. */
    val courseMetres: Double,
    val dataGap: Boolean,
    val machineMetres: Double?,
)

/**
 * One rower's race, on [WorkoutEngine]: the course as distance blocks, the clock set from outside (it runs from the go whatever the rower does: no
 * waiting for a stroke, no auto-pause) and the distance from the watts. The machine's own distance is never used.
 *
 * Samples from before the go are thrown away, so nothing rowed beforehand counts and a flying start gives nothing; until the first sample after the
 * go the boat stands still. The caller drives the clock: [start] at the go, [onSample] for every sample and [tick] often (the exact finish is
 * found inside the sample interval, but only when the engine is asked about a later moment).
 *
 * @param ghost the track to race against: a best time ([RaceTrack.fromCheckpoints]) or a target time ([RaceTrack.constantPace]); null = nobody
 */
class RaceEngine(val course: RaceCourse, private val ghost: RaceTrack? = null) {
    private val engine = WorkoutEngine(
        Workout(
            "Race ${course.id}",
            course.legs.mapIndexed { i, leg ->
                Block(
                    "Leg ${i + 1}", if (leg.hard) BlockKind.INTERVAL else BlockKind.FREE,
                    BlockDuration.Distance(leg.metres, DEFAULT_ESTIMATE_W),
                )
            },
        ),
        EngineConfig(
            paced = true, waitForFirstStroke = false, staleMs = RaceConfig.STALE_MS,
            staleMsFor = { if (it.kind == BlockKind.FREE) RaceConfig.EASY_STALE_MS else RaceConfig.STALE_MS },
        ),
    )

    /** What the underlying workout engine says (distance blocks, power, heart rate, stroke rate); for recording the session. Null before the go. */
    val engineState: WorkoutState? get() = last

    /** This rower's own way along the course; send its latest point to the others, store its checkpoints. */
    val track = RaceTrack(course)

    private var startMs: Long? = null
    private var lastSampleMs: Long? = null
    private var longestSilenceMs = 0L
    private var dataGap = false
    private var stopped = false
    private var legsRecorded = 0
    private val feed = nl.ergobuddy.core.workout.StrokeFeed()
    private var machineBase: Double? = null
    private var machineMetres: Double? = null
    private var last: WorkoutState? = null

    /** The go, in the clock of the samples. */
    fun start(nowMs: Long): RaceState {
        if (startMs == null) {
            startMs = nowMs
            last = engine.start(nowMs)
        }
        return state(nowMs)
    }

    fun onSample(sample: WorkoutSample): RaceState {
        val start = startMs ?: return state(sample.timeMs)
        if (sample.timeMs < start || done()) return state(sample.timeMs)
        val before = lastSampleMs ?: start
        noteSilence(sample.timeMs - before)
        lastSampleMs = sample.timeMs
        sample.distanceM?.let { d ->
            if (machineBase == null) machineBase = d
            // the machine's distance went back: it restarted (an RP3 that lost its power); what it counts from now goes on from where it was, never back
            val shown = machineMetres
            if (shown != null && d - machineBase!! < shown - 1.0) machineBase = d - shown
            machineMetres = d - machineBase!!
        }
        // a WaterRower says 0 W for its first strokes: until the real power comes the speed of the machine's own distance, brought to our formula, moves the boat
        feed.onSample(sample)
        val held = feed.heldPower(sample)
        last = engine.onSample(if (held != sample.powerW) sample.copy(powerW = held) else sample)
        record()
        return state(sample.timeMs)
    }

    fun tick(nowMs: Long): RaceState {
        val start = startMs ?: return state(nowMs)
        if (!done()) {
            noteSilence(nowMs - (lastSampleMs ?: start), onlyIfOver = true)
            last = engine.tick(nowMs)
            record()
        }
        return state(nowMs)
    }

    /** The rower stops before the end. */
    fun stop(nowMs: Long): RaceState {
        if (startMs == null || done()) return state(nowMs)
        tick(nowMs)
        if (!done()) {
            stopped = true
            val s = last!!
            track.add(RacePoint(s.totalElapsedMs.coerceAtLeast(1), s.blockIndex, s.blockDistanceM ?: 0.0))
        }
        return state(nowMs)
    }

    private fun done() = stopped || last?.status == RunStatus.FINISHED

    private fun noteSilence(ms: Long, onlyIfOver: Boolean = false) {
        if (ms >= RaceConfig.SILENCE_MS) dataGap = true
        if (!onlyIfOver || ms >= RaceConfig.SILENCE_MS) longestSilenceMs = maxOf(longestSilenceMs, ms)
    }

    /** Puts what the engine knows on the track: the exact end of every leg that was completed, and where the rower is now. */
    private fun record() {
        val s = last ?: return
        val completed = if (s.status == RunStatus.FINISHED) course.legs.size else s.blockIndex
        while (legsRecorded < completed) {
            val end = (0..legsRecorded).sumOf { s.blockResults[it].elapsedMs }
            track.add(RacePoint(end.coerceAtLeast(1), legsRecorded, course.legs[legsRecorded].metres.toDouble()))
            legsRecorded++
        }
        if (s.status != RunStatus.FINISHED) track.add(RacePoint(s.totalElapsedMs.coerceAtLeast(1), s.blockIndex, s.blockDistanceM ?: 0.0))
    }

    private fun state(nowMs: Long): RaceState {
        val s = last
        val start = startMs
        val status = when {
            start == null || s == null -> RaceStatus.WAITING
            s.status == RunStatus.FINISHED -> RaceStatus.FINISHED
            stopped -> RaceStatus.STOPPED
            else -> RaceStatus.RUNNING
        }
        val elapsed = if (status == RaceStatus.FINISHED) track.finishMs ?: s!!.totalElapsedMs else if (s == null) 0L else s.totalElapsedMs
        val cum = track.lastCourseMetres.let { if (status == RaceStatus.RUNNING && s != null) course.courseMetres(s.blockIndex, s.blockDistanceM ?: 0.0) else it }
        val leg = if (status == RaceStatus.FINISHED) course.legs.lastIndex else s?.blockIndex ?: 0
        val power = s?.live?.powerW
        val speed = power?.let { RowingPhysics.speedFromPower(it) }?.takeIf { it > 0.0 }
        val projection = if (status == RaceStatus.RUNNING) project(elapsed, cum, leg, speed) else null
        return RaceState(
            status = status,
            elapsedMs = elapsed,
            leg = leg,
            legMetres = cum - course.legStart(leg),
            courseMetres = cum,
            hardMetres = course.hardMetresAt(cum),
            remainingMetres = course.totalMetres - cum,
            remainingHardMetres = course.hardMetres - course.hardMetresAt(cum),
            inEasyLeg = !course.legs[leg].hard && status != RaceStatus.FINISHED,
            legTimesMs = track.legTimesMs(),
            finishMs = track.finishMs,
            scoredMs = track.scoredMs,
            speedMps = speed,
            splitSec = power?.let { Pace.splitFromWatts(it) },
            powerW = power,
            spm = s?.live?.spm,
            projectedFinishMs = projection?.first,
            projectedScoredMs = projection?.second,
            ghostCourseMetres = ghost?.takeIf { start != null }?.courseMetresAt(elapsed),
            ghostGap = ghost?.takeIf { start != null && elapsed > 0 }?.let { RaceGap.between(track, elapsed, it) },
            dataGap = dataGap,
            longestSilenceMs = longestSilenceMs,
            machineMetres = machineMetres,
        )
    }

    /**
     * The expected end: now plus what is left at the speed of the last 250 m averaged with the speed of this moment. A later hard leg is taken at the
     * hard speed so far (or now), a later easy leg at [RaceTrack.EASY_SPEED_FRACTION] of that. Null while there is no speed.
     */
    private fun project(elapsed: Long, cum: Double, leg: Int, speedNow: Double?): Pair<Long, Long>? {
        val ago = track.elapsedAtCourseMetres((cum - RaceConfig.RECENT_METRES).coerceAtLeast(0.0))
        val recent = ago?.takeIf { elapsed - it > 0 && cum > 0 }?.let { (cum - (cum - RaceConfig.RECENT_METRES).coerceAtLeast(0.0)) / ((elapsed - it) / 1000.0) }
        val v = when {
            recent != null && speedNow != null -> (recent + speedNow) / 2
            else -> recent ?: speedNow
        }?.takeIf { it > MIN_PROJECTION_MPS } ?: return null
        val hardSoFar = course.hardMetresAt(cum)
        val hardTimeSoFar = track.hardTimeAt(elapsed)
        val hardSpeed = if (course.legs[leg].hard) v else if (hardSoFar > 0 && hardTimeSoFar > 0) hardSoFar / (hardTimeSoFar / 1000.0) else v
        var rest = 0.0
        var restHard = 0.0
        for (i in leg until course.legs.size) {
            val m = if (i == leg) course.legStart(i + 1) - cum else course.legs[i].metres.toDouble()
            val speed = if (i == leg) v else if (course.legs[i].hard) hardSpeed else hardSpeed * RaceTrack.EASY_SPEED_FRACTION
            val ms = m / speed * 1000
            rest += ms
            if (course.legs[i].hard) restHard += ms
        }
        return (elapsed + rest).toLong() to (hardTimeSoFar + restHard).toLong()
    }

    /** What is kept of this race; for a race that has not started or is still going, what there is so far. */
    fun run(): RaceRun {
        val s = state(last?.totalElapsedMs ?: 0)
        return RaceRun(
            course.id, s.status, s.finishMs, s.scoredMs, s.legTimesMs, track.checkpointsMs(), track.lastCourseMetres, dataGap, machineMetres,
        )
    }

    private companion object {
        const val DEFAULT_ESTIMATE_W = 200
        const val MIN_PROJECTION_MPS = 0.5
    }
}
