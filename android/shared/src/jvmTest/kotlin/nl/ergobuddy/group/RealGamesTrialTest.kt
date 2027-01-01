package nl.ergobuddy.group

import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.language.Language
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.command.CommandRun
import nl.ergobuddy.core.command.CommandSeries
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.group.seedOf
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Two apps against the real website and relay for Schatduiken, Commando and Bergop: the same course or orders on both, a phone that drops off and comes
 * back, who is out stays out, the same final standing and "Nog een keer!" starts clean. Needs the two servers of a local trial
 * (android/build/group-test.properties); without them it does nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealGamesTrialTest {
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

    private class Apps(val starter: GroupController, val guest: GroupController, val starterLine: Cut, val guestLine: Cut, val close: () -> Unit)

    /** Anna makes the group, Bram joins, the start has come on both. */
    private suspend fun twoApps(p: Properties, ref: GroupWorkoutRef.Game, name: String, flag: String): Apps {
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
        starter.askGames()
        await("the game $flag of the server", 20) { flag in starter.games.value }
        starter.create("Anna", ref, name, null)
        await("the lobby of the starter: ${starter.state.value}", 30) { starter.lobby() != null }
        guest.lookup(starter.lobby()!!.code)
        await("the invitation: ${guest.state.value}", 30) { guest.state.value.step is GroupStep.Invited }
        guest.join("Bram")
        await("both in the lobby", 30) { starter.lobby()?.members?.size == 2 && guest.lobby()?.members?.size == 2 }
        delay(2_000)
        starter.start()
        await("the start on both", 30) { (starter.startsInMs() ?: 1) <= 0 && (guest.startsInMs() ?: 1) <= 0 }
        return Apps(starter, guest, starterLine, guestLine) { ktor.close() }
    }

    private fun GroupController.standing() = board.value?.rowers.orEmpty().sortedBy { it.name }.map { listOf(it.name, it.value, it.score, if (it.out) 1 else 0, if (it.final) 1 else 0) }

    @Test
    fun twoAppsSailTheSameRouteAndEndWithTheSameStanding() = runBlocking {
        val p = properties ?: return@runBlocking println("RealGamesTrialTest: no servers, skipped")
        val apps = twoApps(p, GroupWorkoutRef.Game("dive", route = "cave"), "Schatduiken", "dive")
        val (starter, guest) = apps.starter to apps.guest
        try {
            assertEquals(nl.ergobuddy.core.group.Game.Dive(nl.ergobuddy.core.group.DiveRoute.CAVE), starter.board.value?.game)
            assertEquals(starter.board.value?.game, guest.board.value?.game)
            assertTrue(starter.board.value?.seed != null && starter.board.value?.seed == guest.board.value?.seed, "the same start text on both")
            starter.live(40, 100)
            guest.live(70, 60)
            await("depth and points of both on both", 10) { starter.standing() == guest.standing() && starter.standing().map { it[1] } == listOf(40, 70) }
            // the guest loses the connection while the starter goes on, and has it on coming back
            apps.guestLine.cut()
            delay(1_000)
            starter.live(45, 210)
            delay(3_000)
            assertNotEquals(210, guest.board.value!!.rowers.first { it.name == "Anna" }.score)
            apps.guestLine.down = false
            await("the guest is back with the points of the starter", 40) { guest.board.value!!.rowers.first { it.name == "Anna" }.score == 210 }
            // the end: both final, nothing changes after it
            starter.live(30, 520, final = true)
            guest.live(55, 340, final = true)
            await("the same final standing", 15) { starter.standing() == guest.standing() && starter.standing().all { it[4] == 1 } }
            starter.live(99, 9999)
            guest.live(99, 9999)
            delay(3_000)
            assertEquals(starter.standing(), guest.standing())
            assertEquals(listOf(listOf("Anna", 30, 520, 0, 1), listOf("Bram", 55, 340, 0, 1)), starter.standing())
            println("RealGamesTrialTest dive: ${starter.standing()}")
            // once more: the same group, a new play, a clean board
            val run = starter.run.value
            starter.again()
            await("the new start on both", 30) { starter.run.value != run && guest.run.value == starter.run.value }
            await("a clean board", 10) { listOf(starter, guest).all { c -> c.board.value!!.rowers.all { it.value == 0 && it.score == 0 && !it.final && !it.out } } }
            guest.leave()
            starter.leave()
            delay(1_000)
        } finally {
            job.cancelAndJoin()
            apps.close()
        }
    }

    /** What the phone of a rower says during the first three orders of a game from this start text, with the demo rower (which does those three right). */
    private fun firstOrders(seedText: String): List<String> {
        val run = CommandRun(seedOf(seedText), 200)
        val lines = ArrayList<String>()
        var t = 0L
        var strokes = 0
        var lastAt = 0L
        var nextStroke = 2000L
        var percent = 75.0
        run.update(0, Effort(75.0, 150.0, 75.0, 0, false, null))
        while (lines.size < 3 && t < 30 * 60_000L && !run.over) {
            t += 100
            val want = run.demoEffortPercent(t)
            if (want > 0.0 && t >= nextStroke) { percent = want; strokes++; lastAt = t; nextStroke = t + (60_000.0 / run.demoSpm(t)).toLong() }
            if (want <= 0.0 && t >= nextStroke) nextStroke = t + 100
            run.update(t, Effort(percent, percent * 2, percent, strokes, false, if (strokes == 0) null else t - lastAt))
            run.spoken(VoiceTemplates.of(Language.DUTCH)).forEach { if (it.text.endsWith("!") && it.text !in setOf("Goed zo!", "Goed gehoord!", "Gefopt!", "Je bent af!")) lines += it.text }
        }
        return lines
    }

    @Test
    fun twoAppsGetTheSameOrdersAndWhoIsOutStaysOut() = runBlocking {
        val p = properties ?: return@runBlocking println("RealGamesTrialTest: no servers, skipped")
        val apps = twoApps(p, GroupWorkoutRef.Game("command"), "Commando", "command")
        val (starter, guest) = apps.starter to apps.guest
        try {
            val seed = starter.board.value?.seed
            assertTrue(seed != null && seed == guest.board.value?.seed, "the same start text on both")
            // the orders each phone works out from it: the same, and the seed is a hash of the text only
            val a = firstOrders(seed!!)
            val b = firstOrders(guest.board.value!!.seed.orEmpty())
            assertEquals(a, b)
            assertEquals(3, a.size, "orders: $a")
            println("RealGamesTrialTest command orders: $a; the series: ${(1..8).map { CommandSeries(seedOf(seed)).call(it).order }}")
            starter.live(3, 0)
            guest.live(3, 0)
            await("both at order 3 on both", 10) { starter.standing() == guest.standing() && starter.standing().all { it[1] == 3 } }
            // the starter is away for a while; the guest falls on order 5 meanwhile and the starter finds it out on coming back
            apps.starterLine.cut()
            delay(1_000)
            guest.live(5, 0, out = true)
            delay(4_000)
            apps.starterLine.down = false
            await("the starter is back and sees the guest out at 5", 40) { starter.board.value!!.rowers.first { it.name == "Bram" }.let { it.out && it.value == 5 } }
            // who is out stays out: nothing the guest says after the end changes it
            guest.live(5, 0, out = true, final = true)
            guest.live(9, 0, out = false)
            starter.live(8, 0, out = false)
            delay(3_000)
            val bram = starter.board.value!!.rowers.first { it.name == "Bram" }
            assertTrue(bram.out && bram.value == 5 && bram.final, "Bram: $bram")
            starter.live(8, 0, out = false, final = true)
            await("the same final standing", 15) { starter.standing() == guest.standing() && starter.standing().all { it[4] == 1 } }
            assertEquals(listOf(listOf("Anna", 8, 0, 0, 1), listOf("Bram", 5, 0, 1, 1)), starter.standing())
            println("RealGamesTrialTest command: ${starter.standing()}")
            val run = starter.run.value
            val seedBefore = starter.board.value?.seed
            starter.again()
            await("the new start on both", 30) { starter.run.value != run && guest.run.value == starter.run.value }
            await("a clean board", 10) { listOf(starter, guest).all { c -> c.board.value!!.rowers.all { it.value == 0 && !it.final && !it.out } } }
            await("a new start text on both", 10) { starter.board.value?.seed != null && starter.board.value?.seed == guest.board.value?.seed }
            assertNotEquals(seedBefore, starter.board.value?.seed, "a new series for the new play")
            guest.leave()
            starter.leave()
            delay(1_000)
        } finally {
            job.cancelAndJoin()
            apps.close()
        }
    }

    @Test
    fun twoAppsClimbTheSameMountainsAndEndWithTheSameStanding() = runBlocking {
        val p = properties ?: return@runBlocking println("RealGamesTrialTest: no servers, skipped")
        val apps = twoApps(p, GroupWorkoutRef.Game("climb"), "Bergop", "climb")
        val (starter, guest) = apps.starter to apps.guest
        try {
            assertEquals(nl.ergobuddy.core.group.Game.Climb, starter.board.value?.game)
            assertTrue(starter.board.value?.seed != null && starter.board.value?.seed == guest.board.value?.seed)
            starter.live(120)
            guest.live(95)
            await("the heights of both on both", 10) { starter.standing() == guest.standing() && starter.standing().map { it[1] } == listOf(120, 95) }
            apps.guestLine.cut()
            delay(1_000)
            starter.live(700)
            delay(3_000)
            apps.guestLine.down = false
            await("the guest is back with the height of the starter", 40) { guest.board.value!!.rowers.first { it.name == "Anna" }.value == 700 }
            starter.live(3_940, final = true)
            guest.live(3_120, final = true)
            await("the same final standing", 15) { starter.standing() == guest.standing() && starter.standing().all { it[4] == 1 } }
            starter.live(9_999)
            delay(2_000)
            assertEquals(listOf(listOf("Anna", 3_940, 0, 0, 1), listOf("Bram", 3_120, 0, 0, 1)), starter.standing())
            assertEquals(starter.standing(), guest.standing())
            println("RealGamesTrialTest climb: ${starter.standing()}")
            val run = starter.run.value
            starter.again()
            await("the new start on both", 30) { starter.run.value != run && guest.run.value == starter.run.value }
            await("a clean board", 10) { listOf(starter, guest).all { c -> c.board.value!!.rowers.all { it.value == 0 && !it.final } } }
            guest.leave()
            starter.leave()
            delay(1_000)
        } finally {
            job.cancelAndJoin()
            apps.close()
        }
    }

    /**
     * Touwtrekken with two real apps: two teams of one, the rope stands still for the first 8 s on both, both ropes are the same, the verdict of the round is one
     * and the same on both phones (the first one stands), the rope does not run away (a round takes at least 25 s of pulling), and "Nog een keer!" starts clean.
     */
    @Test
    fun twoAppsPullOneRopeAndAgreeOnTheRound() = runBlocking {
        val p = properties ?: return@runBlocking println("RealGamesTrialTest: no servers, skipped")
        val apps = twoApps(p, GroupWorkoutRef.Game("tug"), "Touwtrekken", "tug")
        val (starter, guest) = apps.starter to apps.guest
        try {
            assertEquals(nl.ergobuddy.core.group.Game.Tug, starter.board.value?.game)
            await("both are in a team", 15) { listOf(starter, guest).all { c -> c.board.value!!.rowers.all { it.team != null } } }
            val teamOf = { c: GroupController -> c.board.value!!.rowers.first { it.you }.team!! }
            assertNotEquals(teamOf(starter), teamOf(guest), "one rower in each team")
            fun run(c: GroupController) = nl.ergobuddy.core.tug.TugRun(nl.ergobuddy.ui.group.BoardTugTeams({ c.board.value }, teamOf(c)) { step, value -> c.decide(step, value) })
            val a = run(starter)
            val b = run(guest)
            var strokesA = 0
            var strokesB = 0
            val moved = HashMap<String, Long>()
            var decidedAt = -1L
            var t0 = -1L
            while (true) {
                val sa = starter.startsInMs() ?: break
                val sb = guest.startsInMs() ?: break
                val ea = -sa
                val eb = -sb
                if (t0 < 0) t0 = ea
                // Anna rows at 150 percent, Bram at 100: the rope goes to Anna, at a limited speed
                strokesA = (ea / 2_500).toInt(); strokesB = (eb / 2_500).toInt()
                a.update(ea, Effort(150.0, 300.0, 150.0, strokesA, false, ea % 2_500))
                b.update(eb, Effort(100.0, 200.0, 100.0, strokesB, false, eb % 2_500))
                starter.live(a.view.ownEffort)
                guest.live(b.view.ownEffort)
                if (ea in 0 until 7_500) assertTrue(a.view.advantage == 0.0 && b.view.advantage == 0.0, "the rope moved before the 8 s at $ea")
                if (moved["a"] == null && a.view.advantage != 0.0) moved["a"] = ea
                if (moved["b"] == null && b.view.advantage != 0.0) moved["b"] = eb
                if (decidedAt < 0 && !a.view.state.pulling) decidedAt = ea
                if (decidedAt >= 0 && !b.view.state.pulling && ea - decidedAt > 3_000) break
                if (ea > 150_000) break
                delay(100)
            }
            println("RealGamesTrialTest tug: rope moved at $moved, the round was decided at $decidedAt ms")
            assertTrue(decidedAt in 25_000..100_000, "a round of $decidedAt ms")
            assertTrue((moved["a"] ?: 0) >= 8_000 && (moved["b"] ?: 0) >= 8_000, "the rope starts after the 8 s: $moved")
            await("the same verdict on both", 15) { starter.board.value!!.verdicts.map { it.value } == guest.board.value!!.verdicts.map { it.value } && starter.board.value!!.verdicts.isNotEmpty() }
            assertEquals(1, starter.board.value!!.verdicts.size, "one verdict for the round")
            val run0 = starter.run.value
            starter.again()
            await("the new start on both", 30) { starter.run.value != run0 && guest.run.value == starter.run.value }
            await("a clean board", 10) { listOf(starter, guest).all { c -> c.board.value!!.verdicts.isEmpty() } }
            guest.leave()
            starter.leave()
            delay(1_000)
        } finally {
            job.cancelAndJoin()
            apps.close()
        }
    }
}
