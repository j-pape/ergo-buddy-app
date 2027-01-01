package nl.ergobuddy.core.race

import nl.ergobuddy.core.language.CanonicalNames
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutSample

/** The names a race goes by in what is stored and sent to the website, as the website shows them. */
object RaceNames {
    fun workoutId(course: RaceCourse) = "race-${course.id}"

    /** `Race 500 m`, `Race 1 km`, `Race 2 km`, `Race 6 km`, `Broken 2k`. */
    fun sessionName(course: RaceCourse): String = when (course.id) {
        "500" -> "Race 500 m"
        "1000" -> "Race 1 km"
        "2000" -> "Race 2 km"
        "6000" -> "Race 6 km"
        else -> "Broken 2k"
    }

    fun isRace(workoutId: String?): Boolean = workoutId != null && workoutId.startsWith("race-") && RaceCourse.byId(workoutId.removePrefix("race-")) != null
}

/** A suggestion for a target time, from the FTP: a share of it per course. */
object RaceTargets {
    /** 500 m 170 %, 1 km 130 %, 2 km 115 %, 6 km 100 %, broken 2k 110 % of the FTP. */
    fun percentOfFtp(course: RaceCourse): Int = when (course.id) {
        "500" -> 170
        "1000" -> 130
        "2000" -> 115
        "6000" -> 100
        else -> 110
    }

    /** The power of the suggestion in watts; null without FTP. */
    fun suggestedWatts(course: RaceCourse, ftpW: Int?): Int? = ftpW?.takeIf { it > 0 }?.let { roundHalfUpInt(it * percentOfFtp(course) / 100.0) }

    /** The time that counts (the hard legs) at that power, to the whole second. */
    fun suggestedMs(course: RaceCourse, ftpW: Int?): Long? {
        val watts = suggestedWatts(course, ftpW) ?: return null
        return msAtWatts(course, watts)
    }

    fun msAtWatts(course: RaceCourse, watts: Int): Long {
        val seconds = course.hardMetres / RowingPhysics.speedFromPower(watts.toDouble())
        return roundHalfUpInt(seconds) * 1000L
    }

    /** The average split over the hard parts for a time that counts, in whole seconds per 500 m. */
    fun splitSec(course: RaceCourse, scoredMs: Long): Int = roundHalfUpInt(scoredMs / 1000.0 / course.hardMetres * 500)

    /** The average power over the hard parts for a time that counts. */
    fun watts(course: RaceCourse, scoredMs: Long): Int {
        val v = course.hardMetres / (scoredMs / 1000.0)
        return roundHalfUpInt(2.80 * v * v * v)
    }
}

/** What a rower has seen of the trend in the gap: metres gained or lost per 10 s, from the gap of the last seconds. */
class GapTrend(private val windowMs: Long = 10_000) {
    private val points = ArrayList<Pair<Long, Double>>()

    fun add(elapsedMs: Long, gapMetres: Double?) {
        if (gapMetres == null) return
        points += elapsedMs to gapMetres
        while (points.size > 1 && elapsedMs - points[1].first >= windowMs) points.removeAt(0)
    }

    /** Metres per 10 s, positive = gaining; null before there are 5 s to look back on. */
    fun metresPer10s(): Double? {
        val last = points.lastOrNull() ?: return null
        val first = points.first()
        val span = last.first - first.first
        if (span < 5_000) return null
        return (last.second - first.second) / span * 10_000
    }
}

/**
 * Makes the stored session of a race from the engine's states: the legs as blocks (hard INTERVAL, easy REST, no target text), the 1 Hz series, the
 * averages. No target, so no in-target percentage, no FTP candidate. The race itself goes into `game`.
 */
class RaceRecorder(private val course: RaceCourse) {
    private val workout = Workout(
        RaceNames.sessionName(course),
        course.legs.mapIndexed { i, leg ->
            Block(
                legName(i), if (leg.hard) BlockKind.INTERVAL else BlockKind.REST, BlockDuration.Distance(leg.metres, DEFAULT_ESTIMATE_W),
            )
        },
    )
    private val recorder = SessionRecorder(workout, RaceNames.workoutId(course), ftp = null)

    private fun legName(i: Int): String {
        val leg = course.legs[i]
        return if (!course.isBroken) RaceNames.sessionName(course) else "${leg.metres} m ${if (leg.hard) CanonicalNames.LEG_HARD else CanonicalNames.LEG_EASY}"
    }

    fun onSample(sample: WorkoutSample, engine: RaceEngine) {
        val state = engine.engineState ?: return
        recorder.onSample(sample, state)
    }

    /** The record; null when nothing was rowed. [game] has the race result. */
    fun build(engine: RaceEngine, startedAtMs: Long, source: RecordingSource?, game: RaceGame): SessionRecord? {
        val state = engine.engineState ?: return null
        if (state.totalElapsedMs <= 0) return null
        return recorder.build(game.complete, startedAtMs, state.totalElapsedMs, state.blockResults).copy(source = source, game = game.toRecord())
    }

    private companion object {
        const val DEFAULT_ESTIMATE_W = 200
    }
}

/** The averages the result screen shows: the split of the average power, as everywhere in the app. */
fun SessionRecord.averageSplitSec(): Int? = avgPowerW?.let { Pace.splitSec(it.toDouble()) }
