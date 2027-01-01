package nl.ergobuddy.core.session

import nl.ergobuddy.core.language.CanonicalNames
import nl.ergobuddy.core.present.formatRange
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.present.unit
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.FtpTest8
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.BlockResult
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.StrokeFreshness
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState

/**
 * Collects what a [SessionRecord] needs while a workout runs: averages per block and overall (over the samples received while the clock was running),
 * and a 1 Hz series of the engine's smoothed live values. Pure; the caller feeds it the engine state after every sample.
 *
 * Averages are plain means of the received samples (the WaterRower reports at about 0.85 Hz, so this is within a few percent of a time-weighted mean).
 */
class SessionRecorder(
    private val workout: Workout,
    private val workoutId: String? = null,
    private val ftp: EffectiveFtp? = null,
) {
    private class Mean {
        var sum = 0.0
        var n = 0
        fun add(v: Double?) { if (v != null) { sum += v; n++ } }
        fun avg(): Double? = if (n > 0) sum / n else null
    }

    private val blocksPower = List(workout.blocks.size) { Mean() }
    private val blocksHr = List(workout.blocks.size) { Mean() }
    private val blockElapsedMs = LongArray(workout.blocks.size)
    private val power = Mean()
    private val hr = Mean()
    private val spm = Mean()
    private val freshness = StrokeFreshness()
    private val points = mutableListOf<SamplePoint>()
    private var lastSecond = -1

    /** Feed the engine [state] that resulted from [sample]. Only samples with a running clock count. */
    fun onSample(raw: WorkoutSample, state: WorkoutState) {
        val sample = freshness.clean(raw) // values the machine only repeats after the last stroke stay out of the averages
        if (state.status != RunStatus.RUNNING && state.status != RunStatus.FINISHED) return
        val i = state.blockIndex
        blockElapsedMs[i] = maxOf(blockElapsedMs[i], state.blockElapsedMs)
        if (state.status == RunStatus.RUNNING) {
            power.add(sample.powerW); blocksPower[i].add(sample.powerW)
            hr.add(sample.heartRate); blocksHr[i].add(sample.heartRate)
            spm.add(sample.spm)
        }
        // on the clock of what was recorded: without the part of a group workout that went by before this phone took part
        val second = ((state.totalElapsedMs - state.blockResults.sumOf { it.missedMs }) / 1000).toInt()
        if (second > lastSecond && state.status == RunStatus.RUNNING) {
            lastSecond = second
            val live = state.live
            points += SamplePoint(
                second,
                live.powerW?.let(::roundHalfUpInt),
                live.heartRate?.let(::roundHalfUpInt),
                live.spm?.let(::roundHalfUpInt),
                live.splitSec?.let(::roundHalfUpInt),
            )
        }
    }

    /** Builds the record. [blockResults] come from the engine state at the end; [totalMs] is the workout clock. */
    fun build(completed: Boolean, startedAtMs: Long, totalMs: Long, blockResults: List<BlockResult>): SessionRecord {
        val missedMs = blockResults.sumOf { it.missedMs }
        val blocks = workout.blocks.mapIndexed { i, b ->
            val result = blockResults.getOrNull(i)
            BlockRecord(
                index = i,
                name = b.name,
                kind = b.kind,
                // the target the block was really held against: the stand-in power when most of it was (a rower without heart rate)
                targetText = (if (result?.standInDominant == true) result.standInTarget else b.target)?.let { "${formatRange(it)} ${it.metric.unit().label}" } ?: if (b.kind == BlockKind.TEST) CanonicalNames.ALL_OUT_TARGET else "",
                durationSec = rowedSec(i, completed, result),
                inTargetPct = result?.fractionInRange?.let { roundHalfUpInt(it * 100) },
                avgPowerW = blocksPower[i].avg()?.let(::roundHalfUpInt),
                avgHeartRate = blocksHr[i].avg()?.let(::roundHalfUpInt),
            )
            // a block that went by before this phone took part stays in the list, as not rowed, so that the others keep their number
        }.filter { it.durationSec > 0 || (blockResults.getOrNull(it.index)?.missedMs ?: 0) > 0 }
        val targeted = blockResults.filter { workout.blocks[it.blockIndex].target != null }
        val measured = targeted.sumOf { it.measuredMs }
        val inTarget = if (measured > 0) roundHalfUpInt(targeted.sumOf { it.inRangeMs } * 100.0 / measured) else null
        // computed from watts by the engine; the machine's own distance is not used
        val distance = if (power.n > 0) roundHalfUpInt(blockResults.sumOf { it.distanceM }) else null
        return SessionRecord(
            workoutId = workoutId,
            workoutName = workout.name,
            startedAtMs = startedAtMs,
            durationSec = ((totalMs - missedMs) / 1000).toInt(),
            distanceM = distance,
            avgPowerW = power.avg()?.let(::roundHalfUpInt),
            avgHeartRate = hr.avg()?.let(::roundHalfUpInt),
            avgSplitSec = power.avg()?.let { Pace.splitSec(it) }, // split of the average power (same conversion as live)
            avgSpm = spm.avg()?.let(::roundHalfUpInt),
            timeInTargetPct = inTarget,
            ftpUsedW = ftp?.value,
            ftpEstimated = ftp?.estimated ?: false,
            completed = completed,
            ftpCandidateW = ftpCandidate(completed, blockResults),
            blocks = blocks,
            samples = points.toList(),
        )
    }

    /**
     * Seconds rowed in a block: the planned duration of a time block in a completed workout (the clock only runs while rowing), else what the last
     * sample showed. A distance block has no planned duration: the engine's clock is the result.
     */
    private fun rowedSec(i: Int, completed: Boolean, result: BlockResult?): Int = when {
        result != null && result.missedMs > 0 -> (result.elapsedMs / 1000.0).let(::roundHalfUpInt)
        workout.blocks[i].distanceM != null -> ((result?.elapsedMs ?: blockElapsedMs[i]) / 1000.0).let(::roundHalfUpInt)
        completed -> workout.blocks[i].durationSec
        else -> (blockElapsedMs[i] / 1000).toInt()
    }

    private fun ftpCandidate(completed: Boolean, blockResults: List<BlockResult>): Int? {
        if (workoutId == FtpTest.EIGHT_MIN_ID) {
            // two blocks of 8 minutes, both valid or no result
            val both = workout.blocks.indices.filter { workout.blocks[it].kind == BlockKind.TEST && workout.blocks[it].distanceM == null }
            if (both.size != 2) return null
            val blocks = both.map { FtpTest8.Block(rowedSec(it, completed, blockResults.getOrNull(it)), blocksPower[it].avg()) }
            return FtpTest8.evaluate(blocks[0], blocks[1])?.ftpW
        }
        // only the FTP test gives an FTP: a distance test (2000 m for time) is no 20 minute test
        val i = workout.blocks.indexOfFirst { it.kind == BlockKind.TEST && it.distanceM == null }
        if (i < 0) return null
        return FtpTest.evaluate(rowedSec(i, completed, blockResults.getOrNull(i)), blocksPower[i].avg())?.ftpW
    }
}
