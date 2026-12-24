package nl.ergobuddy.core.fitness

import nl.ergobuddy.core.workout.BlockKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FitnessMeasurerTest {
    private val work = Part(BlockKind.INTERVAL, 600)

    private fun rejectionOf(w: FitnessWorkout, block: Int = 1) =
        FitnessMeasurer.measure(w).blocks.first { it.blockIndex == block }.rejection

    @Test
    fun aSteadyWorkBlockGivesTheMeansOfMinutesThreeToTen() {
        // heart rate rises in the first 3 minutes of the block, which must not count
        val base = workout(Part(BlockKind.INTERVAL, 720))
        val rising = base.copy(samples = base.samples.map { if (it.tSec in 300 until 480) it.copy(heartRate = 100.0) else it })
        val result = FitnessMeasurer.measure(rising)
        val m = assertNotNull(result.measurement)
        assertEquals(150.0, m.avgPowerW, 1e-9)
        assertEquals(140.0, m.avgHeartRate, 1e-9)
        assertEquals(22.0, m.avgSpm)
        assertEquals(1, m.blockIndex)
        assertEquals(BlockRejection.NOT_A_WORK_BLOCK, result.blocks.first().rejection)
    }

    @Test
    fun onlyTheFirstQualifyingBlockCounts() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 600), Part(BlockKind.INTERVAL, 600, 160.0, 150.0)))
        assertEquals(150.0, result.measurement?.avgPowerW)
        assertEquals(2, result.blocks.size)
    }

    @Test
    fun aLaterBlockIsUsedWhenTheFirstDoesNotQualify() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 600, heart = 110.0), Part(BlockKind.FREE, 600, 160.0, 150.0)))
        assertEquals(2, result.measurement?.blockIndex)
        assertEquals(BlockRejection.HEART_RATE_TOO_LOW, result.blocks[1].rejection)
    }

    @Test
    fun wholeWorkoutsThatNeverCount() {
        fun rejection(w: FitnessWorkout) = FitnessMeasurer.measure(w).also { assertNull(it.measurement) }.workoutRejection
        assertEquals(WorkoutRejection.DEMO, rejection(workout(work, demo = true)))
        assertEquals(WorkoutRejection.TEST_WORKOUT, rejection(workout(work, Part(BlockKind.TEST, 1200))))
        assertEquals(WorkoutRejection.TEST_WORKOUT, rejection(workout(work).copy(ftpTest = true)))
        assertEquals(WorkoutRejection.NO_HEART_RATE_SOURCE, rejection(workout(work, source = HeartRateSource.NONE)))
        assertEquals(WorkoutRejection.NO_MAX_HEART_RATE, rejection(workout(work, maxHr = null)))
        assertEquals(WorkoutRejection.NO_FTP, rejection(workout(work, ftp = 0)))
    }

    @Test
    fun ergometerHeartRateCountsAsItsOwnSource() {
        val m = FitnessMeasurer.measure(workout(work, source = HeartRateSource.ERGOMETER)).measurement
        assertEquals(HeartRateSource.ERGOMETER, m?.heartRateSource)
    }

    @Test
    fun restAndCooldownNeverCount() {
        for (kind in listOf(BlockKind.WARMUP, BlockKind.REST, BlockKind.COOLDOWN)) {
            assertEquals(BlockRejection.NOT_A_WORK_BLOCK, rejectionOf(workout(Part(kind, 600))), kind.name)
        }
    }

    @Test
    fun eachRuleGivesItsReason() {
        assertEquals(BlockRejection.TOO_SHORT, rejectionOf(workout(Part(BlockKind.INTERVAL, 359))))
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, rejectionOf(workout(work, warmupSec = 240)))
        assertEquals(BlockRejection.PAUSED, rejectionOf(workout(work.copy(paused = true))))
        assertEquals(BlockRejection.HEART_RATE_GAPS, rejectionOf(workout(work.copy(heart = null))))
        assertEquals(BlockRejection.POWER_TOO_LOW, rejectionOf(workout(work.copy(power = 119.0))))
        assertEquals(BlockRejection.POWER_TOO_HIGH, rejectionOf(workout(work.copy(power = 191.0))))
        assertEquals(BlockRejection.HEART_RATE_TOO_LOW, rejectionOf(workout(work.copy(heart = 125.0))))
        assertEquals(BlockRejection.HEART_RATE_TOO_HIGH, rejectionOf(workout(work.copy(heart = 163.0))))
    }

    @Test
    fun theBoundsThemselvesAreInside() {
        assertNull(rejectionOf(workout(work.copy(power = 120.0, heart = 126.0))))
        assertNull(rejectionOf(workout(work.copy(power = 190.0, heart = 162.0))))
        assertNull(rejectionOf(workout(Part(BlockKind.INTERVAL, 360))))
    }

    @Test
    fun aHardEarlierBlockSpoilsTheRest() {
        val w = workout(Part(BlockKind.INTERVAL, 60, 200.0), work)
        assertEquals(BlockRejection.HARD_EFFORT_BEFORE, rejectionOf(w, 2))
        assertNull(rejectionOf(workout(Part(BlockKind.INTERVAL, 60, 199.0), work), 2))
    }

    @Test
    fun heartRateMustCoverNearlyTheWholeWindow() {
        val base = workout(work)
        // window = block seconds 180..600 = 420 s; 95 % allows 21 missing seconds, a sample is held for 3 s
        fun missing(seconds: Int) = base.copy(samples = base.samples.map { if (it.tSec in 500 until 500 + seconds) it.copy(heartRate = null) else it })
        assertNull(rejectionOf(missing(20)))
        assertEquals(BlockRejection.HEART_RATE_GAPS, rejectionOf(missing(30)))
    }

    @Test
    fun samplesAtTheWaterRowerRateAreStillComplete() {
        assertNull(rejectionOf(workout(work, sampleEverySec = 2)))
    }

    @Test
    fun unevenPowerIsRefused() {
        val wave = workout(work, power = { t, part -> if (part.kind == BlockKind.INTERVAL && (t / 30) % 2 == 0) 185.0 else if (part.kind == BlockKind.INTERVAL) 135.0 else part.power })
        assertEquals(BlockRejection.UNEVEN_POWER, rejectionOf(wave))
        val small = workout(work, power = { t, part -> if (part.kind == BlockKind.INTERVAL) 150.0 + if (t % 2 == 0) 30 else -30 else part.power })
        assertNull(rejectionOf(small), "variation within 30 s averages out")
    }

    @Test
    fun aRealEnduranceRowQualifiesOnlyUpToAMaximumOfAbout171() {
        // the first real workout: about 120 W at 120 bpm
        val row = Part(BlockKind.INTERVAL, 600, 120.0, 120.0)
        assertNull(rejectionOf(workout(row, ftp = 170, maxHr = 170)))
        for (max in listOf(175, 180, 190)) {
            assertEquals(BlockRejection.HEART_RATE_TOO_LOW, rejectionOf(workout(row, ftp = 170, maxHr = max)), "max $max")
        }
    }
}
