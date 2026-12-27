package nl.ergobuddy.group

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.profile.UserProfile
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import nl.ergobuddy.core.tug.TugResult
import nl.ergobuddy.core.tug.TugRules

/**
 * A whole race of two apps against the real website and relay, from making it to the standing: the app's controller, API client and relay dialer on both
 * sides. Needs the two servers of a local trial (android/build/group-test.properties); without them it does nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealTugTrialTest {
    private val properties = File("../build/group-test.properties").takeIf { it.isFile }?.let { file -> Properties().apply { file.reader().use(::load) } }

    private val job = Job()
    private val scope = CoroutineScope(job + Dispatchers.Default.limitedParallelism(1))

    private fun monotonic() = System.nanoTime() / 1_000_000

    private fun controller(api: GroupApi, dialer: RelayDialer, token: String?) = GroupController(
        api, dialer,
        object : GroupProfile {
            override suspend fun profile() = UserProfile(name = "Trial", birthYear = 1986, weightKg = 78.0, heightCm = 180)
            override suspend fun deviceToken() = token
            override val currentYear = 2026
        },
        ::monotonic, scope,
    )

    private suspend fun await(what: String, seconds: Int, done: () -> Boolean) = runCatching {
        withTimeout(seconds * 1000L) { while (!done()) delay(50) }
    }.getOrElse { throw AssertionError("waited for $what") }

    private fun GroupController.lobby() = (state.value.step as? GroupStep.InLobby)?.lobby

    /** A dialer whose connection can be cut and given back. */
    private class Cut(private val inner: RelayDialer) : RelayDialer {
        @Volatile var down = false
        private var link: RelayLink? = null

        override suspend fun dial(url: String, ticket: String): Dial {
            if (down) return Dial.Failed
            val dial = inner.dial(url, ticket)
            if (dial is Dial.Open) link = dial.link
            return dial
        }

        suspend fun cut() {
            down = true
            link?.close()
        }
    }

    private fun value(winner: Int, seconds: Int) = TugRules.encode(TugResult(winner, seconds))

    @Test
    fun twoAppsPullTheRopeAndAlwaysAgreeOnWhoWon() = runBlocking {
        val p = properties ?: return@runBlocking println("RealTugTrialTest: no servers, skipped")
        val relay = "ws://${p.getProperty("relayHost")}:${p.getProperty("relayPort")}/groep/ws"
        val ktor = KtorRelayDialer()
        val dialer = object : RelayDialer {
            override suspend fun dial(url: String, ticket: String) = ktor.dial(relay, ticket)
        }
        val starterLine = Cut(dialer)
        val guestLine = Cut(dialer)
        val api = HttpGroupApi(p.getProperty("api"))
        val starter = controller(api, starterLine, p.getProperty("token"))
        val guest = controller(api, guestLine, null)
        fun verdicts(c: GroupController) = c.board.value?.verdicts.orEmpty().map { it.step to TugRules.decode(it.value) }
        fun teams(c: GroupController) = c.board.value?.rowers.orEmpty().associate { it.name to it.team }
        try {
            starter.askGames()
            await("the games of the server", 20) { "tug" in starter.games.value }
            starter.create("Anna", GroupWorkoutRef.Game("tug"), "Touwtrekken", null)
            await("the lobby of the starter: ${starter.state.value}", 30) { starter.lobby() != null }
            guest.lookup(starter.lobby()!!.code)
            await("the invitation: ${guest.state.value}", 30) { guest.state.value.step is GroupStep.Invited }
            guest.join("Bram")
            await("two teams on both phones", 30) { teams(starter).values.filterNotNull().toSet() == setOf(0, 1) && teams(guest) == teams(starter) }
            println("RealTugTrialTest teams: ${teams(starter)}")
            delay(2_000)
            starter.start()
            await("the start on both", 30) { (starter.startsInMs() ?: 1) <= 0 && (guest.startsInMs() ?: 1) <= 0 }
            val pulling = scope.launch {
                var n = 0
                while (true) {
                    starter.live(120 + n % 3, 118)
                    guest.live(80 + n % 3, 82)
                    n++
                    delay(500)
                }
            }
            await("the efforts of both on both", 10) {
                listOf(starter, guest).all { c -> c.board.value!!.rowers.sortedBy { it.name }.map { it.value / 10 } == listOf(12, 8) }
            }
            // the guest loses the connection just before the decision, and works out something else
            guestLine.cut()
            delay(1_000)
            starter.decide(0, value(0, 20))
            guest.decide(0, value(1, 22))
            await("the decision on the starter", 10) { verdicts(starter).size == 1 }
            delay(3_000)
            assertEquals(emptyList(), verdicts(guest))
            guestLine.down = false
            await("the guest is back and has the decision", 30) { verdicts(guest) == verdicts(starter) }
            // while the starter is there nobody else decides
            delay(2_000)
            guest.decide(1, value(1, 30))
            delay(3_000)
            assertEquals(1, verdicts(starter).size)
            assertEquals(1, verdicts(guest).size)
            // the starter is away: after a while the other decides, and the starter gets that on coming back
            starterLine.cut()
            delay(13_000)
            guest.decide(1, value(0, 33))
            await("the decision of the stand-in", 10) { verdicts(guest).size == 2 }
            starter.decide(1, value(1, 35))
            starterLine.down = false
            await("the starter is back with the same standing", 40) { verdicts(starter) == verdicts(guest) }
            assertEquals(listOf(0 to TugResult(0, 20), 1 to TugResult(0, 33)), verdicts(starter))
            assertEquals(verdicts(starter), verdicts(guest))
            println("RealTugTrialTest: ${verdicts(starter)}")
            pulling.cancel()
            // once more with the same group: nothing of the match before is left, the teams are
            val run = starter.run.value
            val sides = teams(starter)
            delay(2_000)
            starter.again()
            await("the new start on both", 30) { starter.run.value != run && guest.run.value == starter.run.value }
            assertNotEquals(run, starter.run.value)
            await("a clean board", 10) { verdicts(starter).isEmpty() && verdicts(guest).isEmpty() && guest.board.value!!.rowers.all { it.value == 0 } }
            assertEquals(sides, teams(guest))
            delay(2_000)
            assertEquals(emptyList(), verdicts(guest))
            guest.leave()
            starter.leave()
            delay(1_000)
        } finally {
            job.cancelAndJoin()
            ktor.close()
        }
    }
}
