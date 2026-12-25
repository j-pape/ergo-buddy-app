package nl.ergobuddy.group

import nl.ergobuddy.core.group.RowingStatus
import nl.ergobuddy.core.group.groupVersion
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Pyramide 4×4 in a group, one phone with and one without heart rate: the last block is a heart rate range, and both get a score. */
class GroupWithoutHeartRateTest {
    private val ftp = EffectiveFtp(200, false)
    private val workout = WorkoutLibrary.pyramide4x4.resolve(ResolveContext(ftp, HeartRateZones(maxHr = 185))).groupVersion()!!
    private var elapsed = 0L
    private val withHr = GroupRunner(workout, "pyramide-4x4", ftp) { elapsed }
    private val withoutHr = GroupRunner(workout, "pyramide-4x4", ftp) { elapsed }
    private val lastIndex = workout.blocks.lastIndex

    /** Rows every second of the group's time. Both row the middle of what is asked; the first also has a heart rate strap. */
    private fun rowAll(): Pair<WorkoutState, WorkoutState> {
        var a = withHr.start(0)
        var b = withoutHr.start(0)
        val seen = ArrayList<Pair<RowingStatus, RowingStatus>>()
        for (t in 1_000..workout.blocks.sumOf { it.durationSec } * 1000L step 1_000) {
            elapsed = t
            // the strap sends all the time, the middle of the zone of the last block
            val hr = (workout.blocks[lastIndex].target as Target.HeartRate).let { (it.minBpm + it.maxBpm) / 2.0 }
            // the power of the phone without heart rate: the middle of what its own block asks (the stand-in in the last block)
            val bTarget = b.block.target
            val power = when (bTarget) {
                is Target.Power -> (bTarget.minW + bTarget.maxW) / 2.0
                is Target.Split -> nl.ergobuddy.core.sim.RowingPhysics.powerFromSplit((bTarget.fastestSec + bTarget.slowestSec) / 2.0)
                else -> 120.0
            }
            val powerA = when (val ta = a.block.target) {
                is Target.Power -> (ta.minW + ta.maxW) / 2.0
                is Target.Split -> nl.ergobuddy.core.sim.RowingPhysics.powerFromSplit((ta.fastestSec + ta.slowestSec) / 2.0)
                else -> 140.0
            }
            a = withHr.onSample(WorkoutSample(timeMs = t, powerW = powerA, spm = 24.0, heartRate = hr))
            b = withoutHr.onSample(WorkoutSample(timeMs = t, powerW = power, spm = 24.0, heartRate = null))
            if (a.blockIndex == lastIndex && a.blockElapsedMs > 20_000 && a.blockElapsedMs < 300_000) seen += rowingStatus(a, true) to rowingStatus(b, true)
        }
        // the last block: both are "in the target" for most of it
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.count { it.first == RowingStatus.IN_TARGET } > seen.size * 8 / 10, "phone with heart rate")
        assertTrue(seen.count { it.second == RowingStatus.IN_TARGET } > seen.size * 8 / 10, "phone without heart rate")
        return a to b
    }

    @Test fun bothPhonesGetAScoreInTheLastBlockAndTheOneWithoutHeartRateRowsPower() {
        val (a, b) = rowAll()
        assertEquals(TargetMetric.HEART_RATE, a.block.target!!.metric)
        assertEquals(TargetMetric.POWER, b.block.target!!.metric)
        assertEquals(workout.blocks[lastIndex].heartRateStandIn, b.block.target)
        val ra = a.blockResults[lastIndex]
        val rb = b.blockResults[lastIndex]
        assertTrue(ra.measuredMs > 0 && rb.measuredMs > 0)
        assertTrue(ra.inRangeMs * 100 / ra.measuredMs >= 80)
        assertTrue(rb.inRangeMs * 100 / rb.measuredMs >= 80)
        assertTrue(rb.standInDominant && !ra.standInDominant)
        // the record of the phone without heart rate says what it was held against
        val record = withoutHr.buildRecord(true, 1_700_000_000_000, b)
        val last = record.blocks.last()
        assertTrue(last.targetText.endsWith("W"), last.targetText)
        assertNotNull(last.inTargetPct)
        assertTrue(last.inTargetPct!! >= 80)
        assertTrue(withHr.buildRecord(true, 1_700_000_000_000, a).blocks.last().targetText.endsWith("bpm"))
    }
}
