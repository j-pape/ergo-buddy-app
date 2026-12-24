package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GroupSessionTest {
    private fun Room.startNow() {
        joinAll()
        deliver("mark", session("mark").start(now))
    }

    private fun Room.finalRows(name: String) = session(name).let { s -> Standings.overall(s.rankingData(now)!!) }

    @Test
    fun lobbyStartAndScheduleOnEveryPhone() {
        val room = Room("mark", "sanne", "tom")
        room.joinAll()
        room.deliver("sanne", room.session("sanne").setChecks(ReadyChecks(true, true, true, true), room.now))
        assertEquals(listOf("mark", "sanne", "tom"), room.session("tom").members(room.now).map { it.name })
        assertEquals(true, room.session("mark").members(room.now)[1].checks.ready)
        assertTrue(room.session("sanne").start(room.now).isEmpty(), "only the starter starts")

        room.deliver("mark", room.session("mark").start(room.now))
        assertTrue(room.session("mark").missingStartAcks(room.now).isEmpty())
        val start = room.session("mark").startAtMs!!
        assertEquals(room.now + GroupConfig.DEFAULT_START_LEAD_MS, start)
        room.sessions.values.forEach {
            assertEquals(start, it.startAtMs)
            assertEquals(GroupPhase.COUNTDOWN, it.phase(room.now))
            assertEquals(GroupPhase.RUNNING, it.phase(start))
            assertEquals(GroupPhase.FINISHED, it.phase(start + testWorkout.totalMs))
        }
    }

    @Test
    fun aCancelledStartGoesBackToTheLobby() {
        val room = Room("mark", "sanne")
        room.startNow()
        room.deliver("mark", room.session("mark").cancelStart(room.now + 1))
        assertEquals(GroupPhase.LOBBY, room.session("sanne").phase(room.now + 20_000))
    }

    @Test
    fun everyoneEndsWithTheSameRanking() {
        val room = Room("mark", "sanne", "tom")
        room.startNow()
        val start = room.session("mark").startAtMs!!
        room.run(start + testWorkout.totalMs + 10_000, { name, t ->
            when {
                name == "mark" -> RowingStatus.IN_TARGET
                name == "sanne" && (t / 10_000) % 2 == 0L -> RowingStatus.IN_TARGET
                else -> RowingStatus.OFF_TARGET
            }
        })
        val rows = room.finalRows("mark")
        assertEquals(listOf("mark", "sanne", "tom"), rows.map { it.id.value })
        assertEquals(rows, room.finalRows("sanne"))
        assertEquals(rows, room.finalRows("tom"))
    }

    @Test
    fun theStarterLeavesAndTheRestGoesOn() {
        val room = Room("mark", "sanne", "tom")
        room.startNow()
        val start = room.session("mark").startAtMs!!
        room.run(start + 100_000)
        room.deliver("mark", room.session("mark").leave(room.now))
        room.run(start + testWorkout.totalMs + 5_000)
        assertEquals(GroupPhase.LEFT, room.session("mark").phase(room.now))
        assertEquals(GroupPhase.FINISHED, room.session("sanne").phase(room.now))
        val rows = room.finalRows("sanne")
        assertEquals(NoRank.LEFT, rows.first { it.id.value == "mark" }.noRank)
        assertEquals(rows, room.finalRows("tom"))
    }

    @Test
    fun onlyTheStarterDirectsAndRemovingSticks() {
        val room = Room("mark", "sanne", "tom")
        room.joinAll()
        val sanne = room.session("sanne")
        sanne.receive(id("tom"), GroupMessage.Start(9, 50_000, testWorkout.fingerprint), room.now)
        sanne.receive(id("tom"), GroupMessage.Remove(10, id("sanne")), room.now)
        sanne.receive(id("tom"), GroupMessage.End(11, 1), room.now)
        assertNull(sanne.startAtMs)
        assertEquals(GroupPhase.LOBBY, sanne.phase(room.now))

        room.deliver("mark", room.session("mark").remove(id("tom"), room.now))
        assertEquals(GroupPhase.REMOVED, room.session("tom").phase(room.now))
        assertEquals(2, sanne.members(room.now).size)
        room.deliver("tom", listOf(GroupMessage.Presence(1_000_000, "tom", 0, ReadyChecks(), null, 0)))
        assertEquals(2, sanne.members(room.now).size)
    }

    @Test
    fun aRemovedMemberWhoGotBackInIsRemovedAgain() {
        val room = Room("mark", "sanne", "tom")
        room.joinAll()
        room.session("mark").remove(id("tom"), room.now)

        // the removal never arrived (a relay that restarted did not know tom yet); tom's next sign of life brings it again
        room.deliver("tom", listOf(GroupMessage.Presence(1_000_000, "tom", 0, ReadyChecks(), null, 0)))

        assertEquals(GroupPhase.REMOVED, room.session("tom").phase(room.now))
        assertEquals(2, room.session("sanne").members(room.now).size)
    }

    @Test
    fun theStarterEndsForEveryone() {
        val room = Room("mark", "sanne")
        room.startNow()
        val start = room.session("mark").startAtMs!!
        room.run(start + 150_000)
        room.deliver("mark", room.session("mark").end(room.now))
        room.run(room.now + 5_000)
        val data = room.session("sanne").rankingData(room.now)!!
        assertEquals(start + 150_000, data.endAtMs)
        assertEquals(GroupPhase.FINISHED, room.session("sanne").phase(room.now))
        assertEquals(listOf(1, 1), Standings.overall(data).map { it.rank })
    }

    @Test
    fun doubleAndOldMessagesDoNoHarm() {
        val s = GroupSession(id("b"), id("a"), "b", testWorkout)
        s.join(0)
        val newer = GroupMessage.Presence(20, "new", 5, ReadyChecks(true), null, 0)
        val older = GroupMessage.Presence(10, "old", 5, ReadyChecks(), null, 0)
        listOf(newer, older, newer).forEach { s.receive(id("a"), it, 100) }
        assertEquals("new", s.members(100).first { it.id == id("a") }.name)
        s.receive(id("a"), GroupMessage.Start(30, 9_000, testWorkout.fingerprint), 100)
        s.receive(id("a"), GroupMessage.Start(29, null, testWorkout.fingerprint), 100)
        assertEquals(9_000L, s.startAtMs)
    }

    @Test
    fun anotherVersionOfTheWorkoutIsNoticed() {
        val s = GroupSession(id("b"), id("a"), "b", testWorkout)
        s.receive(id("a"), GroupMessage.Start(1, 9_000, 1), 100)
        assertNull(s.startAtMs)
        assertTrue(s.workoutMismatch)
    }

    @Test
    fun theGroupHoldsTwentyPeople() {
        val room = Room(*Array(21) { "p$it" })
        room.joinAll()
        room.sessions.values.forEach { assertEquals(20, it.members(room.now).size) }
        assertEquals(GroupPhase.FULL, room.session("p20").phase(room.now))

        val relay = GroupRelay(id("p0"))
        assertEquals(20, (0..20).count { relay.join(id("p$it")) != null })
    }

    @Test
    fun theRelayKeepsTheNewestAndChecksTheSender() {
        val relay = GroupRelay(id("a"))
        relay.join(id("a"))
        relay.join(id("b"))
        fun send(from: String, m: GroupMessage) = relay.receive(id(from), GroupCodec.encode(m), 500)
        assertTrue(send("b", GroupMessage.Start(1, 9_000, 0)).isEmpty())
        assertTrue(send("b", GroupMessage.Pong(1, 2, 3, 4)).isEmpty())
        assertEquals(GroupMessage.Pong(1, 2, 500, 500), GroupCodec.decode(send("b", GroupMessage.Ping(1, 2)).single().bytes))
        send("a", GroupMessage.Start(2, 9_000, 0))
        assertTrue(send("a", GroupMessage.Start(1, null, 0)).isEmpty(), "older")
        // a presence without the start gets it (again)
        val answer = send("b", GroupMessage.Presence(3, "b", 0, ReadyChecks(), null, 0))
        assertEquals(listOf(id("a"), id("b"), id("b")), answer.map { it.to }, "forwarded, the start, and a repeat")
        val replay = relay.join(id("c"))!!
        assertEquals(2, replay.size)
        assertTrue(relay.receive(id("x"), GroupCodec.encode(GroupMessage.Ping(1, 2)), 0).isEmpty(), "not a member")
    }
}
