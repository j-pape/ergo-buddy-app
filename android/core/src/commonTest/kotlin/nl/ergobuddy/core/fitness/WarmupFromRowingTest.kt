package nl.ergobuddy.core.fitness

import nl.ergobuddy.core.group.groupVersion
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Rowing in earlier blocks is warm-up too (a group workout has no warm-up block), in seconds really rowed. */
class WarmupFromRowingTest {
    private val ftp = 200
    private val ctx = ResolveContext(EffectiveFtp(ftp, false), HeartRateZones(maxHr = 180))

    /** The workout as somebody rowed it steadily at 75 % of FTP and 140 bpm (a rest at 40 W), sampled each second, starting at second [from] of the plan. */
    private fun rowed(workout: Workout, from: Int = 0, strap: Boolean = true): FitnessWorkout {
        val blocks = ArrayList<FitnessBlock>()
        val samples = ArrayList<FitnessSample>()
        var plan = 0
        var clock = 0
        for (b in workout.blocks) {
            val sec = b.durationSec
            // the part before [from] was not rowed: it is not in the record, like a group workout joined late
            val rowedSec = (plan + sec - maxOf(plan, from)).coerceIn(0, sec)
            blocks += FitnessBlock(b.kind, clock, clock + rowedSec)
            val power = if (b.kind == BlockKind.REST) 40.0 else ftp * 0.75
            for (t in clock until clock + rowedSec) samples += FitnessSample(t, power, if (strap) 140.0 else null, 22.0)
            clock += rowedSec
            plan += sec
        }
        return FitnessWorkout(0, "waterrower", if (strap) HeartRateSource.STRAP else HeartRateSource.NONE, false, ftp, 180, 60, blocks, samples)
    }

    private fun first(w: FitnessWorkout) = FitnessMeasurer.measure(w).measurement?.blockIndex

    private val library get() = WorkoutLibrary.all.filterNot { it.openEnded }.map { it to it.resolve(ctx) }

    /** Which block of each library workout gives the measurement when rowed whole, as the measurer did before blocks without warm-up could count (copied from that version). */
    private val solo: Map<String, Int?> = mapOf(
        "duurtraining-3x10" to 1,
        "rustig-duur-30" to 1,
        "duur-45" to 1,
        "lange-duur-60" to 1,
        "tempotraining-4x6" to 1,
        "drempel-3x8" to 1,
        "drempel-2x15" to 1,
        "pyramide-4x4" to 7,
        "interval-6x3" to null,
        "over-unders-4x5" to null,
        "interval-10x1" to null,
        "sprint-8x30" to null,
        "sprint-10x20" to null,
        "tabata-roeien" to null,
        "herstelroeien-20" to 1,
        "losroeien-15" to null,
        "duur-25" to 1,
        "duur-30-tempowissels" to null,
        "techniek-laag-tempo" to null,
        "tempopiramide" to null,
        "tempokameel" to null,
        "duur-40-tempowissels" to null,
        "duur-2x20" to 1,
        "duur-55-versnellingen" to null,
        "duur-70-tempoblokken" to 1,
        "duur-3x20" to 1,
        "lange-duur-75" to 1,
        "lange-duur-90" to 1,
        "kennismaking-tempo-3x4" to null,
        "rustig-tempo-3x5" to null,
        "drempel-2x8" to 1,
        "drempel-4x5" to null,
        "drempel-3x12" to 1,
        "drempel-3x15" to 1,
        "interval-5x2" to null,
        "interval-8x1" to null,
        "korte-piramide-1-2-3-2-1" to null,
        "interval-5x4" to null,
        "2km-voorbereiding" to null,
        "over-unders-5x6" to null,
        "ladder-1-5-1" to null,
        "duurinterval-3x6" to 1,
        "duurinterval-5x5" to null,
        "duurinterval-6x6" to 1,
        "duurinterval-3x15" to 1,
        "duurinterval-2x10" to 1,
        "duurinterval-4x5" to null,
        "rustige-piramide-4-6-4" to 3,
        "slagtempo-ladder-18-22" to null,
        "duur-30-versnellingen" to null,
        "drempel-3x6" to 1,
        "drempel-4x4" to null,
        "drempel-2x10" to 1,
        "hiit-15-15" to null,
        "hiit-20-40-60" to null,
        "hiit-40-20" to null,
        "hiit-30-30" to null,
        "noorse-4x4" to null,
        "afstand-8x500" to null,
        "afstand-5x1000" to null,
        "afstand-3x2000" to 1,
        "ladder-250-1000" to null,
        "2000m-op-tijd" to null,
        "afstand-5km" to 1,
        "afstand-10km" to 1,
        "ftp-test-20" to null,
        "ftp-test-8" to null,
        "lang-blok-20" to null,
        "lang-blok-25" to null,
        "lang-blok-30" to null,
        "lang-blok-35" to null,
        "lang-blok-40" to null,
        "lang-blok-45" to null,
        "lang-blok-50" to null,
        "lang-blok-55" to null,
        "lang-blok-60" to null,
        "kracht-4x4" to null,
        "kracht-5x5" to null,
        "kracht-4x8" to 1,
        "kracht-3x12" to 1
    )

