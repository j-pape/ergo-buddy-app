package nl.ergobuddy.core.group

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Whatever the order of messages: the letters a phone shows for somebody are the same on every phone, differ per member, and never change. Phones
 * talk through a real [GroupRelay]; each connection delivers in order (as one socket does) but the connections are served at random, connections
 * drop with what was under way, the relay restarts, the starter's app is started again, people leave, come back and are removed.
 */
class GroupLettersTest {
    private class Phone(val id: MemberId, var session: GroupSession, val name: String) {
        var online = false
        var joined = false
        /** Messages of the replay still to come before this phone joins: the app waits for its clock, which the relay answers after them. */
        var joinAfter: Int? = null
        val up = ArrayDeque<ByteArray>()
        val down = ArrayDeque<Pair<MemberId, ByteArray>>()
        /** What this phone has ever shown, per member. */
        val shown = HashMap<MemberId, Pair<String, Int>>()
    }

    private class World(seed: Int) {
        val random = Random(seed)
        var relay = GroupRelay(id("p0"))
        var now = 1_000L
        val names = listOf("Mark", "Eva", "Eva", "Jos", "Joost", "Jos Pape", "E", "😀", "Maud", "Mark")
        val phones = ArrayList<Phone>()

        fun session(i: Int) = GroupSession(id("p$i"), id("p0"), names[i % names.size], testWorkout)

        fun add() {
            val i = phones.size
            phones += Phone(id("p$i"), session(i), names[i % names.size])
        }

        fun send(phone: Phone, messages: List<GroupMessage>) {
            if (phone.online) messages.forEach { phone.up += GroupCodec.encode(it) }
        }

        private fun forward(deliveries: List<GroupRelay.Delivery>) = deliveries.forEach { d ->
            phones.firstOrNull { it.id == d.to && it.online }?.down?.add(d.from to d.bytes)
        }

        fun connect(phone: Phone) {
            val first = relay.join(phone.id) ?: return
            phone.online = true
            forward(first)
            if (!phone.joined) {
                phone.joinAfter = first.size
                joinWhenReady(phone)
            } else {
                send(phone, phone.session.reconnected(now))
            }
        }

        private fun joinWhenReady(phone: Phone) {
            if (phone.joinAfter != 0 || !phone.online) return
            phone.joinAfter = null
            phone.joined = true
            send(phone, phone.session.join(now))
        }

        fun drop(phone: Phone) {
            phone.online = false
            phone.joinAfter = null
            phone.up.clear()
            phone.down.clear()
        }

        /** One message moves one hop. */
        fun step() {
            val busy = phones.filter { it.up.isNotEmpty() || it.down.isNotEmpty() }
            if (busy.isEmpty()) return
            val phone = busy.random(random)
            if (phone.up.isNotEmpty() && (phone.down.isEmpty() || random.nextBoolean())) {
                forward(relay.receive(phone.id, phone.up.removeFirst(), now))
            } else {
                val (from, bytes) = phone.down.removeFirst()
                send(phone, phone.session.receive(from, GroupCodec.decode(bytes)!!, now))
                phone.joinAfter?.let {
                    phone.joinAfter = maxOf(0, it - 1)
                    joinWhenReady(phone)
                }
            }
            check(phone)
        }

        fun tick() {
            now += 500
            phones.filter { it.joined }.forEach { send(it, it.session.tick(now)) }
        }

        fun check(phone: Phone) {
            val visible = phones.mapNotNull { phone.session.lettersOf(it.id)?.letters }
            assertEquals(visible.size, visible.toSet().size, "${phone.id.value} shows the same letters twice: $visible")
            for (other in phones) {
                val letters = phone.session.lettersOf(other.id) ?: continue
                val before = phone.shown.put(other.id, letters.letters to letters.slot)
                assertTrue(before == null || before == letters.letters to letters.slot, "${phone.id.value} saw ${other.id.value} change from $before to $letters")
            }
        }

        fun settle() {
            repeat(60) {
                tick()
                var guard = 0
                while (phones.any { it.up.isNotEmpty() || it.down.isNotEmpty() }) {
                    step()
                    check(++guard < 100_000) { "messages keep going" }
                }
            }
        }

