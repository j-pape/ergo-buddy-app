package nl.ergobuddy.core.slingshot

import nl.ergobuddy.core.slingshot.SlingshotModel.Camera
import nl.ergobuddy.core.slingshot.SlingshotModel.Flight
import nl.ergobuddy.core.slingshot.SlingshotModel.Shot
import nl.ergobuddy.core.slingshot.SlingshotModel.Stone
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The checks of the prototype (designs/slingshot/_src/prototype-check.mjs), on the port of its model. */
class SlingshotModelTest {
    // the solo example of the design: a total of 3.436 in the round, a shot of 344 m
    private val px = SlingshotModel.pxOf(3436.0)
    private val shot = Shot(px, 344.0)
    private val flight = Flight(shot, reduced = false)

    private fun screenOfStone(t: Double, cam: Camera, stone: Stone): DoubleArray {
        val x: Double; val y: Double
        if (t < 0) { x = shot.pX; y = shot.pY } else { SlingshotModel.stoneAt(shot, t, false, stone); x = stone.x; y = stone.y }
        return doubleArrayOf(SlingshotModel.screenX(cam, x), SlingshotModel.screenY(cam, y))
    }

    @Test fun theStoneNeverJumpsOnTheScreenFromOneFrameToTheNext() {
        val cam = Camera(); val stone = Stone()
        var prev: DoubleArray? = null; var prevZ = 0.0; var prevRs = 0.0
        var worst = 0.0; var worstZoom = 0.0; var worstRadius = 0.0
        var t = -1.0
        while (t <= 3.7) {
            flight.camera(t, cam)
            val p = screenOfStone(t, cam, stone)
            if (prev != null) {
                worst = maxOf(worst, hypot(p[0] - prev[0], p[1] - prev[1]))
                worstZoom = maxOf(worstZoom, abs(cam.z / prevZ - 1))
                worstRadius = maxOf(worstRadius, abs(cam.rs - prevRs))
            }
            prev = p; prevZ = cam.z; prevRs = cam.rs
            t += 1.0 / 120
        }
        assertTrue(worst < 10.0, "largest step of the stone per frame $worst dp (the prototype: 9,2)")
        assertTrue(worstZoom < .015, "largest zoom change per frame $worstZoom (the prototype: 1,4 %)")
        assertTrue(worstRadius < .1, "largest change of the stone radius per frame $worstRadius dp (the prototype: 0,07)")
    }

    @Test fun theSpeedAtTheEndOfTheSnapIsTheSpeedAtTheStartOfTheFlight() {
        val a = Stone(); val b = Stone()
        SlingshotModel.stoneAt(shot, shot.te - 1e-6, false, a)
        SlingshotModel.stoneAt(shot, shot.te + 1e-6, false, b)
        assertTrue(abs(a.vx - b.vx) < .05 && abs(a.vy - b.vy) < .05, "(${a.vx}, ${a.vy}) against (${b.vx}, ${b.vy})")
        assertEquals(SlingshotModel.StonePhase.SNAP, a.phase)
        assertEquals(SlingshotModel.StonePhase.AIR, b.phase)
    }

    @Test fun thePositionIsTheSameJustBeforeAndJustAfterTheHandOverAndTheLanding() {
        val a = Stone(); val b = Stone()
        for (t in listOf(shot.te, shot.landingT)) {
            SlingshotModel.stoneAt(shot, t - 1e-6, false, a); SlingshotModel.stoneAt(shot, t + 1e-6, false, b)
            assertTrue(abs(a.x - b.x) < .01 && abs(a.y - b.y) < .01, "at $t: (${a.x}, ${a.y}) against (${b.x}, ${b.y})")
        }
    }

    @Test fun theStoneLandsAtTheDistanceAndRollsToRest() {
        val s = Stone()
        SlingshotModel.stoneAt(shot, shot.landingT + 1e-6, false, s)
        assertTrue(abs(s.x - 344.0) < .01 && abs(s.y - SlingshotModel.RW) < .01, "(${s.x}, ${s.y})")
        SlingshotModel.stoneAt(shot, shot.landingT + 1.0, false, s)
        assertEquals(SlingshotModel.StonePhase.REST, s.phase)
        assertEquals(348.0, s.x, .1)
        // with reduced motion there is no hop and no roll
        SlingshotModel.stoneAt(shot, shot.landingT + .2, true, s)
        assertEquals(344.0, s.x, 1e-9)
        assertEquals(SlingshotModel.RW, s.y, 1e-9)
    }