    /** The same for the group version of each workout (no warm-up, no cool-down, no leading or trailing rest). */
    private val group: Map<String, Int?> = mapOf(
        "duurtraining-3x10" to 2,
        "rustig-duur-30" to null,
        "duur-45" to null,
        "lange-duur-60" to null,
        "tempotraining-4x6" to 2,
        "drempel-3x8" to 2,
        "drempel-2x15" to 2,
        "pyramide-4x4" to 6,
        "interval-6x3" to null,
        "over-unders-4x5" to null,
        "interval-10x1" to null,
        "sprint-8x30" to null,
        "sprint-10x20" to null,
        "tabata-roeien" to null,
        "herstelroeien-20" to null,
        "losroeien-15" to null,
        "duur-25" to null,
        "duur-30-tempowissels" to null,
        "techniek-laag-tempo" to null,
        "tempopiramide" to null,
        "tempokameel" to null,
        "duur-40-tempowissels" to null,
        "duur-2x20" to 2,
        "duur-55-versnellingen" to null,
        "duur-70-tempoblokken" to 2,
        "duur-3x20" to 2,
        "lange-duur-75" to null,
        "lange-duur-90" to null,
        "kennismaking-tempo-3x4" to null,
        "rustig-tempo-3x5" to null,
        "drempel-2x8" to 2,
        "drempel-4x5" to null,
        "drempel-3x12" to 2,
        "drempel-3x15" to 2,
        "interval-5x2" to null,
        "interval-8x1" to null,
        "korte-piramide-1-2-3-2-1" to null,
        "interval-5x4" to null,
        "2km-voorbereiding" to null,
        "over-unders-5x6" to null,
        "ladder-1-5-1" to null,
        "duurinterval-3x6" to 2,
        "duurinterval-5x5" to null,
        "duurinterval-6x6" to 2,
        "duurinterval-3x15" to 2,
        "duurinterval-2x10" to 2,
        "duurinterval-4x5" to null,
        "rustige-piramide-4-6-4" to null,
        "slagtempo-ladder-18-22" to null,
        "duur-30-versnellingen" to null,
        "drempel-3x6" to 2,
        "drempel-4x4" to null,
        "drempel-2x10" to 2,
        "hiit-15-15" to null,
        "hiit-20-40-60" to null,
        "hiit-40-20" to null,
        "hiit-30-30" to null,
        "noorse-4x4" to null,
        "afstand-8x500" to null,
        "afstand-5x1000" to null,
        "afstand-3x2000" to 2,
        "ladder-250-1000" to null,
        "2000m-op-tijd" to null,
        "afstand-5km" to null,
        "afstand-10km" to null,
        "ftp-test-20" to null,
        "ftp-test-8" to null,
        "lang-blok-20" to null,
        "lang-blok-25" to null,
        "lang-blok-30" to null,
        "lang-blok-35" to null,
        "lang-blok-40" to 2,
        "lang-blok-45" to 2,
        "lang-blok-50" to 2,
        "lang-blok-55" to 2,
        "lang-blok-60" to 2,
        "kracht-4x4" to null,
        "kracht-5x5" to null,
        "kracht-4x8" to 2,
        "kracht-3x12" to 2
    )

