package nl.ergobuddy.core.present

import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.ProfileInput
import nl.ergobuddy.core.profile.ProfileLimits
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.TargetState
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PowerDisplayTest {
    @Test
    fun theStoredTextIsReadBackAndAnythingElseIsTheDefault() {
        assertEquals(PowerDisplay.SPLIT, PowerDisplay.parse("SPLIT"))
        assertEquals(PowerDisplay.WATT, PowerDisplay.parse("WATT"))
        assertEquals(PowerDisplay.SPLIT, PowerDisplay.parse(null), "split until the rower chooses")
        assertEquals(PowerDisplay.SPLIT, PowerDisplay.parse("whatever"))
        assertEquals(PowerDisplay.SPLIT, PowerDisplay.DEFAULT)
    }

    @Test
    fun aPowerTargetReadAsSplitIsShownSlowToFastWithoutDecimals() {
        val shown = ShownTarget.of(Target.Power(200, 230), PowerDisplay.SPLIT)!!
        assertEquals("2:01–1:55", shown.rangeText())
        assertEquals(MetricUnit.SEC_PER_500, shown.unit)
        assertTrue(shown.easy!! > shown.hard, "slow to fast")
        assertEquals("200–230", ShownTarget.of(Target.Power(200, 230), PowerDisplay.WATT)!!.rangeText())
        assertEquals(formatRange(Target.Power(200, 230)), formatRange(Target.Power(200, 230), PowerDisplay.WATT), "watts are what they were")
    }

    @Test
    fun aSplitTargetReadAsWattsIsShownFromEasyToHard() {
        val shown = ShownTarget.of(Target.Split(110, 118), PowerDisplay.WATT)!!
        assertEquals("${Pace.watts(118.0)}–${Pace.watts(110.0)}", shown.rangeText())
        assertEquals(MetricUnit.WATT, shown.unit)
        assertEquals("1:58–1:50", formatRange(Target.Split(110, 118)), "as made")
    }

    @Test
    fun heartRateAndStrokeRateTargetsDoNotChange() {
        assertNull(ShownTarget.of(Target.HeartRate(140, 150), PowerDisplay.SPLIT))
        assertNull(ShownTarget.of(Target.StrokeRate(18, 20), PowerDisplay.SPLIT))
        assertEquals("140–150", formatRange(Target.HeartRate(140, 150), PowerDisplay.SPLIT))
        assertEquals("bpm", targetUnit(Target.HeartRate(140, 150), PowerDisplay.SPLIT).label)
    }

    private fun status(value: Double, lo: Double, hi: Double, inverted: Boolean) = when {
        value < lo -> if (inverted) TargetStatus.TOO_HIGH else TargetStatus.TOO_LOW
        value > hi -> if (inverted) TargetStatus.TOO_LOW else TargetStatus.TOO_HIGH
        else -> TargetStatus.IN_RANGE
    }

    /** The rule at the edges: whatever the exact numbers say, the numbers on the screen never say the opposite of the status. */
    private fun assertConsistent(target: Target, display: PowerDisplay, lo: Double, hi: Double, inverted: Boolean, from: Double, to: Double, step: Double) {
        val shown = ShownTarget.of(target, display)!!
        val sign = if (shown.unit == MetricUnit.SEC_PER_500) -1 else 1   // on the effort axis bigger is harder
        var v = from
        while (v <= to) {
            val st = status(v, lo, hi, inverted)
            val live = shown.liveShown(v, st)
            if (live != null) {
                val e = sign * live
                val easy = shown.easy?.let { sign * it }
                val hard = sign * shown.hard
                when (st) {
                    TargetStatus.IN_RANGE -> assertTrue((easy == null || e >= easy) && e <= hard, "$target $display value $v is in range but shows $live between ${shown.easyText()} and ${shown.hardText()}")
                    TargetStatus.TOO_LOW -> assertTrue(easy == null || e < easy, "$target $display value $v is too easy but shows $live, easy bound ${shown.easyText()}")
                    TargetStatus.TOO_HIGH -> assertTrue(e > hard, "$target $display value $v is too hard but shows $live, hard bound ${shown.hardText()}")
                    TargetStatus.NO_DATA -> Unit
                }
                val dev = shown.deviation(v, st)
                if (st == TargetStatus.IN_RANGE) assertNull(dev) else assertTrue(dev != null && dev.amount >= 1, "a deviation of at least 1 for $v")
            }
            v += step
        }
    }

    @Test
    fun theShownNumbersNeverContradictTheStatusAtTheEdges() {
        // a power target read as split: every fifth of a watt over, around and beyond the bounds, for several ranges (also narrow ones)
        for ((lo, hi) in listOf(200 to 230, 150 to 155, 90 to 120, 300 to 340, 196 to 197)) {
            assertConsistent(Target.Power(lo, hi), PowerDisplay.SPLIT, lo.toDouble(), hi.toDouble(), false, lo - 12.0, hi + 12.0, 0.01)
        }
        // a split target read as watts: every hundredth of a second
        for ((fast, slow) in listOf(110 to 118, 120 to 121, 95 to 105, 130 to 150)) {
            assertConsistent(Target.Split(fast, slow), PowerDisplay.WATT, fast.toDouble(), slow.toDouble(), true, fast - 4.0, slow + 4.0, 0.01)
        }
    }

    @Test
    fun theLiveSplitIsTheRoundedExactSplitAwayFromTheEdges() {
        val shown = ShownTarget.of(Target.Power(200, 230), PowerDisplay.SPLIT)!!
        assertEquals(Pace.splitSec(215.0), shown.liveShown(215.0, TargetStatus.IN_RANGE))
        assertEquals(Pace.splitSec(150.0), shown.liveShown(150.0, TargetStatus.TOO_LOW))
        assertNull(shown.liveShown(null, TargetStatus.NO_DATA))
        assertNull(shown.liveShown(0.0, TargetStatus.TOO_LOW), "no power, no split")
    }

    @Test
    fun theHysteresisBandNeverShowsAValueOutsideTheBounds() {
        // the engine still says "in range" a little beyond a bound (hysteresis): the shown value is held at the bound
        val shown = ShownTarget.of(Target.Power(200, 230), PowerDisplay.SPLIT)!!
        val slowBound = shown.easy!!
        val fastBound = shown.hard
        val justBelow = shown.liveShown(197.0, TargetStatus.IN_RANGE)!!
        assertEquals(slowBound, justBelow)
        val justAbove = shown.liveShown(233.0, TargetStatus.IN_RANGE)!!
        assertEquals(fastBound, justAbove)
    }

    @Test
    fun gaugeLabelsAndValueFollowTheChosenUnitWhileTheArcStaysAsMade() {
        val target = Target.Power(200, 230)
        val state = TargetState(TargetMetric.POWER, 215.0, 200.0, 230.0, TargetStatus.IN_RANGE, 0.0, 0.0)
        val watts = gaugeModel(target, state, PowerDisplay.WATT)
        val split = gaugeModel(target, state, PowerDisplay.SPLIT)
        assertEquals("200", watts.loLabel)
        assertEquals("230", watts.hiLabel)
        assertEquals("215", watts.valueText)
        assertEquals("2:01", split.loLabel)
        assertEquals("1:55", split.hiLabel)
        assertEquals(formatSplit(RowingPhysics.splitFromPower(215.0)!!), split.valueText)
        assertEquals(MetricUnit.SEC_PER_500, split.unit)
        assertEquals(watts.fLo, split.fLo)
        assertEquals(watts.fHi, split.fHi)
        assertEquals(watts.fValue, split.fValue)
        assertEquals(gaugeModel(target, state), watts, "the default is watts")
    }

    @Test
    fun theTilesTakeTheOtherUnit() {
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, null), tileLayout(Target.Power(200, 230)))
        assertEquals(TileLayout(TileKind.POWER, TileKind.SPM, null), tileLayout(Target.Power(200, 230), PowerDisplay.SPLIT))
        assertEquals(TileLayout(TileKind.POWER, TileKind.SPM, null), tileLayout(Target.Split(110, 118)))
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, null), tileLayout(Target.Split(110, 118), PowerDisplay.WATT))
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, TileKind.POWER), tileLayout(Target.HeartRate(140, 150), PowerDisplay.SPLIT))
        assertEquals(TileLayout(TileKind.SPLIT, TileKind.SPM, null), tileLayout(null, PowerDisplay.SPLIT))
    }

    @Test
    fun deviationsAreInSecondsForASplitAndInWattsForWatts() {
        val target = Target.Power(200, 230)
        val low = TargetState(TargetMetric.POWER, 185.0, 200.0, 230.0, TargetStatus.TOO_LOW, -15.0, -15.0)
        val inWatts = deviationOf(low, ShownTarget.of(target, PowerDisplay.WATT))!!
        assertEquals(Deviation(DeviationKind.BELOW, 15), inWatts)
        val inSplit = deviationOf(low, ShownTarget.of(target, PowerDisplay.SPLIT))!!
        assertEquals(DeviationKind.SLOWER, inSplit.kind)
        assertTrue(inSplit.amount >= 1)
        val high = low.copy(value = 250.0, status = TargetStatus.TOO_HIGH, deviation = 20.0, rawDeviation = 20.0)
        assertEquals(DeviationKind.FASTER, deviationOf(high, ShownTarget.of(target, PowerDisplay.SPLIT))!!.kind)
    }

    @Test
    fun theScoringIgnoresHowTheTargetIsRead() {
        // the engine has no idea of the display: the same samples give the same results; the display only changes the numbers around it
        fun run(): List<Pair<Long, Long>> {
            val workout = Workout("t", listOf(Block("Interval", BlockKind.INTERVAL, BlockDuration.Time(120), Target.Power(200, 230))))
            val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
            engine.start(0)
            engine.tick(0)
            var last = engine.tick(0)
            for (t in 1..119) {
                val power = 190.0 + (t % 50)
                last = engine.onSample(WorkoutSample(t * 1000L, power, 24.0, 150.0, distanceM = t * 4.0, strokeCount = t))
            }
            return last.blockResults.map { it.measuredMs to it.inRangeMs }
        }
        assertEquals(run(), run())
        // and a split bound is never turned into a rounded split for scoring: the bounds of the state stay the authored watts
        val workout = Workout("t", listOf(Block("Interval", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(200, 230))))
        val state = WorkoutEngine(workout).start(0)
        assertEquals(200.0, state.target!!.min)
        assertEquals(230.0, state.target!!.max)
    }

    @Test
    fun ftpTypedAsASplitIsStoredAsWattsWithinTheSameLimits() {
        assertEquals(2 * 60 + 5, ProfileInput.splitSeconds("2:05"))
        assertEquals(125, ProfileInput.splitSeconds(" 125 "))
        assertNull(ProfileInput.splitSeconds("2:5"))
        assertNull(ProfileInput.splitSeconds("2:75"))
        assertNull(ProfileInput.splitSeconds("abc"))
        assertNull(ProfileInput.splitSeconds(""))
        assertEquals(Pace.watts(125.0), ProfileInput.ftpFromSplit("2:05"))
        assertNull(ProfileInput.ftpFromSplit("0:30"), "faster than the limit")
        assertNull(ProfileInput.ftpFromSplit("9:00"), "slower than the limit")
        val fastest = Pace.splitSec(ProfileLimits.FTP_W.last.toDouble())!!
        assertTrue(ProfileInput.ftpFromSplit(formatClock(fastest)) in ProfileLimits.FTP_W)
    }

    @Test
    fun anFtpLabelKeepsTheWattsBesideTheSplit() {
        assertEquals("200 W", ftpLabel(200, PowerDisplay.WATT))
        val split = ftpLabel(200, PowerDisplay.SPLIT)
        assertTrue(split.endsWith("/500m (200 W)"), split)
        assertEquals("210 W", powerLabel(210, PowerDisplay.WATT))
        assertNotEquals(powerLabel(210, PowerDisplay.WATT), powerLabel(210, PowerDisplay.SPLIT))
        assertEquals("200–230 W", powerRangeLabel(200, 230, PowerDisplay.WATT))
    }
}
