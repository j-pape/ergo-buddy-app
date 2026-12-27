package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The live games as a group: two phones and the relay, without a network. */
class GroupLiveTest {
    private class Phone(val id: String, starter: String, game: Game.Live) {
        val session = GroupSession(MemberId(id), MemberId(starter), id, game.plan)
        val live = GroupLive(session, game)
    }

    private class Room(game: Game.Live) {
        private val relay = GroupRelay(MemberId("a"))
        val a = Phone("a", "a", game)
        val b = Phone("b", "a", game)
        private val phones = listOf(a, b)
        var now = 1_000_000L

        init {
            phones.forEach { relay.join(MemberId(it.id)) }
            phones.forEach { send(it, it.session.join(now)) }
        }

        fun send(from: Phone, messages: List<GroupMessage>) {
            for (message in messages) {
                for (delivery in relay.receive(MemberId(from.id), GroupCodec.encode(message), now)) {
                    val to = phones.first { it.id == delivery.to.value }
                    send(to, to.session.receive(delivery.from, GroupCodec.decode(delivery.bytes)!!, now))
                }
            }
        }

        fun tick(ms: Long = 200, only: Phone? = null) {
            var left = ms
            while (left > 0) {
                now += 100
                left -= 100
                phones.filter { only == null || it === only }.forEach { send(it, it.session.tick(now)) }
            }
        }

        fun start() {
            send(a, a.session.start(now))
            tick(a.session.startAtMs!! - now + 200)
        }

        fun values(phone: Phone) = phone.live.players(now).map { it.value }
    }

    @Test
    fun whatIsReportedReachesTheOtherAtMostOnceASecondAndTheLastOneAtOnce() {
        val room = Room(Game.Tug)
        room.start()
        room.a.live.report(80, 80)
        room.tick()
        assertEquals(listOf(80, 0), room.values(room.b))
        room.a.live.report(90, 85)
        room.tick(300)
        assertEquals(listOf(80, 0), room.values(room.b), "not twice within a second")
        room.tick(1_000)
        assertEquals(listOf(90, 0), room.values(room.b))
        room.a.live.report(70, 82, final = true)
        room.tick()
        room.a.live.report(100, 90)
        room.tick(2_000)
        assertEquals(70, room.values(room.b).first(), "the last figure stays")
        assertTrue(room.b.live.players(room.now).first().final)
    }

    @Test
    fun aGameSaysNothingBeyondItsSentence() {
        assertEquals(1_234 to 0, Game.Climb.allowed(1_234, 77))
        assertEquals(5 to 0, Game.Command.allowed(5, 77))
        assertEquals(230 to 0, Game.Knockout(KnockoutMeasure.WATT).allowed(230, 77))
        assertEquals(100 to 40, Game.Dive(DiveRoute.REEF).allowed(150, 40))
        assertEquals(999 to 999, Game.Tug.allowed(5_000, 5_000))
        val room = Room(Game.Climb)
        room.start()
        room.a.live.report(322, 5_000)
        room.tick()
        assertEquals(0, room.b.live.players(room.now).first().score)
    }

    @Test
    fun theFirstDecisionStandsOnBothPhones() {
        val room = Room(Game.Tug)
        room.start()
        room.b.live.decide(0, 1)
        room.tick(only = room.b)
        room.a.live.decide(0, 0)
        room.tick()
        assertEquals(listOf(LiveVerdict(0, 1, null)), room.a.live.verdicts)
        assertEquals(listOf(LiveVerdict(0, 1, null)), room.b.live.verdicts)
    }

    @Test
    fun teamsAreTheStartersAndOnceMoreKeepsThemAndForgetsTheRest() {
        val room = Room(Game.Tug)
        assertEquals(emptyList(), room.b.live.assign(MemberId("a"), 1, room.now))
        room.send(room.a, room.a.live.assign(MemberId("a"), 0, room.now) + room.a.live.assign(MemberId("b"), 1, room.now))
        assertEquals(listOf<Int?>(0, 1), room.b.live.players(room.now).map { it.team })
        room.start()
        room.b.live.report(95, 95, final = true)
        room.b.live.decide(0, 1)
        room.tick()
        val first = room.a.session.startSeq
        room.send(room.a, room.a.session.end(room.now))
        room.tick()
        assertEquals(GroupPhase.FINISHED, room.b.session.phase(room.now))
        assertEquals(emptyList(), room.b.session.again(room.now), "only the starter")

        room.send(room.a, room.a.session.again(room.now))
        room.tick()
        assertNotEquals(first, room.b.session.startSeq)
        assertEquals(GroupPhase.COUNTDOWN, room.b.session.phase(room.now))
        for (phone in listOf(room.a, room.b)) {
            assertEquals(emptyList(), phone.live.verdicts)
            assertEquals(listOf(0, 0), room.values(phone))
            assertEquals(listOf<Int?>(0, 1), phone.live.players(room.now).map { it.team })
        }
        room.tick(room.a.session.startAtMs!! - room.now + 200)
        room.b.live.report(60, 60)
        room.tick()
        assertEquals(listOf(0, 60), room.values(room.a))
    }

    @Test
    fun aMessageOfTheGameBeforeIsNotTaken() {
        val room = Room(Game.Command)
        room.start()
        val start = room.a.session.startSeq!!
        room.b.session.receive(MemberId("a"), GroupMessage.Live(start - 1, 9, 0, false, true), room.now)
        assertEquals(listOf(0, 0), room.values(room.b))
        assertNull(room.b.live.teamOf(MemberId("a")))
    }
}