    @Test fun theFlightTakesAboutTwoSecondsAndTheWholeShotAboutThree() {
        assertEquals(2.1, shot.flightS, .05)
        assertEquals(2.4, shot.landingT, .1)
        // the launch direction is the line from the pouch to the aim point: about 13 degrees up in the example
        assertEquals(13.4, shot.th * 180 / kotlin.math.PI, .5)
    }

    @Test fun theDrawnNumberNeverPassesTheDistanceAndEndsOnIt() {
        val s = Stone()
        var t = 0.0; var last = 0
        while (t < 4) {
            SlingshotModel.stoneAt(shot, t, false, s)
            val shown = minOf(344.0, maxOf(0.0, kotlin.math.round(s.x))).toInt()
            assertTrue(shown >= last, "the number goes down at $t")
            last = shown
            t += 1.0 / 120
        }
        assertEquals(344, last)
    }

    @Test fun theZoomGoesFromThePullingViewToTheRulerView() {
        val cam = Camera()
        flight.camera(-0.5, cam)
        assertEquals(SlingshotModel.Z0, cam.z, 1e-9)
        assertEquals(1.0, cam.k, 1e-9)
        flight.camera(3.5, cam)
        assertEquals(SlingshotModel.Z1, cam.z, 1e-9)
        assertEquals(0.0, cam.k, 1e-9)
        assertEquals(SlingshotModel.FORK_SX1, SlingshotModel.screenX(cam, 0.0), 1.0) // the fork ends at 120 dp
    }

    @Test fun theTotalPullGrowsWithTheForceAndLevelsOff() {
        assertEquals(58.0, SlingshotModel.pxOf(0.0), 1e-9)
        assertTrue(SlingshotModel.pxOf(1100.0) < 170) // a weak rower: about a third of the way
        assertTrue(SlingshotModel.pxOf(6000.0) > 330 && SlingshotModel.pxOf(6000.0) < SlingshotModel.MAX_PULL_PX + 5)
        assertTrue(SlingshotModel.pxOf(3000.0) < SlingshotModel.pxOf(3100.0))
    }

    // ---- the jerk of one stroke
    @Test fun aJerkGoesTooFarThenBackThenSettlesAndThenStandsExactlyStill() {
        assertEquals(0.0, SlingshotModel.jerk(0.0, .18), 1e-9)
        assertEquals(1.18, SlingshotModel.jerk(.10, .18), 1e-9)
        assertEquals(.928, SlingshotModel.jerk(.18, .18), 1e-9)
        assertEquals(1.0, SlingshotModel.jerk(.25, .18), 1e-9)
        assertEquals(1.0, SlingshotModel.jerk(5.0, .18), 1e-9)
    }

    @Test fun theJerkOfAStrokeIsAtLeastTwelveAndNeverPastTheEndOfThePull() {
        assertEquals(SlingshotModel.MIN_JERK_PX, SlingshotModel.jerkSize(6000, 100, 300.0), 1e-9) // a high total: a small jerk becomes 12
        assertEquals(SlingshotModel.MAX_PULL_PX - 350.0, SlingshotModel.jerkSize(0, 5000, 350.0), 1e-9)
        assertTrue(SlingshotModel.jerkSize(0, 150, 58.0) > 12.0)
    }

    private fun pull(reduced: Boolean = false) = SlingshotPull(reduced)

    @Test fun thePouchHangsSlackBeforeTheFirstStrokeAndMovesOnlyWithStrokes() {
        val p = pull()
        p.at(1000)
        assertTrue(p.slack)
        assertEquals(58.0, p.px, 1e-9)
        p.onStroke(2000, 0, 200)
        assertFalse(p.slack)
        p.at(2250)
        val after = p.px
        assertTrue(after > 58.0 + 11.9)
        p.at(9000)
        assertEquals(after, p.px, 1e-12) // exactly still
    }

    @Test fun aStrokeWithinEightyMillisecondsIsADoubleMeasurementAndIgnored() {
        val p = pull()
        assertTrue(p.onStroke(1000, 0, 200))
        assertFalse(p.onStroke(1079, 200, 200))
        assertTrue(p.onStroke(1080, 200, 200))
    }

    @Test fun aStrokeDuringAJerkAddsItsJerkToTheOldTargetFromWhereThePouchIs() {
        val p = pull()
        p.onStroke(1000, 0, 200)
        p.at(1250); val target1 = p.px
        val q = pull()
        q.onStroke(1000, 0, 200)
        q.onStroke(1120, 200, 200) // 120 ms into the first jerk
        q.at(1120 + 250)
        val jerk2 = SlingshotModel.jerkSize(200, 200, target1)
        assertEquals(target1 + jerk2, q.px, 1e-9)
    }

