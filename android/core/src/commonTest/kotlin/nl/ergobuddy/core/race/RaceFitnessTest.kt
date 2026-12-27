package nl.ergobuddy.core.race

import nl.ergobuddy.core.fitness.FitnessBlock
import nl.ergobuddy.core.fitness.FitnessMeasurer
import nl.ergobuddy.core.fitness.FitnessSample
import nl.ergobuddy.core.fitness.FitnessWorkout
import nl.ergobuddy.core.fitness.HeartRateSource
import nl.ergobuddy.core.workout.BlockKind
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A race has no special rule for the Conditie measurement: the existing rules keep it out, because it has no warm-up and is rowed too hard. */
class RaceFitnessTest {
    private val ftp = 200

    private fun race(course: RaceCourse, watts: Double, bpm: Double): FitnessWorkout {
        val blocks = ArrayList<FitnessBlock>()
        val samples = ArrayList<FitnessSample>()
        var clock = 0
        for (leg in course.legs) {
            val sec = (leg.metres / 4.0).toInt() // about 4 m/s
            blocks += FitnessBlock(if (leg.hard) BlockKind.INTERVAL else BlockKind.REST, clock, clock + sec)
            for (t in clock until clock + sec) samples += FitnessSample(t, if (leg.hard) watts else 60.0, bpm, 30.0)
            clock += sec
        }
        return FitnessWorkout(0, "pm5", HeartRateSource.STRAP, false, ftp, 185, 55, blocks, samples)
    }

    @Test fun noRaceGivesAMeasurement() {
        for (course in RaceCourse.ALL) {
            // hard and fast: far above the intensity a measurement may have
            assertNull(FitnessMeasurer.measure(race(course, ftp * 1.15, 175.0)).measurement, course.id)
            // the same at a pace that is not too hard: still no warm-up in front of it
            assertNull(FitnessMeasurer.measure(race(course, ftp * 0.7, 140.0)).measurement, course.id + " steady")
        }
        assertTrue(RaceCourse.ALL.size == 5)
    }
}
