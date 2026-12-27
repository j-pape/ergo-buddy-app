package nl.ergobuddy.core.race

import kotlin.test.Test
import kotlin.test.assertEquals

class TimeEntryTest {
    private val r = TimeEntry.limits(2000)

    @Test fun theLimitsFollowTheDistance() {
        assertEquals(320..840, TimeEntry.limits(2000))
        assertEquals(80..210, TimeEntry.limits(500))
        assertEquals(960..2520, TimeEntry.limits(6000))
        // the hard 1500 m of a broken course
        assertEquals(240..630, TimeEntry.limits(1500))
    }

    @Test fun secondsStepByFiveToAMultipleOfFive() {
        assertEquals(7 * 60 + 45, TimeEntry.secondsUp(7 * 60 + 43, r))
        assertEquals(7 * 60 + 40, TimeEntry.secondsDown(7 * 60 + 43, r))
        assertEquals(7 * 60 + 45, TimeEntry.secondsUp(7 * 60 + 40, r))
        assertEquals(7 * 60 + 35, TimeEntry.secondsDown(7 * 60 + 40, r))
    }

    @Test fun pastFiftyFiveTheMinuteGoesAlongAndBelowZeroItGoesBack() {
        assertEquals(8 * 60, TimeEntry.secondsUp(7 * 60 + 55, r))
        assertEquals(7 * 60 + 55, TimeEntry.secondsDown(8 * 60, r))
        assertEquals(8 * 60, TimeEntry.secondsUp(7 * 60 + 58, r))
        assertEquals(8 * 60, TimeEntry.secondsDown(8 * 60 + 2, r))
    }

    @Test fun minutesStepByOne() {
        assertEquals(8 * 60 + 43, TimeEntry.minuteUp(7 * 60 + 43, r))
        assertEquals(6 * 60 + 43, TimeEntry.minuteDown(7 * 60 + 43, r))
    }

    @Test fun neverOutsideTheLimits() {
        assertEquals(840, TimeEntry.minuteUp(840, r))
        assertEquals(840, TimeEntry.secondsUp(838, r))
        assertEquals(320, TimeEntry.minuteDown(330, r))
        assertEquals(320, TimeEntry.secondsDown(322, r))
        assertEquals(320, TimeEntry.typedMinutes(0, 0, r))
        assertEquals(840, TimeEntry.typedMinutes(0, 99, r))
    }

    @Test fun typedSecondsCarryIntoTheMinutes() {
        // typed 75 seconds with no minutes: 1:15 (a time within the limits of a 500 m)
        assertEquals(75, TimeEntry.typedSeconds(0, 75, 0..3600))
        // and a time under the limit of the distance is lifted to it
        assertEquals(80, TimeEntry.typedSeconds(0, 75, TimeEntry.limits(500)))
        // with 7 minutes the carry adds up: 7:75 is 8:15
        assertEquals(8 * 60 + 15, TimeEntry.typedSeconds(7 * 60 + 40, 75, r))
        assertEquals(7 * 60 + 20, TimeEntry.typedSeconds(7 * 60 + 40, 20, r))
        assertEquals(9 * 60 + 40, TimeEntry.typedMinutes(7 * 60 + 40, 9, r))
    }

    @Test fun theDefaultIsTwoThirtyPer500mWithinTheLimits() {
        assertEquals(600, TimeEntry.default(2000))
        assertEquals(150, TimeEntry.default(500))
        assertEquals(1800, TimeEntry.default(6000))
    }
}