    @Test fun withReducedMotionThePouchMovesLinearlyInOneHundredMilliseconds() {
        val p = pull(reduced = true)
        p.onStroke(1000, 0, 200)
        p.at(1050); val half = p.px
        p.at(1100); val full = p.px
        p.at(2000)
        assertEquals(full, p.px, 1e-12)
        assertEquals(58.0 + (full - 58.0) / 2, half, 1e-9)
        assertTrue(full <= SlingshotModel.pxOf(200.0) + 12.0 + 1.0)
    }

    @Test fun aMuchStrongerStrokeMakesSparksFromTheThirdStroke() {
        val p = pull()
        var k = 0
        for ((i, w) in listOf(100, 100, 100, 200).withIndex()) { p.onStroke(1000L + i * 2000, k, w); if (i == 3) assertTrue(p.strong) else assertFalse(p.strong); k += w }
    }

    @Test fun aLongShotGetsALongerRulerSoThatTheLandingStaysInView() {
        assertEquals(350, SlingshotModel.rulerFor(344.0))
        assertEquals(350, SlingshotModel.rulerFor(100.0))
        assertEquals(650, SlingshotModel.rulerFor(600.0))
        val long = Shot(SlingshotModel.pxOf(6000.0), 600.0)
        val f = Flight(long, reduced = false)
        val cam = Camera(); val st = Stone()
        f.camera(4.0, cam)
        SlingshotModel.stoneAt(long, 4.0, false, st)
        val x = SlingshotModel.screenX(cam, st.x)
        assertTrue(x in 100.0..780.0, "the stone rests at $x dp")
        assertEquals(SlingshotModel.FORK_SX1, SlingshotModel.screenX(cam, 0.0), 1.0)
    }

    @Test fun theRingOfThePreviousAttemptIsFurtherBackExactlyWhenThePreviousAttemptWasFurtherAlong() {
        val own = SlingshotModel.pxOf(1200.0)
        // the previous attempt had 1.500 at this moment: it is ahead, so its ring lies further back than the own stone
        assertTrue(SlingshotModel.ghostRingPx(own, SlingshotModel.pxOf(1500.0)) > own)
        // the previous attempt had 900: the own stone is ahead and lies further back than the ring
        assertTrue(SlingshotModel.ghostRingPx(own, SlingshotModel.pxOf(900.0)) < own)
        assertEquals(own, SlingshotModel.ghostRingPx(own, own), 1e-9)
        // the difference is shown six times as big, but never more than 120 dp
        assertEquals(own + 6 * 10, SlingshotModel.ghostRingPx(own, own + 10), 1e-9)
        assertEquals(own + 120, SlingshotModel.ghostRingPx(own, own + 100), 1e-9)
        assertEquals(own - 120, SlingshotModel.ghostRingPx(own, own - 100), 1e-9)
    }

    @Test fun theBandsAreFixedToTheCentresOfTheTipsInEveryViewOfTheCamera() {
        val cam = Camera()
        // the circles of the fork drawing (38, 14) and (124, 28), the fork origin (80, 126) at the foot of the fork, drawn 2 dp below the ground line
        for (t in listOf(-5.0, -0.5, 0.5, 1.0, 2.0, 4.0)) {
            flight.camera(t, cam)
            val sc = cam.z / SlingshotModel.Z0
            val fx = SlingshotModel.screenX(cam, 0.0)
            val leftX = SlingshotModel.screenX(cam, SlingshotModel.TIPL_X)
            val leftY = SlingshotModel.screenY(cam, SlingshotModel.TIPL_Y) + cam.rs
            val rightX = SlingshotModel.screenX(cam, SlingshotModel.TIPR_X)
            val rightY = SlingshotModel.screenY(cam, SlingshotModel.TIPR_Y) + cam.rs
            assertEquals(fx + sc * (38 - 80), leftX, 0.01, "left tip x at $t")
            assertEquals(cam.gy + 2 * sc + sc * (14 - 126), leftY, 0.01, "left tip y at $t")
            assertEquals(fx + sc * (124 - 80), rightX, 0.01, "right tip x at $t")
            assertEquals(cam.gy + 2 * sc + sc * (28 - 126), rightY, 0.01, "right tip y at $t")
        }
    }
}
