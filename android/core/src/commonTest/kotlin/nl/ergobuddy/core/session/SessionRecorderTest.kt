package nl.ergobuddy.core.session

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionRecorderTest {
    /** Drives the engine with one sample per second and a constant power per block, feeding the recorder. */
    private fun run(workout: Workout, powerOf: (Int) -> Double?, seconds: Int, id: String? = "x", ftp: EffectiveFtp? = EffectiveFtp(200, false)): SessionRecord {
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false))
        val rec = SessionRecorder(workout, id, ftp)
        var strokes = 0
        var st = engine.start(0)
        for (s in 1..seconds) {
            strokes++
            val sample = WorkoutSample(s * 1000L, powerOf(s), 24.0, 140.0 + s % 2, distanceM = s * 4.0, strokeCount = strokes)
            st = engine.onSample(sample)
            rec.onSample(sample, st)
            if (st.status == RunStatus.FINISHED) break
        }
        return rec.build(st.status == RunStatus.FINISHED, 1_000_000L, st.totalElapsedMs, st.blockResults)
    }

    private val workout = Workout(
        "Test",
        listOf(
            Block("Warm", BlockKind.WARMUP, BlockDuration.Time(10), Target.Power(100, 140)),
            Block("Rust", BlockKind.REST, BlockDuration.Time(5)),
            Block("Hard", BlockKind.INTERVAL, BlockDuration.Time(10), Target.Power(200, 240)),
        ),
    )

    @Test
    fun completedRunHasAllBlocksAndAverages() {
        val r = run(workout, { s -> if (s < 10) 120.0 else if (s < 15) 50.0 else 220.0 }, 40)
        assertTrue(r.completed)
        assertEquals(25, r.durationSec)
        assertEquals(3, r.blocks.size)
        assertEquals(listOf("Warm", "Rust", "Hard"), r.blocks.map { it.name })
        assertEquals(120, r.blocks[0].avgPowerW)
        assertEquals(220, r.blocks[2].avgPowerW)
        assertEquals("100–140 W", r.blocks[0].targetText)
        assertEquals("", r.blocks[1].targetText)
        assertNull(r.blocks[1].inTargetPct)
        assertNotNull(r.blocks[2].inTargetPct)
        assertEquals(200, r.ftpUsedW)
        assertEquals("x", r.workoutId)
        assertEquals(1_000_000L, r.startedAtMs)
    }

    @Test
    fun samplesAreOnePerSecond() {
        val r = run(workout, { 150.0 }, 40)
        assertTrue(r.samples.size in 24..26)
        assertEquals(r.samples.map { it.tSec }.distinct(), r.samples.map { it.tSec })
        assertTrue(r.samples.zipWithNext().all { (a, b) -> b.tSec == a.tSec + 1 })
    }

    @Test
    fun distanceIsCoveredDuringTheWorkout() {
        val r = run(workout, { 150.0 }, 40)
        assertNotNull(r.distanceM)
        assertTrue(r.distanceM!! in 90..104)
    }

    @Test
    fun stoppedRunKeepsOnlyRowedBlocks() {
        val r = run(workout, { 150.0 }, 12)
        assertEquals(false, r.completed)
        assertEquals(2, r.blocks.size)
        assertEquals(12, r.durationSec)
    }

    @Test
    fun noPowerMeansNoAverage() {
        val r = run(workout, { null }, 40)
        assertNull(r.avgPowerW)
        assertNull(r.blocks[0].avgPowerW)
    }

    @Test
    fun noFtpIsRecordedAsNull() {
        val r = run(workout, { 150.0 }, 40, ftp = null)
        assertNull(r.ftpUsedW)
        assertEquals(false, r.ftpEstimated)
    }

    private val ftpWorkout = Workout(
        "FTP",
        listOf(
            Block("Warm", BlockKind.WARMUP, BlockDuration.Time(60), Target.Power(100, 140)),
            Block("Test", BlockKind.TEST, BlockDuration.Time(1200)),
            Block("Cool", BlockKind.COOLDOWN, BlockDuration.Time(60), Target.Power(80, 110)),
        ),
    )

    @Test
    fun completedFtpTestGivesACandidate() {
        val r = run(ftpWorkout, { s -> if (s in 60..1259) 210.0 else 100.0 }, 1400)
        assertEquals(200, r.ftpCandidateW) // 210 * 0.95 = 199.5 -> 200
        assertEquals("Zo hard mogelijk", r.blocks[1].targetText)
        assertNull(r.blocks[1].inTargetPct)
    }

    @Test
    fun ftpTestStoppedAfterNineteenMinutesStillCounts() {
        val r = run(ftpWorkout, { s -> if (s < 60) 100.0 else 200.0 }, 60 + 19 * 60)
        assertEquals(false, r.completed)
        assertEquals(190, r.ftpCandidateW)
    }

    @Test
    fun ftpTestStoppedTooEarlyGivesNoCandidate() {
        val r = run(ftpWorkout, { 200.0 }, 60 + 10 * 60)
        assertNull(r.ftpCandidateW)
    }

    @Test
    fun otherWorkoutsNeverGiveACandidate() {
        assertNull(run(workout, { 220.0 }, 40).ftpCandidateW)
    }
}
