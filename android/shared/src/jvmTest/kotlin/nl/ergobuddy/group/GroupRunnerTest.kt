package nl.ergobuddy.group

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.group.RowingStatus
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.WorkoutRunner
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.EngineRunner
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.ui.share.ShareImageData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GroupRunnerTest {
    private var elapsed = 0L
    private val block = Block("a", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(100, 150))
    private val runner = GroupRunner(Workout("x", listOf(block, block.copy(name = "b"))), "groep", null) { elapsed }

    @Test
    fun theTimeIsTheGroupsNotTheMachines() {
        runner.start(0)
        // the machine's own clock says anything
        elapsed = 30_000
        assertEquals(30_000, runner.onSample(WorkoutSample(timeMs = 999_999_999, powerW = 120.0)).totalElapsedMs)
        elapsed = 61_000
        val state = runner.tick(5)
        assertEquals(1, state.blockIndex)
        assertEquals(RunStatus.RUNNING, state.status)
        elapsed = 120_000
        assertEquals(RunStatus.FINISHED, runner.tick(6).status)
    }

    @Test
    fun whoComesInLateIsWhereTheGroupIs() {
        elapsed = 70_000
        assertEquals(1, runner.start(0).blockIndex)
    }

    /** Rows in the target every second from [from] to [to] of the group's time and returns the record. */
    private fun row(runner: WorkoutRunner, from: Long, to: Long): SessionRecord {
        elapsed = from
        var state = runner.start(0)
        for (t in from + 1_000..to step 1_000) {
            elapsed = t
            state = runner.onSample(WorkoutSample(timeMs = t, powerW = 125.0, spm = 24.0, heartRate = 140.0))
        }
        return runner.buildRecord(true, 1_700_000_000_000, state)
    }

    private fun group() = GroupRunner(Workout("x", listOf(block, block.copy(name = "b"))), "groep", null) { elapsed }

    @Test
    fun rowedFromTheStartCountsAsTheSameWorkoutAlone() {
        val alone = row(EngineRunner(Workout("x", listOf(block, block.copy(name = "b"))), "groep", null, EngineConfig(paced = true)), 0, 120_000)
        assertEquals(alone, row(group(), 0, 120_000))
        assertEquals(120, alone.durationSec)
    }

    @Test
    fun aScreenThatComesUpAFewSecondsLateWasThereFromTheStart() {
        val record = row(group(), 4_000, 120_000)
        assertEquals(120, record.durationSec)
        assertEquals(listOf(60, 60), record.blocks.map { it.durationSec })
    }

    @Test
    fun whatWentByBeforeJoiningIsNotRowedAndNotOffTarget() {
        val runner = group()
        val record = row(runner, 90_000, 120_000)
        assertEquals(30, record.durationSec)
        // the first block stays, so that the second keeps its number
        assertEquals(listOf(0, 30), record.blocks.map { it.durationSec })
        assertEquals(null, record.blocks[0].inTargetPct)
        assertEquals(null, record.blocks[0].avgPowerW)
        assertTrue(record.blocks[1].inTargetPct!! >= 85, "${record.blocks[1].inTargetPct}")
        assertEquals(record.blocks[1].inTargetPct, record.timeInTargetPct)
        // the line of the chart starts where the recording does, under the right block
        assertTrue(record.samples.first().tSec <= 1 && record.samples.last().tSec <= 30)
    }

    @Test
    fun standingStillAfterJoiningCountsAsAlways() {
        val runner = group()
        elapsed = 90_000
        runner.start(0)
        elapsed = 120_000
        val state = runner.tick(0)
        assertEquals(30_000, state.blockResults[1].measuredMs)
        assertEquals(0.0, state.blockResults[1].fractionInRange)
    }

    @Test
    fun whatCountsForTheScore() {
        runner.start(0)
        elapsed = 1_000
        val inTarget = (1..10).map { elapsed = it * 500L; runner.onSample(WorkoutSample(timeMs = 0, powerW = 125.0)) }.last()
        assertEquals(RowingStatus.IN_TARGET, rowingStatus(inTarget, connected = true))
        assertEquals(RowingStatus.NO_DATA, rowingStatus(inTarget, connected = false))
        val still = (11..40).map { elapsed = it * 500L; runner.onSample(WorkoutSample(timeMs = 0, powerW = 0.0)) }.last()
        assertEquals(RowingStatus.OFF_TARGET, rowingStatus(still, connected = true))
    }

    /** The share pictures of a group workout are made from the own record, which holds nothing of anybody else. */
    @Test
    fun theOwnRecordMakesTheSharePictures() {
        runner.start(0)
        var state = runner.tick(0)
        for (i in 1..120) {
            elapsed = i * 1_000L
            state = runner.onSample(WorkoutSample(timeMs = 0, powerW = 125.0, spm = 24.0, heartRate = 140.0))
        }
        val record = runner.buildRecord(true, 1_700_000_000_000, state)
        val data = ShareImageData.from(record, "dinsdag 22 december 2026")
        assertEquals("x", data.title)
        assertTrue(data.hasChart && data.hasHeartRate && data.hasBands)
        assertEquals(125, data.avgPowerW)
        assertEquals(2, data.blocks.size)
    }

    /** Two phones that notice a change at different moments start the line at the same moment of the group. */
    @Test
    fun linesEverybodyHearsStartAtTheSameMoment() {
        runner.start(0)
        fun startsAt(type: MotivationType, noticedAt: Long): Long {
            elapsed = noticedAt
            return noticedAt + runner.lineDelayMs(type, runner.tick(0))
        }
        assertEquals(startsAt(MotivationType.BLOCK_START, 60_020), startsAt(MotivationType.BLOCK_START, 60_900))
        assertEquals(61_000, startsAt(MotivationType.BLOCK_START, 60_020))
        val fresh = GroupRunner(Workout("x", listOf(block, block)), "groep", null) { 400 }
        assertEquals(2_100, fresh.lineDelayMs(MotivationType.BLOCK_START, fresh.start(0)))
        assertEquals(58_040, startsAt(MotivationType.COUNTDOWN, 58_002))
        assertEquals(58_040, startsAt(MotivationType.COUNTDOWN, 58_030))
        assertEquals(30_700, startsAt(MotivationType.NEXT_BLOCK_PREVIEW, 30_100))
        // every phone looks on the same quarter seconds of the group
        elapsed = 58_137
        assertEquals(115, runner.untilNextLookMs(250))
        assertEquals(250, EngineRunner(Workout("x", listOf(block))).untilNextLookMs(250))
        // about the own rowing: at once; and the solo workout never waits
        elapsed = 70_123
        assertEquals(0, runner.lineDelayMs(MotivationType.WENT_OUT_OF_RANGE_LOW, runner.tick(0)))
        val solo = EngineRunner(Workout("x", listOf(block)))
        assertEquals(0, solo.lineDelayMs(MotivationType.BLOCK_START, solo.start(0)))
    }

    @Test
    fun theLinesOfTheComingBlockCanBeMadeReady() {
        val lines = VoiceTemplates.of(Language.DUTCH).blockLines(listOf(block, block.copy(name = "Tempo")), 1).map { it.text }
        assertTrue(lines.any { "Blok twee" in it })
        assertTrue(lines.any { it.startsWith("Nog dertig seconden, straks") })
        assertTrue("Twee." in lines)
        assertEquals(emptyList(), VoiceTemplates.of(Language.DUTCH).blockLines(listOf(block), 1))
    }
}
