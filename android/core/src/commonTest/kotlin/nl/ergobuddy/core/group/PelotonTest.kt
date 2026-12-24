package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PelotonTest {
    /** [quality] = share of the time someone is in target (in turns of 20 s). */
    private class Scene(size: Int, val workout: GroupWorkout = testWorkout) {
        val names = (0 until size).map { "p${it + 10}" }
        val room = Room(*names.toTypedArray(), workout = workout)
        val me = names[minOf(2, size - 1)]
        val presenter = PelotonPresenter(room.session(me))
        val frames = ArrayList<Pair<Long, PelotonFrame>>()
        var start = 0L

        fun status(name: String, t: Long): RowingStatus {
            val quality = names.size - names.indexOf(name)
            return if ((t / 1_000) % (names.size + 1) < quality) RowingStatus.IN_TARGET else RowingStatus.OFF_TARGET
        }

        fun play(): Scene {
            room.joinAll()
            room.deliver(names[0], room.session(names[0]).start(room.now))
            start = room.session(me).startAtMs!!
            room.run(start + workout.totalMs + 10_000, ::status) { frames += (it - start) to presenter.frame(it) }
            return this
        }

        fun at(position: Long) = frames.first { it.first >= position }.second
    }

    @Test
    fun aBlockGoesFromTogetherToRaceToResultToRest() {
        val scene = Scene(6).play()
        assertEquals(PelotonMode.CALM, scene.at(30_000).mode, "warm-up: no race")
        assertNull(scene.at(30_000).label)

        val together = scene.at(70_000)
        assertEquals(PelotonMode.TOGETHER, together.mode)
        assertEquals(RankLabel.Together(6), together.label)
        assertTrue(together.dots.all { it.letters != null }, "everyone has letters, also close together")

        val race = scene.at(200_000)
        assertEquals(PelotonMode.RACE, race.mode)
        val label = assertIs<RankLabel.Place>(race.label)
        assertEquals(3, label.rank)
        assertEquals(6, label.of)
        assertIs<Gap.Behind>(label.gap)
        assertEquals(6, race.dots.mapNotNull { it.letters }.toSet().size, "six dots, six different pairs")
        // the colour is the one the starter gave, the same on every phone
        assertEquals(race.dots.map { scene.room.session(scene.names[0]).lettersOf(it.id)?.slot }, race.dots.map { it.colorIndex })
        val positions = race.dots.map { it.position }
        assertEquals(positions.sorted(), positions)
        assertTrue(positions.all { it in 0.0..1.0 })
        assertTrue(positions.zipWithNext().all { (a, b) -> b - a >= GroupConfig.SPACING_FEW - 1e-9 })

        val outcome = assertNotNull(scene.at(301_000).blockOutcome)
        assertEquals(2, outcome.blockNumber)
        assertEquals(3, outcome.rank)
        assertEquals(listOf("p10"), outcome.winners)

        val rest = scene.at(310_000)
        assertEquals(PelotonMode.REST, rest.mode)
        assertEquals(6, rest.restRows.size)
        assertEquals(2, rest.standingAfterBlock)
        assertEquals(true, assertIs<RankLabel.Place>(rest.label).total)

        // 30 s work block: no race, a result afterwards, but no spoken line
        assertEquals(PelotonMode.TOGETHER, scene.at(690_000).mode)
        assertEquals(PelotonMode.SHORT_REST, scene.at(665_000).mode)
        assertTrue(scene.at(665_000).restRows.isEmpty())
    }

    @Test
    fun oneSpokenLinePerWorkBlockOfAMinuteOrMore() {
        val scene = Scene(6).play()
        val lines = scene.frames.filter { it.second.coachLine != null }
        assertEquals(listOf(CoachLine.THIRD, CoachLine.THIRD), lines.map { it.second.coachLine })
        assertTrue(lines.first().first in 300_000..302_500)
    }

    @Test
    fun theFinalResultShowsWinsAndTheStrongestBlock() {
        val result = assertNotNull(Scene(6).play().frames.last().second.result)
        assertEquals(6, result.rows.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), result.rows.map { it.rank })
        assertEquals(listOf(2, 4), result.rows.first().wonBlocks)
        assertNotNull(result.strongestBlock)
        assertEquals(false, result.provisional)
    }

    @Test
    fun lettersWithTwoTwelveAndTwentyPeople() {
        val workout = GroupWorkout(listOf(block(BlockKind.INTERVAL, 120), block(BlockKind.REST, 60)))
        val two = Scene(2, workout).play()
        assertEquals(2, two.at(90_000).dots.count { it.letters != null })
        for (size in listOf(12, 20)) {
            val scene = Scene(size, workout).play()
            val race = scene.at(100_000)
            assertEquals(size, race.dots.size)
            assertEquals(size, race.dots.mapNotNull { it.letters }.toSet().size, "nobody is nameless with $size")
            val positions = race.dots.map { it.position }
            assertTrue(positions.zipWithNext().all { (a, b) -> b >= a } && positions.all { it in 0.0..1.0 })
            val rows = scene.at(150_000).restRows
            if (size == 12) assertEquals(12, rows.size) else assertTrue(rows.any { it is RestRow.Others } && rows.size <= 9)
            assertEquals(size, scene.at(150_000).everyone.size, "a tap shows everybody")
        }
    }

    @Test
    fun aPlaceNobodyRowedInIsNotCountedNorListed() {
        val room = Room("me", "tom", "ghost")
        room.joinAll()
        // the ghost is a phone that came twice: its first place says nothing any more, one of them by leaving
        room.deliver("ghost", room.session("ghost").leave(room.now))
        room.deliver("me", room.session("me").start(room.now))
        val start = room.session("me").startAtMs!!
        val presenter = PelotonPresenter(room.session("me"))
        while (room.now < start + testWorkout.totalMs + 10_000) {
            room.now += 500
            for (name in listOf("me", "tom")) {
                val session = room.session(name)
                session.observe(room.now, RowingStatus.IN_TARGET)
                room.deliver(name, session.tick(room.now))
            }
            val frame = presenter.frame(room.now)
            if (room.now in start + 1_000..start + testWorkout.totalMs) {
                assertEquals(2, frame.rowers)
                assertTrue(frame.gone.none { it.name == "ghost" })
            }
        }
        assertEquals(listOf("me", "tom"), presenter.frame(room.now).result!!.rows.map { it.name }.sorted())
    }

    @Test
    fun aSilentMemberFadesThenGoesAndReturnsQuietly() {
        val room = Room("me", "tom", "eva")
        room.joinAll()
        room.deliver("me", room.session("me").start(room.now))
        val me = room.session("me")
        val start = me.startAtMs!!
        val presenter = PelotonPresenter(me)
        room.run(start + 100_000)
        fun tomAt(afterSilence: Long): PelotonFrame {
            // time passes for this phone only, so nothing of the others arrives
            return presenter.frame(room.now + afterSilence)
        }
        assertEquals(false, tomAt(0).dots.first { it.name == "tom" }.stale)
        assertEquals(true, tomAt(6_000).dots.first { it.name == "tom" }.stale)
        val gone = tomAt(21_000)
        assertEquals(listOf("tom", "eva"), gone.gone.map { it.name })
        assertTrue(gone.gone.all { !it.left && it.letters != null }, "no connection is not the same as having left")
        room.run(room.now + 30_000)
        assertTrue(presenter.frame(room.now).gone.isEmpty())
    }

    @Test
    fun aPhoneThatHearsNobodyShowsNoPlace() {
        val room = Room("me", "tom", "eva")
        room.joinAll()
        room.deliver("me", room.session("me").start(room.now))
        val start = room.session("me").startAtMs!!
        val presenter = PelotonPresenter(room.session("me"))
        // in a race and in the rest after it
        for (position in listOf(testWorkout.startOf(1) + 150_000, testWorkout.startOf(2) + 8_000)) {
            room.run(start + position)
            assertTrue(presenter.frame(room.now).label is RankLabel.Place, "$position")
            for (silence in listOf(6_000L, 21_000L)) {
                val frame = presenter.frame(room.now + silence)
                assertEquals(null, frame.label)
                assertTrue(frame.restRows.isEmpty() && frame.blockOutcome == null && frame.coachLine == null)
            }
        }
    }
}
