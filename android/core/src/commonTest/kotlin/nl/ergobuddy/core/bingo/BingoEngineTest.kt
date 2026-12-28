package nl.ergobuddy.core.bingo

import nl.ergobuddy.core.group.BingoDraw
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BingoEngineTest {
    private val go = 100_000L
    private val targets = List(5) { BingoTarget(130 + it * 5, 22 + it) }
    private fun engine(report: ((Int, Int, Int, Boolean) -> Unit)? = null) = BingoEngine(BingoLevel.MEDIUM, targets, null, report).also { it.start(go) }

    /** The power at which the machine shows exactly [split] seconds per 500 m. */
    private fun wattsFor(split: Int): Double = 2.80 / (split / 500.0).pow(3.0)

    private var count = 0
    /** The machine counts one stroke before the game: the first stroke of a machine has no rate to be judged by. */
    private fun seed(e: BingoEngine) {
        e.onSample(WorkoutSample(go - 3000, 100.0, 20.0, null, null, 0))
        e.onSample(WorkoutSample(go - 1500, 100.0, 20.0, null, null, 1))
        count = 1
    }
    private fun stroke(e: BingoEngine, t: Long, split: Int, spm: Int) = e.onSample(WorkoutSample(t, wattsFor(split), spm.toDouble(), 140.0, null, ++count))

    @Test fun theDrawnTargetOfTheMachineIsReallyShownAsThatSplit() {
        for (s in 110..165) assertEquals(s, Pace.splitSec(wattsFor(s)), "split $s")
    }

    @Test fun aStrokeWithExactlyTheTargetIsABingoAndTheRowCountsUp() {
        val e = engine()
        seed(e)
        val p = (1..3).map { stroke(e, go + it * 2000L, 130, 22).state.points }
        assertEquals(listOf(1, 3, 6), p)
        assertEquals(3, e.state(go + 7000).streak)
        stroke(e, go + 8000, 131, 22)
        assertEquals(0, e.state(go + 8000).streak)
        assertEquals(6, e.state(go + 8000).points)
        stroke(e, go + 10_000, 130, 22)
        assertEquals(7, e.state(go + 10_000).points)
    }

    @Test fun aRightSplitWithAWrongRateIsNotABingo() {
        val e = engine()
        seed(e)
        assertFalse(stroke(e, go + 1000, 130, 23).judged.single().hit)
        assertFalse(stroke(e, go + 2000, 129, 22).judged.single().hit)
        assertTrue(stroke(e, go + 3000, 130, 22).judged.single().hit)
    }

    @Test fun theRateIsRoundedToWholeStrokes() {
        val e = engine()
        seed(e)
        assertTrue(e.onSample(WorkoutSample(go + 1000, wattsFor(130), 22.4, null, null, 2)).judged.single().hit)
        assertFalse(e.onSample(WorkoutSample(go + 3000, wattsFor(130), 22.6, null, null, 3)).judged.single().hit)
    }

    @Test fun aJumpOfTheCounterEndsTheRowAndIsNotJudged() {
        val e = engine()
        seed(e)
        stroke(e, go + 1000, 130, 22)
        e.onSample(WorkoutSample(go + 5000, wattsFor(130), 22.0, null, null, count + 2)); count += 2
        assertEquals(0, e.state(go + 5000).streak)
        assertEquals(1, e.state(go + 5000).points)
        assertEquals(3, e.state(go + 5000).strokes)
    }

    @Test fun strokesInTheRestDoNotCountAndTheNextRoundStartsAtZero() {
        val e = engine()
        seed(e)
        stroke(e, go + 1000, 130, 22)
        val rest = stroke(e, go + 125_000, 130, 22)
        assertEquals(listOf(1), rest.roundsEnded.map { it.points })
        assertTrue(rest.judged.isEmpty())
        assertEquals(BingoPhase.REST, rest.state.phase)
        assertEquals(targets[1], rest.state.target)
        stroke(e, go + 149_000, 130, 22)
        val next = stroke(e, go + 150_000 + 1000, 135, 23)
        assertTrue(next.judged.single().hit)
        assertEquals(1, next.state.points)
        assertEquals(2, next.state.round)
    }

    @Test fun theScheduleIsTheOneOfTheGroupGame() {
        val e = engine()
        assertEquals(BingoPhase.WAITING, e.state(go - 1).phase)
        e.tick(go + 119_999)
        assertEquals(BingoPhase.ROUND, e.state(go + 119_999).phase)
        e.tick(go + 120_000)
        assertEquals(BingoPhase.REST, e.state(go + 120_000).phase)
        assertEquals(30_000, e.state(go + 120_000).msLeftInPhase)
        e.tick(go + 150_000)
        assertEquals(BingoPhase.ROUND, e.state(go + 150_000).phase)
        val last = go + 4 * 150_000L
        e.tick(last + 119_999)
        assertEquals(BingoPhase.ROUND, e.state(last + 119_999).phase)
        e.tick(last + 120_000)
        assertEquals(BingoPhase.FINISHED, e.state(last + 120_000).phase)
        assertEquals(5, e.attempt().rounds.size)
        assertTrue(e.attempt().complete)
    }

    @Test fun silenceMarksTheRoundAsInterruptedAndNotARecord() {
        val e = engine()
        e.onSample(WorkoutSample(go + 1000, 100.0, 20.0, null, null, 0))
        e.tick(go + 150_000)
        assertTrue(e.attempt().rounds.single().interrupted)
        assertFalse(BingoRecords.countsAsRecord(e.attempt().copy(rounds = List(5) { e.attempt().rounds.single().copy(round = it + 1) })))
    }

    @Test fun theGroupLayerGetsPointsStreakAndTheEndOfEveryRound() {
        val seen = ArrayList<List<Any>>()
        val e = engine { r, p, s, o -> seen += listOf(r, p, s, o) }
        seed(e)
        stroke(e, go + 1000, 130, 22); stroke(e, go + 3000, 130, 22)
        e.tick(go + 121_000)
        assertEquals(listOf<List<Any>>(listOf(0, 0, 0, false), listOf(0, 1, 1, false), listOf(0, 3, 2, false), listOf(0, 3, 2, true)), seen)
    }

    @Test fun theWordsOfTheMissFollowTheApprovedDirections() {
        val t = BingoTarget(130, 22)
        // too slow = more force, small up to 3 s; too fast = less force
        assertEquals(BingoMiss(1, false, 0, false), BingoEngine.missOf(133, 22, t))
        assertEquals(BingoMiss(1, true, 0, false), BingoEngine.missOf(134, 22, t))
        assertEquals(BingoMiss(-1, false, 0, false), BingoEngine.missOf(127, 22, t))
        assertEquals(BingoMiss(-1, true, 0, false), BingoEngine.missOf(120, 22, t))
        // rate too low = faster strokes (arrow up), too high = calmer (arrow down), small up to 2
        assertEquals(BingoMiss(0, false, 1, false), BingoEngine.missOf(130, 20, t))
        assertEquals(BingoMiss(0, false, 1, true), BingoEngine.missOf(130, 19, t))
        assertEquals(BingoMiss(0, false, -1, false), BingoEngine.missOf(130, 24, t))
        assertEquals(BingoMiss(0, false, -1, true), BingoEngine.missOf(130, 25, t))
    }

    @Test fun stoppingKeepsWhatWasRowedButNeverAsARecord() {
        val e = engine()
        seed(e)
        stroke(e, go + 1000, 130, 22)
        e.stop(go + 30_000)
        val a = e.attempt()
        assertEquals(1, a.rounds.size)
        assertTrue(a.interrupted)
        assertFalse(a.complete)
        assertEquals(BingoPhase.FINISHED, e.state(go + 31_000).phase)
    }

    @Test fun theGameIsStoredAndReadBackPerLevel() {
        val e = engine()
        seed(e)
        stroke(e, go + 1000, 130, 22)
        e.tick(go + 5 * 150_000L)
        val a = e.attempt()
        val back = BingoGameJson.from(BingoGameJson.toRecord(a))
        assertEquals(a, back)
        assertNull(BingoGameJson.from(GameRecordOf("slingshot")))
        assertNull(BingoGameJson.from(nl.ergobuddy.core.session.GameRecord("bingo", 1, "{damaged")))
        val rec = BingoRecorder().build(a, 1_000, 600, null)
        assertNotNull(rec)
        assertEquals(9, rec.blocks.size)
        val h = BingoHistory.of(listOf(rec), BingoLevel.MEDIUM)
        assertEquals(a.points, h.previous?.points)
        assertNull(h.best, "a game with a silence is no record")
        assertNull(BingoHistory.of(listOf(rec), BingoLevel.HARD).previous)
    }

    private fun GameRecordOf(type: String) = nl.ergobuddy.core.session.GameRecord(type, 1, "{}")

    /**
     * How often a steady rower hits: 24 strokes a minute, power 160 W with the stroke to stroke spread of a good rower (3 % in power, 0.4 strokes in rate),
     * against every target of the draw of every level. A target a steady rower does not row can never be hit, so the points depend on the draw.
     */
    @Test fun hitRateOfASteadySimulatedRower() {
        var seed = 12345L
        fun rnd(): Double { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 33).toDouble() / (1L shl 31)) }
        fun gauss() = (0 until 12).sumOf { rnd() } - 6.0
        val report = StringBuilder()
        for (level in BingoLevel.entries) {
            var hits = 0; var all = 0; var reachable = 0
            for (game in 0 until 200) {
                val targets = BingoDraw.targets(level, "sim", game.toLong(), 1000L * game)
                for (t in targets) {
                    // a rower who rows exactly this split and this rate, with the spread
                    val w = wattsFor(t.splitSec)
                    repeat(48) {
                        val split = Pace.splitSec(w * (1 + 0.03 * gauss()))
                        val rate = Math2.round(t.spm + 0.4 * gauss())
                        all++
                        if (split == t.splitSec && rate == t.spm) hits++
                    }
                    reachable++
                }
            }
            report.append("${level.id}: ${hits * 100.0 / all} % of the strokes of a rower who aims right\n")
            assertTrue(hits > 0)
        }
        println(report)
    }

    private object Math2 { fun round(v: Double) = kotlin.math.floor(v + 0.5).toInt() }

    @Test fun theFirstStrokeOfAMachineAndTheOneAfterARestartAreNotJudged() {
        val e = engine()
        e.onSample(WorkoutSample(go - 1000, 100.0, 20.0, null, null, 0))
        // an RP3 gave 46 a minute for its first stroke
        val first = e.onSample(WorkoutSample(go + 1000, wattsFor(130), 46.0, null, null, 1))
        assertTrue(first.judged.isEmpty())
        assertEquals(1, e.state(go + 1000).strokes)
        assertTrue(e.onSample(WorkoutSample(go + 3000, wattsFor(130), 22.0, null, null, 2)).judged.single().hit)
        // the machine restarts: the counter goes back, and the first stroke of the new count is not judged either
        e.onSample(WorkoutSample(go + 8000, 0.0, 0.0, null, null, 0))
        assertTrue(e.onSample(WorkoutSample(go + 10_000, wattsFor(130), 1.0, null, null, 1)).judged.isEmpty())
        assertTrue(e.onSample(WorkoutSample(go + 12_000, wattsFor(130), 22.0, null, null, 2)).judged.single().hit)
    }

    @Test fun aStrokeAfterALongPauseIsNotJudgedByItsRate() {
        val e = engine()
        seed(e)
        assertTrue(stroke(e, go + 1000, 130, 22).judged.single().hit)
        assertTrue(stroke(e, go + 40_000, 130, 22).judged.isEmpty())
        assertTrue(stroke(e, go + 42_000, 130, 22).judged.single().hit)
    }
}
