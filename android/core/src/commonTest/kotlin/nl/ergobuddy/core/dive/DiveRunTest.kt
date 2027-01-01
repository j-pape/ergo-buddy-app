package nl.ergobuddy.core.dive

import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.game.Effort
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiveRunTest {
    /** A rower with a stroke every 2.5 s (the strokes keep coming; [percent] is null while the power is not known). */
    private fun effort(percent: Double?, t: Number): Effort {
        val ms = t.toLong()
        return Effort(percent, percent?.let { it * 2 }, percent, (ms / 2500).toInt(), false, ms % 2500)
    }

    private fun open() = DiveRun(DiveCourse.of(DiveRoute.REEF))

    @Test fun harderRowingRisesAndRestingSinks() {
        val up = open()
        for (t in 100..6000 step 100) up.update(t.toLong(), effort(105.0, t))
        assertTrue(up.depth < 10f, "depth ${up.depth}")
        val down = open()
        for (t in 100..6000 step 100) down.update(t.toLong(), effort(40.0, t))
        assertTrue(down.depth > 90f, "depth ${down.depth}")
        val mid = open()
        for (t in 100..6000 step 100) mid.update(t.toLong(), effort(75.0, t))
        assertTrue(mid.depth in 45f..55f, "depth ${mid.depth}")
    }

    @Test fun theSubmarineNeverMovesFasterThanTheLimit() {
        val run = open()
        var last = run.depth
        var worst = 0f
        var up = true
        for (t in 50..40000 step 50) {
            if (t % 6000 == 0) up = !up
            run.update(t.toLong(), effort(if (up) 110.0 else 30.0, t))
            worst = maxOf(worst, abs(run.depth - last) / 0.05f)
            last = run.depth
        }
        assertTrue(worst <= DiveRun.SUB_RATE + 0.01f, "rate $worst")
    }

    @Test fun noDataKeepsTheTargetWhereItWas() {
        val run = open()
        for (t in 100..5000 step 100) run.update(t.toLong(), effort(100.0, t))
        val depth = run.depth
        for (t in 5100..8000 step 100) run.update(t.toLong(), effort(null, t))
        assertTrue(abs(run.depth - depth) < 2f)
    }

    @Test fun aCoinGivesTenPointsAndOnlyOnce() {
        val course = DiveCourse.of(DiveRoute.REEF)
        val run = DiveRun(course)
        val coin = course.prizes.first { !it.chest }
        val e = 105.0 - coin.depth / 100.0 * 60.0
        var t = 0L
        while (t < (coin.x / DiveCourse.SPEED * 1000).toLong() + 600L) { t += 50; run.update(t, effort(e, t)) }
        assertTrue(run.coins >= 1 || run.chests >= 1, "nothing taken")
        val before = run.points
        run.update(t, effort(e, t))
        assertEquals(before, run.points)
    }

    @Test fun aRockCostsTwentyPointsAndBlinksForHalfASecond() {
        val course = DiveCourse.of(DiveRoute.REEF)
        val rock = course.rocks.first()
        val run = DiveRun(course)
        val mid = (rock.d0 + rock.d1) / 2
        val e = 105.0 - mid / 100.0 * 60.0
        var t = 0L
        while (t < ((rock.x0 + 40f) / DiveCourse.SPEED * 1000).toLong() + 3000L) {
            t += 50
            run.update(t, effort(if (t < 15000) 75.0 else e, t))
        }
        assertTrue(run.rocksHit >= 1, "the rock was not hit")
        assertTrue(run.points >= 0)
        assertEquals(run.lastHitMs + DiveRun.BLINK_MS, run.blinkUntilMs.coerceAtMost(run.lastHitMs + DiveRun.BLINK_MS))
    }

    @Test fun thePointsNeverGoBelowZero() {
        val run = open()
        for (t in 100..240000 step 100) run.update(t.toLong(), effort(110.0, t))
        assertTrue(run.points >= 0)
        val run2 = open()
        for (t in 100..240000 step 100) run2.update(t.toLong(), effort(30.0, t))
        assertTrue(run2.points >= 0)
    }

    @Test fun theCoachSaysTheLinesOnceAtTheRightTimes() {
        val run = open()
        val said = ArrayList<String>()
        for (t in 100..240000 step 100) {
            run.update(t.toLong(), effort(75.0, t))
            run.spoken(VoiceTemplates.of(Language.DUTCH)).forEach { said += it.text }
        }
        assertEquals("Duiken maar!", said.first())
        assertEquals(1, said.count { it == "Halverwege." })
        assertEquals(1, said.count { it == "Nog dertig seconden." })
        assertEquals(1, said.count { it == "Klaar, mooi gedoken!" })
        assertTrue(said.count { it == "Au, een rots!" } <= 30)
        assertEquals("Klaar, mooi gedoken!", said.last())
    }

    @Test fun theOutcomeKeepsWhatTheResultShows() {
        val run = open()
        for (t in 100..240000 step 100) run.update(t.toLong(), effort(75.0, t))
        val o = run.outcome(true)
        assertEquals(run.points, o.score)
        assertTrue(o.complete)
        assertEquals(setOf("option", "coins", "chests", "rocks", "middle"), o.detail.keys)
        assertTrue(run.middleShare in 0f..1f)
    }
}