        fun agreed() {
            val starter = phones.first()
            val all = phones.flatMap { p -> p.shown.entries.map { it.key to it.value } }.groupBy({ it.first }, { it.second })
            all.forEach { (member, seen) -> assertEquals(1, seen.toSet().size, "${member.value}: $seen") }
            val letters = all.values.map { it.first().first }
            assertEquals(letters.size, letters.toSet().size, "$letters")
            // everybody who is in the group and connected knows everybody else who is
            val there = phones.filter { it.online && it.session.phase(now) == GroupPhase.LOBBY }
            for (a in there) for (b in there) assertTrue(a.session.lettersOf(b.id) != null, "${a.id.value} does not know ${b.id.value}; starter ${starter.online}")
        }
    }

    /** The relay keeps what the starter gave out, so also a starter whose app was started again knows it. */
    @Test
    fun everyPhoneShowsTheSameLettersWhileTheRelayKeepsRunning() = whatever(relayRestarts = false)

    /** A restarted relay has forgotten; then the starter's phone says it again, from what it kept with its seat. */
    @Test
    fun everyPhoneShowsTheSameLettersAlsoWhenTheRelayRestarts() = whatever(relayRestarts = true)

    /** Even when the starter lost what it gave out, nobody ever sees the same letters twice; somebody may keep the neutral dot. */
    @Test
    fun neverTheSameLettersTwiceEvenWhenTheStarterForgot() = whatever(relayRestarts = true, restore = false)

    private fun whatever(relayRestarts: Boolean, restore: Boolean = relayRestarts) {
        for (seed in 0 until 300) {
            val world = World(seed)
            repeat(3) { world.add() }
            // two at the same moment
            world.phones.shuffled(world.random).forEach(world::connect)
            repeat(300) {
                val phone = world.phones.random(world.random)
                when (world.random.nextInt(40)) {
                    0 -> if (world.phones.size < 10) world.add().also { world.connect(world.phones.last()) }
                    1 -> if (phone.online) world.drop(phone)
                    2, 3 -> if (!phone.online) world.connect(phone)
                    4 -> if (relayRestarts) {
                        // the relay restarts and knows nothing
                        world.relay = GroupRelay(id("p0"))
                        world.phones.forEach(world::drop)
                        world.phones.shuffled(world.random).forEach(world::connect)
                    }
                    5 -> world.send(phone, phone.session.leave(world.now))
                    6 -> world.send(phone, phone.session.join(world.now).takeIf { phone.joined }.orEmpty())
                    7 -> if (phone != world.phones.first()) world.send(world.phones.first(), world.phones.first().session.remove(phone.id, world.now))
                    8 -> if (phone == world.phones.first() && !phone.online) {
                        // the starter's app is started again while the relay still has what it sent
                        val kept = phone.session.givenLetters
                        phone.session = world.session(0)
                        if (restore) phone.session.restoreLetters(kept)
                        phone.joined = false
                        phone.joinAfter = null
                        phone.shown.clear()
                        world.connect(phone)
                    }
                    9 -> world.tick()
                    else -> world.step()
                }
            }
            world.phones.filter { !it.online }.forEach(world::connect)
            world.settle()
            // without the restored letters the phones may differ; that each of them never shows doubles is checked at every step
            if (relayRestarts && !restore) continue
            try {
                world.agreed()
            } catch (e: AssertionError) {
                throw AssertionError("seed $seed: ${e.message}", e)
            }
        }
    }

    @Test
    fun nobodyGuesses() {
        val sanne = GroupSession(id("b"), id("a"), "Sanne", testWorkout)
        sanne.join(0)
        sanne.receive(id("a"), GroupMessage.Presence(1, "Mark", 0, ReadyChecks(), null, 0), 1)
        assertNull(sanne.lettersOf(id("a")))
        assertNull(sanne.lettersOf(id("b")))
        // only the starter gives them, and the first one given stays
        sanne.receive(id("c"), GroupMessage.Letters(1, id("b"), "XX", 3), 2)
        assertNull(sanne.lettersOf(id("b")))
        sanne.receive(id("a"), GroupMessage.Letters(2, id("b"), "SA", 1), 3)
        sanne.receive(id("a"), GroupMessage.Letters(3, id("b"), "SN", 2), 4)
        assertEquals("SA", sanne.lettersOf(id("b"))?.letters)
    }

    @Test
    fun theStarterGivesThemInTheOrderTheyHearOfPeople() {
        val room = Room("mark", "eva", "eva2")
        room.joinAll()
        val mark = room.session("mark")
        assertEquals("MA" to 0, mark.lettersOf(id("mark"))?.let { it.letters to it.slot })
        for (name in listOf("mark", "eva", "eva2")) {
            val there = room.session("eva").lettersOf(id(name))
            assertEquals(mark.lettersOf(id(name))?.let { it.letters to it.slot }, there?.let { it.letters to it.slot })
        }
    }
}