    /** The workouts whose second half now counts although they never did: 4 minutes of warm-up and a first block rowed give the 5 minutes. */
    private val newlyCounting = setOf("lang-blok-40", "lang-blok-45", "lang-blok-50", "lang-blok-55", "lang-blok-60")

    @Test fun everySoloWorkoutOfTheLibraryGivesWhatItGaveBefore() {
        for ((t, w) in library) {
            val expected = if (t.id in newlyCounting) 3 else solo.getValue(t.id)
            assertEquals(expected, first(rowed(w)), t.id)
        }
        assertEquals(solo.keys, library.map { it.first.id }.toSet(), "the table covers the whole library")
    }

    @Test fun theGroupVersionOfEveryWorkoutCountsFromItsFirstBlockWithRowingBefore() {
        for ((t, w) in library) assertEquals(group.getValue(t.id), w.groupVersion()?.let { first(rowed(it)) }, t.id)
        assertEquals(group.keys, library.map { it.first.id }.toSet())
    }

    @Test fun duurtraining3x10AsAGroupCountsFromTheSecondBlock() {
        val w = WorkoutLibrary.all.first { it.id == "duurtraining-3x10" }.resolve(ctx).groupVersion()!!
        val result = FitnessMeasurer.measure(rowed(w))
        assertEquals(listOf(BlockRejection.NOT_ENOUGH_WARMUP, BlockRejection.NOT_A_WORK_BLOCK, null), result.blocks.map { it.rejection })
        assertEquals(2, result.measurement?.blockIndex)
    }

    @Test fun joiningLateOnlyCountsWhatWasRowed() {
        val w = WorkoutLibrary.all.first { it.id == "duurtraining-3x10" }.resolve(ctx).groupVersion()!!
        // 7 minutes late: 3 minutes of the first block, then the second has only 3 minutes before it
        val late = FitnessMeasurer.measure(rowed(w, from = 7 * 60))
        assertEquals(BlockRejection.TOO_SHORT, late.blocks[0].rejection)
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, late.blocks[2].rejection)
        assertEquals(4, late.measurement?.blockIndex)
        // after the whole first block and its rest: nothing rowed before the second block, but the first block that follows it
        val later = FitnessMeasurer.measure(rowed(w, from = 12 * 60))
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, later.blocks[2].rejection)
        assertEquals(4, later.measurement?.blockIndex)
    }

    private val interval = Part(BlockKind.INTERVAL, 600)

    @Test fun aSingleLongBlockWithNothingBeforeItDoesNotCount() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 1800), warmupSec = 0))
        assertNull(result.measurement)
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, result.blocks.last().rejection)
    }

    @Test fun aLongRestIsNoWarmUp() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.REST, 900, 40.0, 100.0), interval, warmupSec = 0))
        assertNull(result.measurement)
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, result.blocks.last().rejection)
    }

    @Test fun standingStillIsNoWarmUp() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 600, 0.0, 100.0), interval, warmupSec = 0))
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, result.blocks.last().rejection)
    }

    @Test fun aHardBlockBeforeStillRulesTheNextOneOut() {
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 600, 215.0, 150.0), interval, warmupSec = 0))
        assertEquals(BlockRejection.HARD_EFFORT_BEFORE, result.blocks.last().rejection)
        assertNull(result.measurement)
    }

    @Test fun anEarlierWorkBlockAddsToAShortWarmUp() {
        // 4 minutes of warm-up and 2 minutes rowed: 6 minutes
        val result = FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 120, 130.0, 130.0), interval, warmupSec = 240))
        assertEquals(2, result.measurement?.blockIndex)
        assertEquals(BlockRejection.NOT_ENOUGH_WARMUP, FitnessMeasurer.measure(workout(Part(BlockKind.INTERVAL, 50, 130.0, 130.0), interval, warmupSec = 240)).blocks.last().rejection)
    }

    @Test fun aWarmUpBlockCountsForItsLengthAsBefore() {
        // even without any power in it (the stored length is what counts, as it always did)
        val w = workout(interval)
        val noData = w.copy(samples = w.samples.filter { it.tSec >= 300 })
        assertEquals(1, FitnessMeasurer.measure(noData).measurement?.blockIndex)
    }
}
