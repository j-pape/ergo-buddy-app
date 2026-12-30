package nl.ergobuddy.core.workout.library

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResolveTest {
    private fun ctx(ftp: Int, estimated: Boolean = false, hr: HeartRateZones = HeartRateZones(185)) = ResolveContext(EffectiveFtp(ftp, estimated), hr)

    @Test
    fun powerPercentFtpRoundsToFiveWatts() {
        // 200 W: 95 % = 190, 102 % = 204 -> 205
        assertEquals(Target.Power(190, 205), TargetSpec.PowerPctFtp(95, 102).resolve(ctx(200)))
        // 143 W: 90 % = 128.7 -> 130, 100 % = 143 -> 145
        assertEquals(Target.Power(130, 145), TargetSpec.PowerPctFtp(90, 100).resolve(ctx(143)))
    }

    @Test
    fun estimatedAndRealFtpResolveTheSame() {
        val spec = TargetSpec.PowerPctFtp(90, 100)
        assertEquals(spec.resolve(ctx(150, estimated = true)), spec.resolve(ctx(150, estimated = false)))
        assertEquals(Target.Power(135, 150), spec.resolve(ctx(150, estimated = true)))
    }

    @Test
    fun aNarrowRangeIsWidenedToOneStep() {
        val t = TargetSpec.PowerPctFtp(100, 101).resolve(ctx(100)) as Target.Power
        assertTrue(t.maxW > t.minW)
    }

    @Test
    fun splitFromFtpIsFasterForMorePercent() {
        val t = TargetSpec.SplitPctFtp(85, 95).resolve(ctx(200)) as Target.Split
        assertTrue(t.fastestSec < t.slowestSec)
        // 85 % of 200 W = 170 W: 500 * (2.8 / 170)^(1/3) = 127.1 s; 95 % = 190 W: 122.1 s
        assertEquals(123, t.fastestSec)
        assertEquals(127, t.slowestSec)
    }

    @Test
    fun heartRateZoneUsesTheUsersZones() {
        // max 185: Z2 = 111..129, Z3 = 130..147, Z5 = 167..max
        assertEquals(Target.HeartRate(111, 129), TargetSpec.HeartRateZone(2).resolve(ctx(200)))
        assertEquals(Target.HeartRate(111, 147), TargetSpec.HeartRateZone(2, 3).resolve(ctx(200)))
        assertEquals(Target.HeartRate(167, 185), TargetSpec.HeartRateZone(5).resolve(ctx(200)))
    }

    @Test
    fun heartRateZonesWithKarvonen() {
        val karvonen = HeartRateZones(185, restHr = 55) // 133, 146, 159, 172
        assertEquals(Target.HeartRate(133, 145), TargetSpec.HeartRateZone(2).resolve(ctx(200, hr = karvonen)))
    }

    @Test
    fun heartRatePercentOfMax() {
        assertEquals(Target.HeartRate(111, 130), TargetSpec.HeartRatePctMax(60, 70).resolve(ctx(200)))
    }

    @Test
    fun fixedWattsStayFixed() {
        assertEquals(Target.Power(75, 85), TargetSpec.PowerWatts(75, 85).resolve(ctx(300)))
    }

    @Test
    fun resolvedWorkoutKeepsStructure() {
        val t = WorkoutLibrary.drempel3x8
        val w = t.resolve(ctx(200))
        assertEquals(t.name, w.name)
        assertEquals(t.blocks.size, w.blocks.size)
        assertEquals(t.totalDurationSec, w.totalDurationSec)
        assertEquals(t.blocks.map { it.kind }, w.blocks.map { it.kind })
        assertNull(w.blocks.first { it.kind == BlockKind.REST }.target)
    }

    @Test
    fun workoutMovesWithFtp() {
        val low = WorkoutLibrary.drempel3x8.resolve(ctx(150)).blocks.first { it.kind == BlockKind.INTERVAL }.target as Target.Power
        val high = WorkoutLibrary.drempel3x8.resolve(ctx(250)).blocks.first { it.kind == BlockKind.INTERVAL }.target as Target.Power
        assertTrue(high.minW > low.minW && high.maxW > low.maxW)
    }
}

