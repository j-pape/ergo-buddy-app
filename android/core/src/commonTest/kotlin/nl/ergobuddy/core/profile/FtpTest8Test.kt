package nl.ergobuddy.core.profile

import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The 2 x 8 minute FTP test: the calculation, its limits and the comparison of the two blocks. */
class FtpTest8Test {
    private fun block(sec: Int, w: Double?) = FtpTest8.Block(sec, w)

    @Test fun ftpIsTheMeanOfTheTwoBlocksTimesZeroPointNine() {
        val r = FtpTest8.evaluate(block(480, 250.0), block(480, 230.0))!!
        assertEquals(240.0, r.avgPowerW)
        assertEquals(216, r.ftpW) // 240 x 0.90
    }

    @Test fun roundingIsHalfUpWithExactPercentArithmetic() {
        assertEquals(95, FtpTest8.evaluate(block(480, 100.0), block(480, 110.0))!!.ftpW, "105 x 0.90 = 94.5 rounds up")
        assertEquals(94, FtpTest8.evaluate(block(480, 100.0), block(480, 109.0))!!.ftpW, "104.5 x 0.90 = 94.05")
        assertEquals(200, FtpTest8.evaluate(block(480, 222.2), block(480, 222.3))!!.ftpW, "222.25 x 0.90 = 200.025")
    }

    @Test fun aBlockOf432SecondsCountsAndOf431DoesNot() {
        assertEquals(216, FtpTest8.evaluate(block(432, 240.0), block(432, 240.0))!!.ftpW)
        assertNull(FtpTest8.evaluate(block(431, 240.0), block(480, 240.0)))
        assertNull(FtpTest8.evaluate(block(480, 240.0), block(431, 240.0)))
        assertEquals(432, (FtpTest8.BLOCK_SEC * 0.9).toInt())
    }

    @Test fun neverAnFtpFromOneBlock() {
        assertNull(FtpTest8.evaluate(block(480, 240.0), null), "no second block")
        assertNull(FtpTest8.evaluate(block(480, 240.0), block(0, null)))
        assertNull(FtpTest8.evaluate(block(480, null), block(480, 240.0)), "no power in the first block")
        assertNull(FtpTest8.evaluate(block(480, 0.0), block(480, 240.0)))
        assertNull(FtpTest8.evaluate(block(0, null), block(480, 240.0)), "a first block that was never rowed")
    }

    @Test fun theSecondBlockComparedWithTheFirstInWholePercent() {
        assertEquals(-4, FtpTest8.comparison(250.0, 240.0))
        assertEquals(4, FtpTest8.comparison(250.0, 260.0))
        assertEquals(0, FtpTest8.comparison(250.0, 251.0), "0.4 percent rounds to nothing: about equal")
        assertEquals(0, FtpTest8.comparison(250.0, 250.0))
        assertEquals(-1, FtpTest8.comparison(200.0, 197.0), "1.5 percent lower rounds half up towards zero difference of -1")
        assertNull(FtpTest8.comparison(null, 240.0))
        assertNull(FtpTest8.comparison(250.0, null))
        assertNull(FtpTest8.comparison(0.0, 240.0))
    }

    // ---- the recorder gives the candidate of the stored session

    private val test8 = Workout(
        "FTP 8",
        listOf(
            Block("Warm", BlockKind.WARMUP, BlockDuration.Time(60)),
            Block("Test", BlockKind.TEST, BlockDuration.Time(480)),
            Block("Rust", BlockKind.REST, BlockDuration.Time(60)),
            Block("Test", BlockKind.TEST, BlockDuration.Time(480)),
            Block("Cool", BlockKind.COOLDOWN, BlockDuration.Time(60)),
        ),
    )

    private fun record(powerOf: (Int) -> Double?, seconds: Int, id: String? = FtpTest.EIGHT_MIN_ID) = run {
        val engine = WorkoutEngine(test8, EngineConfig(waitForFirstStroke = false))
        val rec = SessionRecorder(test8, id, EffectiveFtp(200, false))
        var strokes = 0
        var st = engine.start(0)
        for (s in 1..seconds) {
            strokes++
            val sample = WorkoutSample(s * 1000L, powerOf(s), 24.0, 140.0, distanceM = s * 4.0, strokeCount = strokes)
            st = engine.onSample(sample)
            rec.onSample(sample, st)
            if (st.status == RunStatus.FINISHED) break
        }
        rec.build(st.status == RunStatus.FINISHED, 1_000_000L, st.totalElapsedMs, st.blockResults)
    }

    // block 1 = seconds 61..540, rest 541..600, block 2 = 601..1080
    private fun two(first: Double, second: Double): (Int) -> Double? = { s -> when (s) { in 61..540 -> first; in 601..1080 -> second; else -> 100.0 } }

    @Test fun aCompletedTestGivesTheCandidateOfBothBlocks() {
        val r = record(two(250.0, 230.0), 1200)
        assertEquals(216, r.ftpCandidateW)
        assertEquals(listOf(250, 230), r.blocks.filter { it.kind == BlockKind.TEST }.map { it.avgPowerW })
    }

    @Test fun aSecondBlockThatWasNotRowedGivesNoCandidate() {
        assertNull(record(two(250.0, 230.0), 61 + 480 + 60 + 100).ftpCandidateW, "stopped 100 s into the second block")
        assertNull(record(two(250.0, 230.0), 61 + 480 + 30).ftpCandidateW, "stopped in the rest")
    }

    @Test fun aSecondBlockStoppedAtNinetyPercentStillCounts() {
        assertEquals(216, record(two(250.0, 230.0), 60 + 480 + 60 + 432).ftpCandidateW)
    }

    @Test fun theOtherWorkoutsKeepTheirOwnCalculation() {
        // the same blocks under another id are no 2 x 8 minute test: the first test block rules, with the 20 minute limits
        assertNull(record(two(250.0, 230.0), 1200, id = "x").ftpCandidateW)
    }

    // ---- the test in the library and what an FTP test means elsewhere

    @Test fun theTestIsInTheLibraryAsATestWithTwoBlocksAndNoWattTargets() {
        val t = WorkoutLibrary.byId("ftp-test-8")!!
        assertTrue(FtpTest.isTest(t.id))
        assertEquals(2, t.blocks.count { it.kind == BlockKind.TEST })
        assertTrue(t.blocks.filter { it.kind == BlockKind.TEST }.all { it.durationSec == 480 && it.target == null })
        assertTrue(t.blocks.all { it.target == null })
        assertEquals(WorkoutLibrary.byId("ftp-test-20")!!.blocks.take(8).map { it.name to it.durationSec }, t.blocks.take(8).map { it.name to it.durationSec }, "same warm-up")
        assertEquals(WorkoutLibrary.byId("ftp-test-20")!!.blocks.last().let { it.name to it.durationSec }, t.blocks.last().let { it.name to it.durationSec }, "same cool-down")
    }

    @Test fun theRampTestStaysTheDefaultAndEachTestHasItsAudience() {
        assertEquals("ramp-test", FtpTest.WORKOUT_ID)
        assertEquals(listOf("ramp-test", "ftp-test-8", "ftp-test-20"), FtpTest.CHOICE)
        assertEquals(FtpTestAudience.BEGINNERS, FtpTest.audience("ramp-test"))
        assertEquals(FtpTestAudience.GOOD_ROWERS, FtpTest.audience("ftp-test-8"))
        assertEquals(FtpTestAudience.PROS, FtpTest.audience("ftp-test-20"))
        assertNull(FtpTest.audience("duur-45"))
        assertFalse(FtpTest.isTest("ftp-test-9"))
    }
}
