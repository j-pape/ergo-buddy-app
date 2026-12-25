package nl.ergobuddy.core.workout

import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The power that stands in for a heart rate target when there is no heart rate. */
class HeartRateStandInTest {
    private val ftp = 200
    private val standIn = HeartRateStandIn.power(TargetSpec.HeartRateZone(3), ftp)!!
    private val hrBlock = Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(300), Target.HeartRate(130, 148), heartRateStandIn = standIn)
    private val rest = Block("Rust", BlockKind.REST, BlockDuration.Time(60))
    private val after = Block("Daarna", BlockKind.INTERVAL, BlockDuration.Time(300), Target.HeartRate(150, 165), heartRateStandIn = HeartRateStandIn.power(TargetSpec.HeartRateZone(4), ftp))

    /** One sample per second, a stroke every 2 s, 170 W unless said otherwise. */
    private class Driver(val engine: WorkoutEngine) {
        var t = 0L
        var strokes = 0
        var last: WorkoutState = engine.start(0)

        fun seconds(n: Int, power: Double? = 170.0, hr: Double? = null) = repeat(n) {
            t += 1000
            if ((t / 1000) % 2 == 0L) strokes++
            last = engine.onSample(WorkoutSample(t, power, 24.0, hr, strokeCount = strokes))
        }
    }

    private fun driver(vararg blocks: Block, on: Boolean = true) = Driver(WorkoutEngine(Workout("t", blocks.toList()), EngineConfig(heartRateStandIn = on)))

    @Test fun theTableOfTheZones() {
        assertEquals(Target.Power(150, 175), HeartRateStandIn.power(TargetSpec.HeartRateZone(3), 200))
        assertEquals(Target.Power(185, 205), HeartRateStandIn.power(TargetSpec.HeartRateZone(4), 200))
        assertEquals(Target.Power(90, 110), HeartRateStandIn.power(TargetSpec.HeartRateZone(1), 200))
        assertEquals(Target.Power(210, 235), HeartRateStandIn.power(TargetSpec.HeartRateZone(5), 200))
        // a range of zones: the lowest of the first to the highest of the last
        assertEquals(Target.Power(110, 175), HeartRateStandIn.power(TargetSpec.HeartRateZone(2, 3), 200))
        assertNull(HeartRateStandIn.power(TargetSpec.PowerPctFtp(60, 70), 200))
        assertNull(HeartRateStandIn.power(null, 200))
    }

    @Test fun aPercentageOfMaximumHeartRateUsesTheMidpointFormulaAndAMinimumWidth() {
        // 60..80 % of the maximum: 50 and 83.3 % of FTP, wide enough
        assertEquals(Target.Power(100, 165), HeartRateStandIn.power(TargetSpec.HeartRatePctMax(60, 80), 200))
        // 70..72 % would be 3 % wide: 10 % around the middle (68.3 %)
        val narrow = HeartRateStandIn.power(TargetSpec.HeartRatePctMax(70, 72), 200)!!
        assertTrue(narrow.maxW - narrow.minW >= 20, "$narrow")
        // always on the 5 W grid and a real range, also at a low FTP
        val low = HeartRateStandIn.power(TargetSpec.HeartRateZone(1), 30)!!
        assertTrue(low.maxW > low.minW && low.minW % 5 == 0 && low.maxW % 5 == 0)
    }

    @Test fun withHeartRateNothingChangesAtAll() {
        val on = driver(rest, hrBlock, rest, after)
        val off = driver(rest, hrBlock, rest, after, on = false)
        for (hr in listOf(100.0, 120.0, 135.0, 145.0, 160.0, 150.0)) {
            for (d in listOf(on, off)) d.seconds(55, hr = hr)
            assertEquals(off.last, on.last, "same state with heart rate at hr=$hr")
        }
        assertEquals(off.last.blockResults, on.last.blockResults)
    }

    @Test fun noHeartRateAtTheStartMakesTheBlockHeldAgainstPower() {
        val d = driver(hrBlock)
        d.seconds(10, power = 160.0)
        assertEquals(standIn, d.last.block.target)
        assertEquals(TargetMetric.POWER, d.last.target!!.metric)
        assertEquals(TargetStatus.IN_RANGE, d.last.target!!.status)
        d.seconds(10, power = 250.0)
        assertEquals(TargetStatus.TOO_HIGH, d.last.target!!.status)
        // the switch off: nothing to aim at, as before
        val off = driver(hrBlock, on = false)
        off.seconds(10, power = 160.0)
        assertEquals(TargetStatus.NO_DATA, off.last.target!!.status)
        assertEquals(hrBlock.target, off.last.block.target)
    }

    @Test fun aHeartRateThatDropsOutForFifteenSecondsSwitchesForTheRestOfTheBlock() {
        val d = driver(hrBlock)
        d.seconds(30, hr = 140.0)
        assertEquals(hrBlock.target, d.last.block.target)
        d.seconds(14, hr = null)
        assertEquals(hrBlock.target, d.last.block.target, "14 s without is not enough")
        d.seconds(2, hr = null)
        assertEquals(standIn, d.last.block.target)
        // heart rate is back: no going back inside this block
        d.seconds(120, hr = 140.0)
        assertEquals(standIn, d.last.block.target)
    }

    @Test fun aStandInChosenForLackOfHeartRateGoesBackWhenItComesWithinTheFirstMinute() {
        val d = driver(hrBlock)
        d.seconds(20, hr = null)
        assertEquals(standIn, d.last.block.target)
        d.seconds(4, hr = 140.0)
        assertEquals(standIn, d.last.block.target, "not yet 5 s")
        d.seconds(2, hr = 140.0)
        assertEquals(hrBlock.target, d.last.block.target)
        // after that a dropout of 15 s is a stand-in for the rest
        d.seconds(16, hr = null)
        assertEquals(standIn, d.last.block.target)
        d.seconds(60, hr = 140.0)
        assertEquals(standIn, d.last.block.target)
    }

    @Test fun afterTheFirstMinuteThereIsNoGoingBack() {
        val d = driver(hrBlock)
        d.seconds(70, hr = null)
        d.seconds(30, hr = 140.0)
        assertEquals(standIn, d.last.block.target)
        // a short gap of the strap does not restart the five seconds
        val early = driver(hrBlock)
        early.seconds(10, hr = null)
        early.seconds(3, hr = 140.0); early.seconds(4, hr = null); early.seconds(3, hr = 140.0)
        assertEquals(standIn, early.last.block.target)
        early.seconds(4, hr = 140.0)
        assertEquals(hrBlock.target, early.last.block.target)
    }

    @Test fun everyHeartRateBlockDecidesAgainAndTheBlockAheadShowsTheStateOfTheMoment() {
        val d = driver(hrBlock, rest, after)
        d.seconds(20, hr = 140.0)
        assertEquals(hrBlock.target, d.last.block.target)
        // while heart rate is there, the announcement of the next block is the planned one
        d.seconds(285, hr = 140.0)
        assertEquals(rest, d.last.block)
        assertEquals(after, d.last.nextBlock)
        // without heart rate it is the stand-in
        d.seconds(20, hr = null)
        assertEquals(after.heartRateStandIn, d.last.nextBlock!!.target)
        // the rest ended without heart rate: the next block starts on power, and goes back when heart rate is there
        d.seconds(45, hr = null)
        assertEquals(after.heartRateStandIn, d.last.block.target)
        d.seconds(6, hr = 150.0)
        assertEquals(after.target, d.last.block.target)
    }

    @Test fun aRestBlockAndABlockWithoutHeartRateTargetAreLeftAlone() {
        val power = Block("Kracht", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(150, 180))
        val d = driver(rest, power)
        d.seconds(30)
        assertNull(d.last.block.target)
        d.seconds(50, power = 160.0)
        assertEquals(power, d.last.block)
        assertEquals(0, d.last.blockResults.sumOf { it.standInMs })
    }

    @Test fun theTargetUsedIsInTheResultsAndTheRecord() {
        // 40 s on heart rate, then a dropout: the last part of the block is held against the stand-in
        val d = driver(hrBlock)
        d.seconds(20, hr = 140.0, power = 170.0)
        d.seconds(120, hr = null, power = 170.0)
        val r = d.last.blockResults[0]
        assertTrue(r.standInMs > 0 && r.standInMs < r.measuredMs)
        assertEquals(standIn, r.standInTarget)
        assertTrue(r.standInDominant)
        // time on target is one figure over both parts
        assertTrue(r.inRangeMs <= r.measuredMs)
        val recorder = SessionRecorder(Workout("t", listOf(hrBlock)), "x", null)
        val record = recorder.build(true, 0, d.last.totalElapsedMs, d.last.blockResults)
        assertEquals("150–175 W", record.blocks.single().targetText.replace("-", "–"))
        assertEquals(r.fractionInRange?.let { (it * 100).toInt() }, record.blocks.single().inTargetPct?.let { it })
        // mostly on heart rate: the planned target stays in the record
        val e = driver(hrBlock)
        e.seconds(200, hr = 140.0)
        e.seconds(16, hr = null)
        assertEquals(false, e.last.blockResults[0].standInDominant)
        val kept = SessionRecorder(Workout("t", listOf(hrBlock)), "x", null).build(true, 0, e.last.totalElapsedMs, e.last.blockResults)
        assertTrue(kept.blocks.single().targetText.endsWith("bpm"), kept.blocks.single().targetText)
        assertNotEquals("", kept.blocks.single().targetText)
    }

    @Test fun anOwnWorkoutWithAPercentageOfMaximumHeartRateGetsAStandInToo() {
        val json = """{"schemaVersion":1,"name":"Eigen","steps":[{"type":"block","name":"Rustig","kind":"interval","length":{"type":"time","seconds":600},"target":{"type":"heartRatePctMax","min":60,"max":75}}]}"""
        val parsed = (nl.ergobuddy.core.workout.exchange.ExchangeParser.parse(json) as nl.ergobuddy.core.workout.exchange.ExchangeResult.Readable).workout
        val template = nl.ergobuddy.core.workout.library.WorkoutTemplate("own", "Eigen", nl.ergobuddy.core.workout.library.WorkoutCategory.DUUR, "", parsed.templates(200))
        val resolved = template.resolve(nl.ergobuddy.core.workout.library.ResolveContext(nl.ergobuddy.core.profile.EffectiveFtp(200, false), HeartRateZones(maxHr = 185)))
        val block = resolved.blocks.single()
        assertEquals(Target.HeartRate(111, 139), block.target)
        assertEquals(HeartRateStandIn.power(TargetSpec.HeartRatePctMax(60, 75), 200), block.heartRateStandIn)
        val d = Driver(WorkoutEngine(resolved))
        d.seconds(10)
        assertEquals(block.heartRateStandIn, d.last.block.target)
        assertTrue(d.last.onStandIn)
        d.seconds(1, hr = 130.0)
        assertTrue(d.last.onStandIn, "not yet 5 s of heart rate")
    }

    @Test fun theStateSaysWhenItIsOnTheStandIn() {
        val d = driver(hrBlock)
        d.seconds(5, hr = 140.0)
        assertTrue(!d.last.onStandIn)
        d.seconds(20, hr = null)
        assertTrue(d.last.onStandIn)
    }

    @Test fun theLibraryHasSixHeartRateWorkoutsAndEveryOneHasAStandIn() {
        val ctx = nl.ergobuddy.core.workout.library.ResolveContext(nl.ergobuddy.core.profile.EffectiveFtp(200, false), HeartRateZones(maxHr = 185))
        val withHr = nl.ergobuddy.core.workout.library.WorkoutLibrary.all.filter { w -> w.blocks.any { it.target is TargetSpec.HeartRateZone || it.target is TargetSpec.HeartRatePctMax } }
        assertEquals(6, withHr.size, withHr.map { it.id }.toString())
        for (w in withHr) for (b in w.resolve(ctx).blocks) assertEquals(b.target is Target.HeartRate, b.heartRateStandIn != null, "${w.id}: ${b.name}")
    }
}
