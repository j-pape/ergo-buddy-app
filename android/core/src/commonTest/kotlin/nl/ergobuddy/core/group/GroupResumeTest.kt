package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The app is closed during a group and opened again: the same place, with what was scored before. */
class GroupResumeTest {
    /** A new session for [name], with what the old one kept, given what the relay still has of the others. */
    private fun Room.again(name: String, kept: GroupProgress): GroupSession {
        val starter = session(name).starter
        val session = GroupSession(id(name), starter, name, workout)
        session.restore(kept)
        for ((other, from) in sessions) {
            if (other == id(name)) continue
            for (message in from.reconnected(now)) session.receive(other, message, now)
        }
        session.join(now)
        return session
    }

    private fun Room.started(): Long {
        joinAll()
        deliver("anna", session("anna").start(now))
        val start = session("anna").startAtMs!!
        run(start + 180_000)
        return start
    }

    @Test
    fun aRowerKeepsTheirScoreAndIsNotLate() {
        val room = Room("anna", "tom")
        val start = room.started()
        val before = room.session("tom").rankingData(room.now)!!
        val kept = room.session("tom").progress(room.now)
        room.now += 30_000
        val tom = room.again("tom", kept)
        val after = tom.rankingData(room.now)!!
        assertEquals(start, tom.startAtMs, "the start comes back through the relay")
        val block = 1
        assertEquals(before.scores[id("tom") to block]!!.inTargetMs, after.scores[id("tom") to block]!!.inTargetMs)
        val me = after.participants.single { it.id == id("tom") }
        assertTrue(!Standings.late(after, me))
        for (step in 0..20) tom.observe(room.now + step * 500, RowingStatus.IN_TARGET)
        val later = tom.rankingData(room.now + 10_000)!!.scores[id("tom") to block]!!
        assertEquals(before.scores[id("tom") to block]!!.inTargetMs + 10_000, later.inTargetMs, "both parts count, the gap does not")
    }

    @Test
    fun theStarterStillHasTheStartAndTheLetters() {
        val room = Room("anna", "tom")
        val start = room.started()
        val kept = room.session("anna").progress(room.now)
        room.now += 5_000
        val anna = room.again("anna", kept)
        assertEquals(start, anna.startAtMs)
        assertEquals(room.session("anna").givenLetters.map { it.letters to it.slot }, anna.givenLetters.map { it.letters to it.slot })
        assertEquals(GroupPhase.RUNNING, anna.phase(room.now))
    }
}