class WorkoutLibraryTest {
    private val contexts = listOf(
        ResolveContext(EffectiveFtp(80, true), HeartRateZones(150)),
        ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)),
        ResolveContext(EffectiveFtp(300, false), HeartRateZones(200, restHr = 45)),
    )

    @Test
    fun hasSeventyEightWorkoutsAndThreeTestsWithUniqueSlugs() {
        val all = WorkoutLibrary.all
        assertEquals(81, all.size)
        assertEquals(78, all.count { it.category != WorkoutCategory.TEST })
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        assertTrue(all.all { it.id.matches(Regex("[a-z0-9]+(-[a-z0-9]+)*")) }, "ids must be lower-case slugs")
    }

    @Test
    fun everyCategoryIsUsed() {
        for (c in WorkoutCategory.entries) assertTrue(WorkoutLibrary.byCategory(c).isNotEmpty(), "no workout in $c")
    }

    @Test
    fun everyWorkoutStartsWithWarmupAndEndsWithCooldown() {
        for (t in WorkoutLibrary.all) {
            assertEquals(BlockKind.WARMUP, t.blocks.first().kind, t.id)
            assertEquals(BlockKind.COOLDOWN, t.blocks.last().kind, t.id)
        }
    }

    @Test
    fun durationsAddUpAndAreSensible() {
        for (t in WorkoutLibrary.all) {
            assertEquals(t.blocks.sumOf { it.durationSec }, t.totalDurationSec, t.id)
            val minutes = t.resolve(contexts[1]).totalDurationSec / 60
            assertTrue(minutes in 10..90, "${t.id}: $minutes min")
            for (c in contexts.filter { !t.isDistanceBased }) assertEquals(t.totalDurationSec, t.resolve(c).totalDurationSec, t.id)
        }
    }

    @Test
    fun everyTargetResolvesForExtremeProfiles() {
        for (t in WorkoutLibrary.all) for (c in contexts) {
            val w = t.resolve(c)
            assertEquals(t.blocks.size, w.blocks.size)
            for ((tb, b) in t.blocks.zip(w.blocks)) {
                assertEquals(tb.target == null, b.target == null, "${t.id}/${tb.name}")
            }
        }
    }

    @Test
    fun textsAndSpmAreFilledIn() {
        for (t in WorkoutLibrary.all) {
            assertTrue(t.name.isNotBlank() && t.description.length > 30, t.id)
            for (b in t.blocks) {
                assertTrue(b.name.isNotBlank(), t.id)
                if (b.kind != BlockKind.REST && !t.openEnded && b.target !is TargetSpec.StrokeRate) assertNotNull(b.spmRange, "${t.id}/${b.name}")
                b.spmRange?.let { assertTrue(it.first in 14..40 && it.last in it.first..42, "${t.id}/${b.name}") }
                if (b.kind == BlockKind.REST) assertNull(b.target, "rest has no target (P5)")
            }
        }
    }

    @Test
    fun restsOnlyBetweenWork() {
        for (t in WorkoutLibrary.all) {
            val rests = t.blocks.withIndex().filter { it.value.kind == BlockKind.REST }
            for ((i, _) in rests) {
                assertTrue(i > 0 && i < t.blocks.size - 1, "${t.id}: rest at the edge")
                assertTrue(t.blocks[i + 1].kind != BlockKind.COOLDOWN || t.id == FtpTest.TWENTY_MIN_ID, "${t.id}: rest right before the cool-down")
            }
        }
    }

    @Test
    fun lookupById() {
        assertEquals(WorkoutLibrary.pyramide4x4, WorkoutLibrary.byId("pyramide-4x4"))
        assertNull(WorkoutLibrary.byId("bestaat-niet"))
    }

    @Test
    fun primaryTargets() {
        assertEquals(PrimaryTarget.HEART_RATE, WorkoutLibrary.duurtraining3x10.primaryTarget)
        assertEquals(PrimaryTarget.SPLIT, WorkoutLibrary.tempotraining4x6.primaryTarget)
        assertEquals(PrimaryTarget.POWER, WorkoutLibrary.drempel3x8.primaryTarget)
        assertEquals(PrimaryTarget.OPEN, WorkoutLibrary.ftpTest20.primaryTarget)
        assertEquals(PrimaryTarget.OPEN, WorkoutLibrary.rampTest.primaryTarget)
    }

    @Test
    fun ftpTestHasAnOpenTwentyMinuteBlock() {
        val t = WorkoutLibrary.byId(FtpTest.TWENTY_MIN_ID)!!
        assertEquals(WorkoutCategory.TEST, t.category)
        val tests = t.blocks.filter { it.kind == BlockKind.TEST }
        assertEquals(1, tests.size)
        assertEquals(1200, tests[0].durationSec)
        assertNull(tests[0].target, "no upper target in the test block")
        assertTrue(t.blocks.count { it.kind == BlockKind.INTERVAL } in 2..3, "2-3 short efforts in the warm-up")
        assertTrue(t.blocks.indexOf(tests[0]) > t.blocks.indexOfLast { it.kind == BlockKind.INTERVAL })
    }

    @Test
    fun theRampTestIsTheDefaultFtpTestAndTheTwentyMinuteTestStaysAvailable() {
        assertEquals("ramp-test", FtpTest.WORKOUT_ID)
        assertEquals("ftp-test-20", WorkoutLibrary.ftpTest20.id)
        val r = WorkoutLibrary.rampTest
        assertEquals("ramp-test", r.id)
        assertTrue(r.openEnded)
        assertEquals(1, WorkoutLibrary.all.count { it.openEnded })
        assertEquals(WorkoutCategory.TEST, r.category)
        assertEquals(listOf("ramp-test", "ftp-test-8", "ftp-test-20"), WorkoutLibrary.byCategory(WorkoutCategory.TEST).map { it.id })
        assertTrue(FtpTest.isTest("ramp-test") && FtpTest.isTest("ftp-test-20") && FtpTest.isTest("ftp-test-8") && !FtpTest.isTest("duur-45") && !FtpTest.isTest(null))
    }

    @Test
    fun noFtpTestBlockExceptTheTestItselfHasAWattTarget() {
        for (id in listOf("ramp-test", "ftp-test-20", "ftp-test-8")) {
            val t = WorkoutLibrary.byId(id)!!
            assertTrue(t.blocks.all { it.target == null }, "$id: the rower finds the effort, no watts are shown")
        }
    }

    @Test
    fun demoPyramidHasTheShapeOfTheLibraryPyramid() {
        val demo = nl.ergobuddy.core.workout.DemoWorkouts.pyramid
        val lib = WorkoutLibrary.pyramide4x4.resolve(ResolveContext(nl.ergobuddy.core.workout.DemoWorkouts.DEMO_FTP, HeartRateZones(185)))
        assertEquals(lib.name, demo.name)
        assertEquals(lib.blocks.map { it.kind to it.durationSec }, demo.blocks.map { it.kind to it.durationSec })
        assertEquals(lib.blocks.map { it.target?.metric }, demo.blocks.map { it.target?.metric })
    }
}
