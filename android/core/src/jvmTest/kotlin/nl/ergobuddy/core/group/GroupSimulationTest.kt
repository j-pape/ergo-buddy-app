package nl.ergobuddy.core.group

import nl.ergobuddy.core.group.GroupSimulation.Network
import nl.ergobuddy.core.group.GroupSimulation.Plan
import nl.ergobuddy.core.workout.BlockKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Seeded simulation; the numbers are written to core/build/group-simulation.txt. */
class GroupSimulationTest {
    private fun percentile(values: List<Double>, p: Double) = values.sorted().let { it[((it.size - 1) * p).toInt()] }

    private fun summary(name: String, r: GroupSimulation.Report): String {
        fun line(label: String, v: List<Double>) =
            "$label median ${percentile(v, 0.5).toInt()} p95 ${percentile(v, 0.95).toInt()} max ${v.max().toInt()} ms"
        val over = r.cueSpread.count { it > 50 } * 100 / r.cueSpread.size
        return "$name: ${line("block change spread", r.boundarySpread)}; ${line("countdown spread", r.cueSpread)}, $over% of numbers above 50 ms; " +
            "${line("error against reference", r.boundaryError)}; notice ${r.shortestNoticeMs} ms; jumps ${r.jumps}"
    }

    private fun report(name: String, text: String) {
        println(text)
        File("build").mkdirs()
        File("build/group-simulation-$name.txt").writeText(text + "\n")
    }

    private fun rankings(r: GroupSimulation.Report, phone: Int): Pair<List<Standing>, List<List<Standing>>> {
        val data = r.sessions.getValue(phone).rankingData(r.endMs)!!
        return Standings.overall(data) to data.workout.blocks.indices.filter { data.workout.blocks[it].scored }.map { Standings.block(data, it) }
    }

    private fun assertSameEnd(r: GroupSimulation.Report, phones: Iterable<Int>) {
        val first = phones.first()
        for (phone in phones) {
            assertEquals(GroupPhase.FINISHED, r.sessions.getValue(phone).phase(r.endMs), "phone $phone")
            assertEquals(rankings(r, first), rankings(r, phone), "phone $phone sees another ranking than phone $first")
        }
    }

    private fun ninetyMinutes(network: Network, seed: Int) = GroupSimulation(GroupSimulation.NINETY_MINUTES, network, seed).run()

    /** Asymmetry and audio delay show at once; no need to simulate an hour and a half (that is about drift, checked above). */
    private fun twentyMinutes(network: Network, seed: Int, audioDelayKnown: Boolean = true) = GroupSimulation(
        GroupWorkout(GroupSimulation.NINETY_MINUTES.blocks.take(5)), network, seed, audioDelayKnown = audioDelayKnown,
    ).run()

    @Test
    fun ninetyMinutesOnAGoodLocalNetworkStaysWithin30ms() {
        val r = ninetyMinutes(Network.LOCAL, 1)
        report("local", summary("local", r))
        assertTrue(r.boundarySpread.max() <= 30, "${r.boundarySpread.max()}")
        assertTrue(r.cueSpread.max() <= 50, "${r.cueSpread.max()}")
        assertTrue(r.shortestNoticeMs >= 1_000)
        assertSameEnd(r, 0 until 20)
    }

    @Test
    fun ninetyMinutesOverMobileInternetStaysWithin100ms() {
        val r = ninetyMinutes(Network.MOBILE, 2)
        report("mobile", summary("mobile", r))
        assertTrue(r.boundarySpread.max() <= 100, "${r.boundarySpread.max()}")
        assertTrue(r.shortestNoticeMs >= 1_000)
        assertSameEnd(r, 0 until 20)
    }

    @Test
    fun badUplinksAndUnknownAudioDelayAreReportedHonestly() {
        val bad = twentyMinutes(Network.BAD_MOBILE, 3)
        val unknownAudio = twentyMinutes(Network.LOCAL, 1, audioDelayKnown = false)
        report("hard", summary("bad mobile", bad) + "\n" + summary("local, audio delay unknown", unknownAudio))
        assertSameEnd(bad, 0 until 20)
        assertTrue(unknownAudio.cueSpread.max() > 50, "an unknown audio delay is heard")
    }

    private val short = GroupWorkout(
        listOf(GroupBlock(BlockKind.WARMUP, 60_000, true)) +
            (1..3).flatMap { listOf(GroupBlock(BlockKind.INTERVAL, 180_000, true), GroupBlock(BlockKind.REST, 60_000, false)) },
    )

    @Test
    fun everyFailureEndsWell() {
        val end = short.totalMs
        val plans = mapOf(
            0 to Plan(leavesAt = 400_000), // the starter
            1 to Plan(joinsAt = 150_000),
            2 to Plan(leavesAt = 200_000),
            3 to Plan(removedAt = 300_000),
            4 to Plan(offline = listOf(100_000L..160_000L)),
            5 to Plan(offline = listOf(end - 30_000..end + 20_000)),
            6 to Plan(offline = listOf(350_000L..Long.MAX_VALUE)),
            // misses the whole countdown
            7 to Plan(offline = listOf(-9_900L..30_000L)),
        )
        for ((seed, network) in listOf(Network.MOBILE, Network.BAD_MOBILE, Network.MOBILE.copy(loss = 0.2)).withIndex()) {
            val r = GroupSimulation(short, network, seed + 10, phoneCount = 10, plans = plans).run()
            val there = listOf(1, 4, 5, 7, 8, 9)
            assertSameEnd(r, there)
            val overall = rankings(r, 8).first.associateBy { it.id.value }
            assertEquals(NoRank.LEFT, overall.getValue("p0").noRank)
            assertEquals(NoRank.LEFT, overall.getValue("p2").noRank)
            assertTrue("p3" !in overall, "removed")
            assertEquals(GroupPhase.REMOVED, r.sessions.getValue(3).phase(r.endMs))
            assertTrue(overall.getValue("p1").late && overall.getValue("p1").rank != null, "late joiner ranked")
            assertEquals(NoRank.NOT_ENOUGH_DATA, overall.getValue("p6").noRank)
            // the lost connections repaired themselves: their own phones measured everything
            listOf("p4", "p5", "p7").forEach { assertTrue(overall.getValue(it).rank != null, "$it with $network: ${overall.getValue(it)}") }
        }
    }
}
