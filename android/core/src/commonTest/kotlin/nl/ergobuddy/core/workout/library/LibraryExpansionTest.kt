package nl.ergobuddy.core.workout.library

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryExpansionTest {
    private val ctx = ResolveContext(EffectiveFtp(200, false), HeartRateZones(185))

    /** Total time in seconds, warm-up and cool-down included, of every time-based workout added with the expansion. */
    private val totals = mapOf(
        "kennismaking-tempo-3x4" to 24 * 60, "rustig-tempo-3x5" to 30 * 60, "duur-30-tempowissels" to 30 * 60,
        "drempel-2x8" to 30 * 60, "interval-5x2" to 30 * 60, "interval-8x1" to 27 * 60, "korte-piramide-1-2-3-2-1" to 26 * 60,
        "techniek-laag-tempo" to 28 * 60, "duur-25" to 25 * 60,
        "tempopiramide" to 34 * 60, "tempokameel" to 35 * 60, "drempel-4x5" to 41 * 60, "interval-5x4" to 45 * 60,
        "duur-40-tempowissels" to 40 * 60, "2km-voorbereiding" to 38 * 60,
        "duur-2x20" to 52 * 60, "drempel-3x12" to 57 * 60, "over-unders-5x6" to 55 * 60, "ladder-1-5-1" to 50 * 60,
        "duur-55-versnellingen" to 55 * 60,
        "lange-duur-75" to 75 * 60, "lange-duur-90" to 90 * 60, "duur-3x20" to 77 * 60, "drempel-3x15" to 68 * 60,
        "duur-70-tempoblokken" to 70 * 60,
        "duurinterval-3x6" to 30 * 60, "duurinterval-5x5" to 41 * 60, "duurinterval-6x6" to 54 * 60, "duurinterval-3x15" to 62 * 60,
        "duurinterval-2x10" to 30 * 60, "duurinterval-4x5" to 30 * 60, "rustige-piramide-4-6-4" to 28 * 60,
        "slagtempo-ladder-18-22" to 28 * 60, "duur-30-versnellingen" to 30 * 60, "drempel-3x6" to 30 * 60, "drempel-4x4" to 30 * 60,
        "drempel-2x10" to 30 * 60,
        "hiit-15-15" to 28 * 60, "hiit-20-40-60" to 28 * 60, "hiit-40-20" to 35 * 60, "hiit-30-30" to 38 * 60, "noorse-4x4" to 40 * 60,
    )

    @Test
    fun totalTimesAreExact() {
        assertEquals(totals, totals.keys.associateWith { WorkoutLibrary.byId(it)!!.totalDurationSec })
    }

    @Test
    fun theDurationBracketsOfTheRequestHold() {
        fun within(ids: List<String>, range: IntRange) = ids.forEach {
            val sec = WorkoutLibrary.byId(it)!!.resolve(ctx).totalDurationSec
            assertTrue(sec in range, "$it: $sec s")
        }
        within(listOf("drempel-2x8", "interval-5x2", "interval-8x1", "korte-piramide-1-2-3-2-1", "techniek-laag-tempo", "duur-25"), 0..1800)
        within(listOf("tempopiramide", "tempokameel", "drempel-4x5", "interval-5x4", "duur-40-tempowissels", "2km-voorbereiding"), 1801..2700)
        within(listOf("duur-2x20", "drempel-3x12", "over-unders-5x6", "ladder-1-5-1", "duur-55-versnellingen"), 2701..3600)
        within(listOf("lange-duur-75", "lange-duur-90", "duur-3x20", "drempel-3x15", "duur-70-tempoblokken"), 3601..5400)
    }

    @Test
    fun distanceWorkoutsAreMetresWithAnEstimateFromTheFtp() {
        val distance = WorkoutLibrary.byCategory(WorkoutCategory.AFSTAND)
        assertEquals(
            listOf(4000, 5000, 6000, 4000, 2000, 5000, 10000),
            distance.map { t -> t.blocks.sumOf { it.distanceM ?: 0 } },
        )
        for (t in distance) {
            assertTrue(t.isDistanceBased, t.id)
            val slow = t.resolve(ResolveContext(EffectiveFtp(100, true), HeartRateZones(185)))
            val fast = t.resolve(ResolveContext(EffectiveFtp(300, false), HeartRateZones(185)))
            assertTrue(slow.isDurationEstimated && slow.totalDurationSec > fast.totalDurationSec, t.id)
        }
        assertFalse(WorkoutLibrary.duur25.resolve(ctx).isDurationEstimated)
    }

    @Test
    fun twoThousandMetresForTimeIsEstimatedAtAboveFtpAndHasNoTarget() {
        val block = WorkoutLibrary.tijdrit2000.resolve(ctx).blocks.single { it.kind == BlockKind.TEST }
        assertEquals(null, block.target)
        assertEquals(230, block.estimateW) // 115 % of 200 W
        assertTrue(block.durationSec in 440..470, "${block.durationSec} s")
    }

    @Test
    fun tempoPyramidAndCamelHaveTheRequestedStrokeRates() {
        fun rates(id: String) = WorkoutLibrary.byId(id)!!.resolve(ctx).blocks.mapNotNull { it.target as? Target.StrokeRate }
        assertEquals(listOf(18, 20, 22, 24, 22, 20, 18).map { Target.StrokeRate(it - 1, it + 1) }, rates("tempopiramide"))
        assertEquals(listOf(18, 20, 22, 24, 22, 20, 22, 24, 22, 20, 18).map { Target.StrokeRate(it - 1, it + 1) }, rates("tempokameel"))
        assertTrue(WorkoutLibrary.tempopiramide.blocks.filter { it.kind == BlockKind.INTERVAL }.all { it.durationSec == 180 })
        assertTrue(WorkoutLibrary.tempokameel.blocks.filter { it.kind == BlockKind.INTERVAL }.all { it.durationSec == 120 })
        assertEquals(PrimaryTarget.STROKE_RATE, WorkoutLibrary.tempopiramide.primaryTarget)
    }

    @Test
    fun onlyTheNewFastSeriesAskForShortCues() {
        val short = WorkoutLibrary.all.filter { t -> t.blocks.any { it.shortCues } }.map { it.id }
        assertEquals(listOf("hiit-15-15", "hiit-20-40-60", "hiit-40-20", "hiit-30-30"), short)
        for (id in short) for (b in WorkoutLibrary.byId(id)!!.blocks.filter { it.shortCues }) assertTrue(b.durationSec in 15..60, id)
    }

    @Test
    fun theDurationRangesDoNotOverlapAndMeetAtTheBoundaries() {
        // the lower end is excluded, the upper end included
        assertTrue(DurationFilter.UP_TO_30.accepts(1800))
        assertFalse(DurationFilter.UP_TO_30.accepts(1801))
        assertFalse(DurationFilter.FROM_30_TO_45.accepts(1800))
        assertTrue(DurationFilter.FROM_30_TO_45.accepts(1801))
        assertTrue(DurationFilter.FROM_30_TO_45.accepts(2700))
        assertFalse(DurationFilter.FROM_30_TO_45.accepts(2701))
        assertFalse(DurationFilter.FROM_45_TO_60.accepts(2700))
        assertTrue(DurationFilter.FROM_45_TO_60.accepts(2701))
        assertTrue(DurationFilter.FROM_45_TO_60.accepts(3600))
        assertFalse(DurationFilter.FROM_45_TO_60.accepts(3601))
        assertFalse(DurationFilter.OVER_60.accepts(3600))
        assertTrue(DurationFilter.OVER_60.accepts(3601))
        assertTrue(DurationFilter.ALL.accepts(0) && DurationFilter.ALL.accepts(10_000))
        // every duration is in exactly one range, and 45 minutes is not "up to 30"
        for (sec in 0..20_000) assertEquals(1, DurationFilter.RANGES.count { it.accepts(sec) }, "$sec s")
        assertFalse(DurationFilter.RANGES.first { it.accepts(2000) }.accepts(1000))
    }

    @Test
    fun everyLibraryWorkoutIsInExactlyOneRange() {
        for (workout in WorkoutLibrary.all) {
            val inRanges = DurationFilter.RANGES.filter { it.accepts(workout.totalDurationSec) }
            assertEquals(1, inRanges.size, "${workout.id}: ${workout.totalDurationSec} s")
        }
        // together the four options show every workout once
        val shown = DurationFilter.RANGES.flatMap { f -> WorkoutLibrary.all.filter { f.accepts(it.totalDurationSec) }.map { it.id } }
        assertEquals(WorkoutLibrary.all.map { it.id }.sorted(), shown.sorted())
    }
}
