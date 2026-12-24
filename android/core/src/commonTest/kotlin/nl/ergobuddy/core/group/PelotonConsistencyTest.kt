package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Whatever happens in a group, what the screen says at one moment agrees with itself: place, line, list and block number. */
class PelotonConsistencyTest {
    private val workout = GroupWorkout(
        listOf(
            block(BlockKind.INTERVAL, 120), block(BlockKind.REST, 60), block(BlockKind.INTERVAL, 180), block(BlockKind.REST, 10),
            block(BlockKind.INTERVAL, 30), block(BlockKind.REST, 90), block(BlockKind.INTERVAL, 90),
        ),
    )

    private fun play(size: Int, seed: Int) {
        val random = Random(seed)
        val names = (0 until size).map { "p${it + 10}" }
        val room = Room(*names.toTypedArray(), workout = workout)
        val me = names[minOf(2, size - 1)]
        val presenter = PelotonPresenter(room.session(me))
        val quality = names.associateWith { random.nextDouble(0.3, 1.0) }
        val status = HashMap<String, RowingStatus>()
        room.joinAll()
        room.deliver(names[0], room.session(names[0]).start(room.now))
        val start = room.session(me).startAtMs!!
        // one falls silent for a while, one stops half way
        val silent = names.last().takeIf { it != me && it != names[0] }
        val leaver = names[1].takeIf { it != me && size > 3 }
        var left = false
        var checked = 0
        var step = 0
        while (room.now < start + workout.totalMs) {
            room.now += 500
            val position = room.now - start
            for ((id, session) in room.sessions) {
                val name = id.value
                if (random.nextInt(20) == 0 || name !in status) {
                    status[name] = if (random.nextDouble() < quality.getValue(name)) RowingStatus.IN_TARGET else RowingStatus.OFF_TARGET
                }
                session.observe(room.now, status.getValue(name))
                if (name == silent && position in 150_000..260_000) continue
                room.deliver(name, session.tick(room.now))
            }
            if (leaver != null && !left && position > 300_000) {
                left = true
                room.deliver(leaver, room.session(leaver).leave(room.now))
            }
            if (position < 0 || ++step % 2 != 0) continue
            check(presenter.frame(room.now), room.session(me), position, "$size people, seed $seed, at $position")
            checked++
        }
        assertTrue(checked > workout.totalMs / 1_000 - 5)
    }

    private fun check(frame: PelotonFrame, session: GroupSession, position: Long, at: String) {
        val index = workout.blockAt(position) ?: return
        assertTrue(frame.dots.zipWithNext().all { (a, b) -> b.position >= a.position }, "the line runs from last to first, $at")
        val ranked = frame.dots.filter { it.rank != null }
        for (a in ranked) {
            assertEquals(1 + ranked.count { it.rank!! < a.rank!! }, a.rank, "places count the dots ahead, $at: ${ranked.map { it.rank }}")
            assertTrue(ranked.none { it.rank!! < a.rank!! && it.position < a.position }, "a better place is further along, $at")
        }
        for (dot in frame.dots) assertEquals(session.lettersOf(dot.id)?.letters, dot.letters, "the starter's letters, $at")
        if (frame.label is RankLabel.Place) assertTrue(frame.dots.all { it.unplaced == (it.rank == null) }, "a dot without a place says so, $at")

        val label = frame.label
        if (label is RankLabel.Place) {
            val mine = frame.dots.single { it.you }
            assertEquals(mine.rank, label.rank, "the place beside the line is the own dot's, $at")
            assertEquals(ranked.size, label.of, "of as many as stand on the line, $at")
            val gap = label.gap
            if (gap is Gap.Behind) {
                val ahead = ranked.filter { it.rank!! < mine.rank!! }.maxOf { it.rank!! }
                assertTrue(ranked.any { it.rank == ahead && it.name == gap.name && it.letters == gap.letters }, "behind somebody on the line, $at")
            }
            if (gap is Gap.Ahead) assertEquals(1, label.rank, at)
        }
        if (frame.everyone.isNotEmpty()) {
            val after = frame.standingAfterBlock!!
            assertEquals((index - 1 downTo 0).first { workout.blocks[it].scored } + 1, after, "the standing is after the last work block, $at")
            val rows = frame.everyone.filter { it.rank != null }
            assertEquals(rows.map { it.rank }, rows.map { it.rank }.sortedBy { it }, "the list is in order, $at")
            assertEquals(ranked.size, rows.size, "the list and the line hold the same people, $at")
            for (row in rows) {
                val dot = frame.dots.single { it.id == row.id }
                assertEquals(dot.rank, row.rank, "list and line agree on a place, $at")
                assertEquals(dot.letters, row.letters, at)
            }
        }
        frame.blockOutcome?.let { assertEquals(index, it.blockNumber, "the result is of the block before this one, $at") }
    }

    @Test
    fun placeLineListAndBlockNumberAlwaysAgree() {
        for (size in listOf(2, 3, 6, 12, 20)) for (seed in 1..3) play(size, seed)
    }
}
