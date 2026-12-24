package nl.ergobuddy.group

import kotlinx.coroutines.job
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.math.abs
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.group.GroupRelay
import nl.ergobuddy.core.group.MemberId
import nl.ergobuddy.core.profile.UserProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Making, joining and the lobby, several phones against one relay of `:core` and a website in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupControllerTest {
    /** The relay (the same class the phone would use), without a network. */
    private class Relay(private val time: () -> Long) : RelayDialer {
        private val relay = GroupRelay(MemberId("m0"))
        private val links = HashMap<MemberId, Link>()
        var dials = 0

        private inner class Link(val id: MemberId) : RelayLink {
            val incoming = Channel<ByteArray>(Channel.UNLIMITED)
            var code: Int? = null

            override suspend fun receive(): ByteArray? = incoming.receiveCatching().getOrNull()
            override fun send(bytes: ByteArray) {
                if (links[id] === this) deliver(relay.receive(id, bytes, time()))
                links.keys.filter { it != id && relay.join(it) == null }.forEach { gone -> links.remove(gone)?.drop(4003) }
            }
            override suspend fun closeCode() = code
            override suspend fun close() {
                links.remove(id, this)
                incoming.close()
            }
            fun drop(why: Int) {
                code = why
                incoming.close()
            }
        }

        private fun deliver(deliveries: List<GroupRelay.Delivery>) = deliveries.forEach {
            val from = it.from.value.encodeToByteArray()
            links[it.to]?.incoming?.trySend(byteArrayOf(from.size.toByte()) + from + it.bytes)
        }

        override suspend fun dial(url: String, ticket: String): Dial {
            dials++
            val link = Link(MemberId(ticket))
            val first = relay.join(link.id)
            if (first == null) link.drop(4003) else {
                links[link.id] = link
                deliver(first)
            }
            return Dial.Open(link)
        }
    }

    /** The website: one group; the ticket is simply the member id. */
    private class Website(private val time: () -> Long) : GroupApi {
        val calls = ArrayList<String>()
        var answer: GroupProblem? = null
        var workout: GroupWorkoutRef = GroupWorkoutRef.Library("tabata-roeien")
        private var members = 0

        private fun seat() = "m${members++}".let { GroupSeat("g", it, "m0", it, "wss://x/groep/ws", time() + 3_600_000) }

        private fun <T> reply(call: String, value: () -> T): GroupResult<T> {
            calls += call
            return answer?.let { GroupResult.Failed(it) } ?: GroupResult.Ok(value())
        }

        override suspend fun create(token: String, name: String, workout: GroupWorkoutRef, plannedAtMs: Long?) =
            reply("create $token $name") { CreatedGroup(seat(), "ABCD2345", "https://ergo-buddy.nl/groep#ABCD2345", this.workout) }
        override suspend fun close(token: String, groupId: String) = reply("close $token $groupId") {}
        override suspend fun lookup(code: String) = reply("lookup $code") { GroupInvitation("Mark", workout, "Tabata", 700, null, time() + 3_600_000) }
        override suspend fun join(code: String, name: String, ticket: String?) = reply("join $code $name") {
            // whoever shows their ticket keeps their place
            JoinedGroup(ticket?.let { GroupSeat("g", it, "m0", it, "wss://x/groep/ws", time() + 3_600_000) } ?: seat(), workout)
        }
    }

    private class Own(var token: String? = "device") : GroupProfile {
        override suspend fun profile() = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180)
        override suspend fun deviceToken() = token
        override val currentYear = 2026
    }

    private class World(val scope: TestScope) {
        val relay = Relay { scope.currentTime }
        val website = Website { scope.currentTime }

        fun phone(own: Own = Own(), store: TextStore = NoTextStore, app: CoroutineScope = scope.backgroundScope) =
            GroupController(website, relay, own, { scope.currentTime }, app, store, { scope.currentTime })
    }

    private val GroupController.step get() = state.value.step
    private val GroupController.lobby get() = assertIs<GroupStep.InLobby>(step, "$step ${state.value.trouble}").lobby
    private val GroupController.names get() = lobby.members.map { it.name }

    private fun World.settle(ms: Long = 5_000) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    private fun World.group(): Pair<GroupController, GroupController> {
        val mark = phone()
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        scope.runCurrent()
        val sanne = phone(Own(token = null))
        sanne.lookup("https://ergo-buddy.nl/groep#abcd2345")
        scope.runCurrent()
        sanne.join("Sanne")
        settle()
        return mark to sanne
    }

    @Test
    fun aPhoneSaysNothingUntilTheUserAsksForSomething() = runTest {
        val world = World(this)
        val phone = world.phone()
        world.settle(60_000)
        phone.dismiss()
        phone.leave()
        phone.remove("m1")
        world.settle()
        assertTrue(world.website.calls.isEmpty(), "${world.website.calls}")
        assertEquals(0, world.relay.dials)
    }

    @Test
    fun anOpenedLinkLooksTheGroupUpButNeverLeavesTheOneOneIsIn() = runTest {
        val world = World(this)
        val phone = world.phone(Own(token = null))
        phone.openLink("https://ergo-buddy.nl/groep")
        runCurrent()
        assertTrue(phone.state.value.linkOpened)
        assertTrue(world.website.calls.isEmpty(), "a link without a code asks nothing")
        phone.openLink("https://ergo-buddy.nl/groep#ABCD2345")
        runCurrent()
        assertIs<GroupStep.Invited>(phone.step)
        phone.linkShown()
        phone.join("Sanne")
        world.settle()

        phone.openLink("https://ergo-buddy.nl/groep#WXYZ2345")
        world.settle()
        assertTrue(phone.state.value.linkOpened)
        assertIs<GroupStep.InLobby>(phone.step)
        assertEquals(listOf("lookup ABCD2345", "join ABCD2345 Sanne"), world.website.calls)
    }

    @Test
    fun theStarterMakesAGroupAndSomebodyWithoutAnAccountJoins() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()

        assertEquals(listOf("create device Mark", "lookup ABCD2345", "join ABCD2345 Sanne"), world.website.calls)
        assertEquals("https://ergo-buddy.nl/groep#ABCD2345", mark.lobby.joinUrl)
        assertEquals(listOf("Mark", "Sanne"), mark.names.sorted())
        assertEquals(mark.names, sanne.names)
        // the letters of both, the same on both phones
        assertEquals(listOf("MA", "SA"), mark.lobby.members.map { it.letters }.sortedBy { it })
        assertEquals(mark.lobby.members.map { it.letters to it.colour }, sanne.lobby.members.map { it.letters to it.colour })
        assertTrue(mark.lobby.starter && !sanne.lobby.starter)
        assertEquals(ConnectionState.Online, sanne.lobby.connection)
        // the Tabata without its warm-up and cool-down, as the website counts it too
        assertEquals(700, sanne.lobby.seconds)

        sanne.setRowerConnected(true)
        world.settle()
        assertEquals(listOf(true), mark.lobby.members.filter { it.name == "Sanne" }.map { it.rowerConnected })
    }

    @Test
    fun leavingEndsEverythingAndAGuestMakesNoMoreRequests() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()
        sanne.leave()
        world.settle()
        assertEquals(GroupStep.Start, sanne.step)
        assertEquals(listOf(true), mark.lobby.members.filter { it.name == "Sanne" }.map { it.left })

        val calls = world.website.calls.size
        val dials = world.relay.dials
        world.settle(120_000)
        assertEquals(calls, world.website.calls.size)
        assertEquals(dials, world.relay.dials)

        mark.leave()
        world.settle()
        assertEquals("close device g", world.website.calls.last())
        assertEquals(GroupStep.Start, mark.step)
    }

    @Test
    fun theStarterRemovesSomebody() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()
        mark.remove(mark.lobby.members.single { !it.self }.id)
        world.settle()
        assertEquals(GroupStep.Over(GroupOver.REMOVED), sanne.step)
        assertEquals(listOf("Mark"), mark.names)
        val dials = world.relay.dials
        world.settle(60_000)
        assertEquals(dials, world.relay.dials)
        sanne.dismiss()
        world.settle()
        assertEquals(GroupStep.Start, sanne.step)
    }

    @Test
    fun onlyTheStarterStartsAndEverybodyCountsDownTogether() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()
        val heard = HashMap<GroupController, MutableList<Pair<Int, Long>>>()
        for (phone in listOf(mark, sanne)) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { phone.countdown.collect { heard.getOrPut(phone, ::ArrayList) += it to currentTime } }
        }

        sanne.start()
        world.settle(2_000)
        assertNull(mark.lobby.startsInSec)

        mark.start()
        world.settle(500)
        assertEquals(10, sanne.lobby.startsInSec)
        world.settle(10_000)
        assertEquals(0, sanne.lobby.startsInSec)
        assertEquals(0, mark.lobby.startsInSec)

        assertEquals(listOf(3, 2, 1), heard.getValue(mark).map { it.first })
        assertEquals(listOf(3, 2, 1), heard.getValue(sanne).map { it.first })
        heard.getValue(mark).zip(heard.getValue(sanne)).forEach { (a, b) -> assertTrue(abs(a.second - b.second) <= 100, "$a $b") }
    }

    @Test
    fun aCancelledStartGoesBackToTheLobby() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()
        mark.start()
        world.settle(3_000)
        mark.cancelStart()
        world.settle(20_000)
        assertNull(sanne.lobby.startsInSec)
        assertNull(mark.lobby.startsInSec)
    }

    @Test
    fun noTwoPeopleEverShowTheSameLettersAlsoWhileTheyAreGivenOut() = runTest {
        val world = World(this)
        val mark = world.phone()
        val phones = arrayListOf(mark)
        val seen = ArrayList<List<String>>()
        fun watch(phone: GroupController) = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            phone.state.collect { state -> (state.step as? GroupStep.InLobby)?.let { seen += it.lobby.members.mapNotNull { m -> m.letters } } }
        }
        watch(mark)
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        // names that collide in every way, joining at the same moment
        val names = listOf("Eva", "Eva", "Evi", "Jos", "Joost", "Jos Pape", "Mark", "Maud", "E", "Éva", "😀")
        val joining = names.map { name -> world.phone(Own(token = null)).also { phones += it; watch(it); it.lookup("ABCD2345") } to name }
        runCurrent()
        joining.forEach { (phone, name) -> phone.join(name) }
        world.settle(30_000)

        assertTrue(seen.size > 12)
        seen.forEach { assertEquals(it.size, it.toSet().size, "$it") }
        phones.forEach { phone -> assertEquals(12, phone.lobby.members.mapNotNull { it.letters }.toSet().size) }
    }

    @Test
    fun aWorkoutNobodyHasIsShownAndRowedFromItsDocument() = runTest {
        val world = World(this)
        // a long name with a character that would turn the line around
        val long = "Een heel lange naam voor een eigen workout \u202Evan de starter"
        world.website.workout = GroupWorkoutRef.Document(
            """{"schemaVersion":1,"name":"$long","description":"Zelf gemaakt.","steps":[
                {"type":"block","name":"Inroeien","kind":"warmup","length":{"type":"time","seconds":300}},
                {"type":"repeat","times":3,"steps":[{"type":"block","name":"Aan","kind":"interval","length":{"type":"time","seconds":60},"target":{"type":"powerPctFtp","min":90,"max":100}}],
                 "restBetween":{"type":"block","name":"Rust","kind":"rest","length":{"type":"time","seconds":30}}}]}""",
        )
        val guest = world.phone(Own(token = null))
        guest.lookup("ABCD2345")
        runCurrent()
        val preview = assertIs<GroupStep.Invited>(guest.step).preview!!
        // without the warm-up, with the own targets
        assertEquals(listOf("Aan 1", "Rust", "Aan 2", "Rust", "Aan 3"), preview.blocks.map { it.name })
        assertTrue(preview.blocks.first().target != null)
        assertTrue('\u202E' !in preview.name)
        assertEquals("Zelf gemaakt.", preview.description)

        guest.join("Sanne")
        world.settle()
        assertEquals(240, guest.lobby.seconds)
        assertEquals(preview, guest.lobby.preview)
    }

    @Test
    fun aDocumentTooLargeOrMadeUpIsNotShown() = runTest {
        val world = World(this)
        val guest = world.phone(Own(token = null))
        for (document in listOf("x".repeat(200_000), "{}", """{"schemaVersion":1,"name":"x","steps":[]}""")) {
            world.website.workout = GroupWorkoutRef.Document(document)
            guest.lookup("ABCD2345")
            runCurrent()
            assertNull(assertIs<GroupStep.Invited>(guest.step).preview)
            guest.join("Sanne")
            runCurrent()
            assertEquals(GroupTrouble.APP_TOO_OLD, guest.state.value.trouble)
            guest.dismiss()
            runCurrent()
        }
    }

    @Test
    fun nobodyRemovesTheStarter() = runTest {
        val world = World(this)
        val (mark, sanne) = world.group()
        val starter = mark.lobby.members.single { it.starter }.id

        sanne.remove(starter)
        mark.remove(starter)
        world.settle()

        assertEquals(listOf("Mark", "Sanne"), mark.names.sorted())
        assertEquals(listOf("Mark", "Sanne"), sanne.names.sorted())
    }

    @Test
    fun everyProblemIsSaidAndNothingIsJoined() = runTest {
        val world = World(this)
        val phone = world.phone()
        fun trouble(action: () -> Unit): GroupTrouble? {
            action()
            runCurrent()
            assertNull(phone.state.value.step as? GroupStep.InLobby)
            return phone.state.value.trouble
        }
        assertEquals(GroupTrouble.UNKNOWN_CODE, trouble { phone.lookup("hallo") })
        assertTrue(world.website.calls.isEmpty())
        val troubles = mapOf(
            GroupProblem.NOT_FOUND to GroupTrouble.CLOSED, GroupProblem.OFF to GroupTrouble.OFF, GroupProblem.TOO_MANY to GroupTrouble.TOO_MANY,
            GroupProblem.OFFLINE to GroupTrouble.OFFLINE, GroupProblem.APP_TOO_OLD to GroupTrouble.APP_TOO_OLD, GroupProblem.SERVER to GroupTrouble.SERVER,
        )
        for ((problem, expected) in troubles) {
            world.website.answer = problem
            assertEquals(expected, trouble { phone.lookup("ABCD2345") }, "$problem")
        }
        world.website.answer = null
        trouble { phone.lookup("ABCD2345") }
        assertEquals(GroupTrouble.BAD_NAME, trouble { phone.join("   ") })
        // a workout from a newer app or website
        world.website.workout = GroupWorkoutRef.Library("brand-new")
        assertEquals(GroupTrouble.APP_TOO_OLD, trouble { phone.join("Sanne") })
        world.website.workout = GroupWorkoutRef.Document("""{"schemaVersion":99,"name":"x","steps":[]}""")
        assertEquals(GroupTrouble.APP_TOO_OLD, trouble { phone.join("Sanne") })
        assertEquals(0, world.relay.dials)
    }

    @Test
    fun makingNeedsALinkedAppAndAWorkoutAGroupCanDo() = runTest {
        val world = World(this)
        val guest = world.phone(Own(token = null))
        guest.create("Sanne", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        assertEquals(GroupTrouble.NOT_LINKED, guest.state.value.trouble)

        val mark = world.phone()
        mark.create("Mark", GroupWorkoutRef.Library("ramp-test"), "FTP", null)
        runCurrent()
        assertTrue(mark.state.value.trouble in listOf(GroupTrouble.REFUSED, GroupTrouble.APP_TOO_OLD))
        assertTrue(world.website.calls.isEmpty(), "${world.website.calls}")
    }

    private class Memory(var text: String? = null) : TextStore {
        override suspend fun load() = text
        override suspend fun save(text: String?) {
            this.text = text
        }
    }

    /** A second phone whose app can be killed: its own scope, so that nothing of it goes on afterwards. */
    private fun World.joiner(store: Memory): Pair<GroupController, Job> {
        val app = Job(scope.backgroundScope.coroutineContext.job)
        val sanne = phone(Own(token = null), store, CoroutineScope(scope.backgroundScope.coroutineContext + app))
        sanne.lookup("abcd2345")
        scope.runCurrent()
        sanne.join("Sanne")
        settle()
        return sanne to app
    }

    @Test
    fun afterTheAppWasClosedTheSamePlaceIsOffered() = runTest {
        val world = World(this)
        val mark = world.phone()
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        val store = Memory()
        val (sanne, app) = world.joiner(store)
        val letters = sanne.lobby.members.first { it.self }.letters
        mark.start()
        world.settle(20_000)
        app.cancel()
        world.settle(20_000)

        val calls = world.website.calls.size
        val again = world.phone(Own(token = null), store)
        runCurrent()
        assertEquals("Tabata", again.state.value.resume)
        assertTrue(again.state.value.linkOpened, "the group screen comes forward")
        world.settle()
        assertEquals(calls, world.website.calls.size, "nothing goes out before the user says so")

        again.resume()
        world.settle()
        assertEquals(listOf("Mark", "Sanne"), again.names, "the same place, not a second one")
        assertEquals(letters, again.lobby.members.first { it.self }.letters)
        assertEquals(0, again.lobby.startsInSec, "straight into the running workout")
        assertEquals(2, mark.lobby.members.size)
        again.leave()
        world.settle()
        val after = world.phone(Own(token = null), store)
        runCurrent()
        assertNull(after.state.value.resume, "nothing is offered after leaving")
    }

    @Test
    fun wipingAllDataRemovesTheSavedPlaceAndLeavesARunningGroup() = runTest {
        val world = World(this)
        val mark = world.phone()
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        val store = Memory()
        val (sanne, _) = world.joiner(store)
        sanne.lobby
        assertNotNull(store.text, "the place is saved while in the group")
        sanne.wipe()
        world.settle()
        assertNull(store.text, "the saved place, name and letters are gone")
        assertEquals(GroupStep.Start, sanne.step)
        assertNull(sanne.peloton.value)
        val after = world.phone(Own(token = null), store)
        runCurrent()
        assertNull(after.state.value.resume, "nothing is offered after the wipe")
    }

    @Test
    fun whoComesBackWithTheCodeGetsTheSamePlaceAndNotASecondOne() = runTest {
        val world = World(this)
        val mark = world.phone()
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        val store = Memory()
        val (sanne, app) = world.joiner(store)
        val letters = sanne.lobby.members.first { it.self }.letters

        // left, and the code typed again
        sanne.leave()
        world.settle()
        sanne.lookup("abcd2345")
        runCurrent()
        sanne.join("Sanne")
        world.settle()
        assertEquals(listOf("Mark", "Sanne"), mark.names)
        assertFalse(mark.lobby.members.last().left)
        assertEquals(letters, sanne.lobby.members.first { it.self }.letters)

        // the app closed without a word, and the code typed again instead of "Terug naar de groep"
        app.cancel()
        world.settle()
        val (again, _) = world.joiner(store)
        assertEquals(listOf("Mark", "Sanne"), mark.names)
        assertEquals(listOf("Mark", "Sanne"), again.names)
    }

    @Test
    fun aStarterWhoComesBackStillLeadsTheStartedGroup() = runTest {
        val world = World(this)
        val store = Memory()
        val app = Job(backgroundScope.coroutineContext.job)
        val mark = world.phone(store = store, app = CoroutineScope(backgroundScope.coroutineContext + app))
        mark.create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        world.settle()
        mark.start()
        world.settle(20_000)
        app.cancel()
        world.settle()

        val again = world.phone(store = store)
        runCurrent()
        again.resume()
        world.settle()
        assertTrue(again.lobby.starter)
        assertEquals(0, again.lobby.startsInSec)
    }

    @Test
    fun aPlaceThatIsNoUseAnyMoreIsForgotten() = runTest {
        val world = World(this)
        world.phone().create("Mark", GroupWorkoutRef.Library("tabata-roeien"), "Tabata", null)
        runCurrent()
        val store = Memory()
        world.joiner(store).second.cancel()
        val text = store.text!!

        // without a network it stays for another try
        world.website.answer = GroupProblem.OFFLINE
        val offline = world.phone(Own(token = null), store)
        runCurrent()
        offline.resume()
        world.settle()
        assertEquals("Tabata", offline.state.value.resume)
        assertEquals(text, store.text)

        // the group is gone at the server
        world.website.answer = GroupProblem.NOT_FOUND
        offline.resume()
        world.settle()
        assertNull(offline.state.value.resume)
        assertNull(store.text)

        // hours later there is nothing to go back to
        store.text = text
        world.settle(7 * 3_600_000L)
        val later = world.phone(Own(token = null), store)
        runCurrent()
        assertNull(later.state.value.resume)
        assertNull(store.text)

        // and a file this version cannot read is thrown away
        store.text = "rubbish"
        val other = world.phone(Own(token = null), store)
        runCurrent()
        assertNull(other.state.value.resume)
        assertNull(store.text)
    }
}
