package nl.ergobuddy.group

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The close codes and reconnecting of contracts/group/README.md, on virtual time. The real relay is in `RealRelayTest`. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupConnectionTest {
    private class FakeLink : RelayLink {
        val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        val sent = ArrayList<ByteArray>()
        var code: Int? = null
        var closed = false

        fun drop(withCode: Int?) {
            code = withCode
            incoming.close()
        }

        override suspend fun receive(): ByteArray? = incoming.receiveCatching().getOrNull()
        override fun send(bytes: ByteArray) {
            sent += bytes
        }
        override suspend fun closeCode() = code
        override suspend fun close() {
            closed = true
            incoming.close()
        }
    }

    /** Answers each dial with the next of [plan]; with nothing planned a new link opens. */
    private class FakeDialer(private val time: () -> Long) : RelayDialer {
        val plan = ArrayDeque<Dial>()
        val links = ArrayList<FakeLink>()
        val tickets = ArrayList<String>()
        val times = ArrayList<Long>()

        override suspend fun dial(url: String, ticket: String): Dial {
            tickets += ticket
            times += time()
            return plan.removeFirstOrNull() ?: Dial.Open(FakeLink().also { links += it })
        }
    }

    private class Setup(scope: TestScope) {
        val dialer = FakeDialer { scope.currentTime }
        val renewals = ArrayDeque<GroupResult<String>>()
        var renewed = 0
        val frames = ArrayList<Pair<String, List<Byte>>>()
        var opened = 0
        val connection = GroupConnection(
            dialer, "wss://ergo-buddy.nl/groep/ws", "ticket-1",
            renew = {
                renewed++
                renewals.removeFirstOrNull() ?: GroupResult.Ok("ticket-2")
            },
            scope = scope.backgroundScope,
            onFrame = { from, bytes -> frames += from.value to bytes.toList() },
            onOpen = { opened++ },
        )
    }

    private fun TestScope.started(configure: Setup.() -> Unit = {}): Setup = Setup(this).also {
        it.configure()
        it.connection.start()
        runCurrent()
    }

    private val Setup.state get() = connection.state.value

    @Test
    fun nothingOpensBeforeTheStart() = runTest {
        val setup = Setup(this)
        setup.connection.send(byteArrayOf(1))
        advanceTimeBy(60_000)
        assertEquals(0, setup.dialer.tickets.size)
    }

    @Test
    fun framesCarryTheSenderAndNonsenseIsIgnored() = runTest {
        val setup = started()
        val link = setup.dialer.links.single()
        listOf(byteArrayOf(), byteArrayOf(0, 1), byteArrayOf(5, 97), byteArrayOf(1, 32, 7)).forEach(link.incoming::trySend)
        link.incoming.trySend(byteArrayOf(2, 'a'.code.toByte(), 'b'.code.toByte(), 9, 8))
        runCurrent()
        assertEquals(listOf("ab" to listOf<Byte>(9, 8)), setup.frames)
        assertEquals(ConnectionState.Online, setup.state)
    }

    @Test
    fun aRestartedRelayOrALostNetworkIsReconnectedAndEverythingSentAgain() = runTest {
        for (code in listOf(1012, null)) {
            val setup = started()
            setup.dialer.links[0].drop(code)
            runCurrent()
            assertEquals(ConnectionState.Reconnecting, setup.state)
            advanceTimeBy(501)
            assertEquals(ConnectionState.Online, setup.state)
            assertEquals(2, setup.opened)
            setup.connection.send(byteArrayOf(1))
            assertEquals(1, setup.dialer.links[1].sent.size)
        }
    }

    @Test
    fun theWaitDoublesUpToTenSecondsAndStartsOverAfterAGoodConnection() = runTest {
        val setup = started { repeat(8) { dialer.plan.add(Dial.Failed) } }
        advanceTimeBy(60_000)
        val waits = setup.dialer.times.zipWithNext { a, b -> b - a }
        listOf(500L, 1_000, 2_000, 4_000, 8_000, 10_000, 10_000, 10_000).forEachIndexed { i, full ->
            assertTrue(waits[i] in full / 2..full, "wait $i was ${waits[i]}")
        }
        advanceTimeBy(10_000)
        val before = currentTime
        setup.dialer.links.last().drop(null)
        advanceTimeBy(501)
        assertTrue(setup.dialer.times.last() - before <= 500)
    }

    @Test
    fun theCodesThatSayStopEndItForGood() = runTest {
        val codes = mapOf(4000 to GroupEnd.REPLACED, 4001 to GroupEnd.FULL, 4003 to GroupEnd.REMOVED, 4010 to GroupEnd.EXPIRED)
        for ((code, why) in codes) {
            val setup = started()
            setup.dialer.links[0].drop(code)
            advanceTimeBy(60_000)
            assertEquals(ConnectionState.Ended(why), setup.state, "$code")
            assertEquals(1, setup.dialer.tickets.size, "$code")
            setup.connection.start()
            setup.connection.send(byteArrayOf(1))
            advanceTimeBy(60_000)
            assertEquals(1, setup.dialer.tickets.size, "$code")
            assertTrue(setup.dialer.links[0].sent.isEmpty(), "$code")
        }
    }

    @Test
    fun sendingTooMuchIsTriedOnceMoreOnly() = runTest {
        for (code in listOf(4008, 1009)) {
            val setup = started()
            setup.dialer.links[0].drop(code)
            advanceTimeBy(501)
            assertEquals(ConnectionState.Online, setup.state)
            setup.dialer.links[1].drop(code)
            advanceTimeBy(60_000)
            assertEquals(ConnectionState.Ended(GroupEnd.REFUSED), setup.state)
            assertEquals(2, setup.dialer.tickets.size)
        }
    }

    @Test
    fun aRefusedTicketIsRenewedForTheSamePlaceOnce() = runTest {
        val setup = started { dialer.plan.add(Dial.TicketRefused) }
        assertEquals(listOf("ticket-1", "ticket-2"), setup.dialer.tickets)
        assertEquals(ConnectionState.Online, setup.state)

        val again = started {
            dialer.plan.add(Dial.TicketRefused)
            dialer.plan.add(Dial.TicketRefused)
        }
        advanceTimeBy(60_000)
        assertEquals(ConnectionState.Ended(GroupEnd.REFUSED), again.state)
        assertEquals(1, again.renewed)
    }

    @Test
    fun renewingFailsAsTheServerSays() = runTest {
        val ends = mapOf(
            GroupProblem.NOT_FOUND to GroupEnd.EXPIRED, GroupProblem.OFF to GroupEnd.EXPIRED,
            GroupProblem.APP_TOO_OLD to GroupEnd.REFUSED, GroupProblem.INVALID to GroupEnd.REFUSED,
        )
        for ((problem, why) in ends) {
            val setup = started {
                dialer.plan.add(Dial.TicketRefused)
                renewals.add(GroupResult.Failed(problem))
            }
            assertEquals(ConnectionState.Ended(why), setup.state, "$problem")
        }
        // no network: try again later
        val offline = started {
            dialer.plan.add(Dial.TicketRefused)
            dialer.plan.add(Dial.TicketRefused)
            renewals.add(GroupResult.Failed(GroupProblem.OFFLINE))
        }
        advanceTimeBy(5_000)
        assertEquals(ConnectionState.Online, offline.state)
        assertEquals(2, offline.renewed)
    }

    @Test
    fun leavingClosesAndNothingFollows() = runTest {
        val setup = started()
        setup.connection.send(byteArrayOf(1))
        setup.connection.leave()
        advanceTimeBy(60_000)
        assertEquals(ConnectionState.Ended(GroupEnd.LEFT), setup.state)
        assertTrue(setup.dialer.links[0].closed)
        assertEquals(1, setup.dialer.tickets.size)
        setup.connection.send(byteArrayOf(2))
        assertEquals(1, setup.dialer.links[0].sent.size)
    }

    @Test
    fun leavingWhileWaitingToReconnectStopsTheAttempts() = runTest {
        val setup = started { repeat(5) { dialer.plan.add(Dial.Failed) } }
        setup.connection.leave()
        advanceTimeBy(60_000)
        assertEquals(1, setup.dialer.tickets.size)
        assertNull(setup.dialer.links.firstOrNull())
    }
}
