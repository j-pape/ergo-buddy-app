package nl.ergobuddy.account

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.testing.TestResources
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.EncryptedTokenStore
import nl.ergobuddy.storage.sync.TokenCipher
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.TokenStore
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The controller with the real HTTP client against a local server: what goes over the network, and when. */
class AccountControllerTest : ViewModelTestBase() {
    private class Tokens : TokenStore {
        var token: String? = null
        override suspend fun read() = token
        override suspend fun write(token: String) { this.token = token }
        override suspend fun clear() { token = null }
    }

    private val server = TestServer { request ->
        when {
            request.path.endsWith("/sync/link") && request.method == "POST" -> Response(201, contractExample("link-response.json"))
            request.path.endsWith("/sync/changes") -> Response(200, "{\"changes\": [], \"cursor\": \"1\", \"hasMore\": false, \"consent\": {\"heartRate\": true}}")
            request.path.contains("/sync/sessions/") && request.method == "PUT" -> Response(201)
            else -> Response(204)
        }
    }
    private val db = inMemoryErgoDatabase().also { d -> TestResources.register(AutoCloseable { d.close() }) }
    private var tokens: TokenStore = Tokens()
    private val data by lazy { AppData(db, fs, "/sessions".toPath(), tokens) }
    private val fs = FakeFileSystem()
    private val api by lazy { HttpSyncApi(server.url).also { trackCloseable(AutoCloseable { it.close() }) } }
    private val controller by lazy { newController() }

    /** A controller as made at the start of the process. */
    private fun newController(): AccountController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        trackScope(scope)
        return AccountController(data, api, DeviceInfo("Pixel 8", "android", "0.2.0"), System::currentTimeMillis, scope)
    }

    @AfterTest fun closeServer() = server.close()

    private fun record(demo: Boolean?) = SessionRecord(
        workoutId = "duur-45", workoutName = "Duur", startedAtMs = 1_798_000_000_000 + (demo?.hashCode() ?: 0), durationSec = 60, distanceM = 200,
        avgPowerW = 150, avgHeartRate = null, avgSplitSec = null, avgSpm = 22, timeInTargetPct = null, ftpUsedW = 200, ftpEstimated = false,
        completed = true, ftpCandidateW = null, blocks = emptyList(), samples = emptyList(), source = demo?.let { RecordingSource(it, "FTMS_ROWER") },
    )

    private suspend fun await(what: String, condition: suspend () -> Boolean) = withTimeout(30_000) {
        while (!condition()) delay(20)
    }

    private fun paths() = server.requests.map { "${it.method} ${it.path.removePrefix("/api/v1")}" }

    /** Everything the app does with its data, without an account: not one request. */
    @Test fun nothingGoesOverTheNetworkWhileNotLinked() = runBlocking {
        data.profile.save(UserProfile(name = "Jan", birthYear = 1980, weightKg = 80.0, heightCm = 180, onboardingDone = true))
        controller.requestSync()
        controller.syncingSink(data.sessions).save(record(demo = false))
        controller.requestSync(forced = true)
        data.favorites.set("duur-45", true, 1)
        data.importJson(data.exportJson(1, "1"))
        data.sessions.delete(data.sessions.all().first().id)
        controller.decideOlderSessions(send = true)
        controller.unlink()
        data.wipeAll()
        controller.requestSync(forced = true)
        delay(500)
        assertEquals(emptyList(), paths())
    }

    /** The Keystore key can be gone or changed (restored data, a broken key): the app must say "not linked", not keep failing as if linked. */
    @Test fun aTokenThatCannotBeDecryptedShowsAsNotLinkedWithoutAnyRequest() = runBlocking {
        val cipher = object : TokenCipher {
            var broken = false
            var destroyed = 0
            override fun encrypt(plain: ByteArray) = plain.reversedArray()
            override fun decrypt(sealed: ByteArray): ByteArray = if (broken) error("bad key") else sealed.reversedArray()
            override fun destroy() { destroyed++ }
        }
        val file = "/no-backup/sync-token".toPath()
        tokens = EncryptedTokenStore(fs, file, cipher)
        controller.link("48291573")
        await("first sync") { controller.state.value.status.lastSyncAt != null }
        val before = server.requests.size

        cipher.broken = true
        val restarted = newController()
        restarted.refresh()
        // the check of the start-up refresh may hold the link just now (then this one leaves it to that one): wait for the answer
        withTimeout(5_000) { while (restarted.state.value.status.state != AccountStatus.State.REVOKED) delay(20) }
        assertEquals(AccountStatus.State.REVOKED, restarted.state.value.status.state)
        assertEquals(null, restarted.state.value.syncProblem)
        assertTrue(!fs.exists(file) && cipher.destroyed > 0, "the stale file and key are cleared")
        restarted.requestSync(forced = true)
        delay(300)
        assertEquals(before, server.requests.size)
    }

    @Test fun linkingSyncsAndAFinishedWorkoutFollows() = runBlocking {
        data.sessions.save(record(demo = null))
        controller.link("1234")
        controller.state.first { it.linkProblem == LinkResult.InvalidCode }
        assertEquals(emptyList(), paths(), "a code that cannot be right is not sent")
        controller.link("4829-1573")
        await("first sync") { controller.state.value.status.lastSyncAt != null }
        assertEquals(AccountStatus.State.LINKED, controller.state.value.status.state)
        assertEquals("Sanne de Vries", controller.state.value.status.accountName)
        assertEquals(1, controller.state.value.status.undecidedSessions, "the question about older sessions is open")
        assertTrue(paths().none { it.startsWith("PUT /sync/sessions") })

        controller.syncingSink(data.sessions).save(record(demo = false))
        await("upload") { paths().count { it.startsWith("PUT /sync/sessions") } == 1 }

        controller.decideOlderSessions(send = true)
        await("older session") { paths().count { it.startsWith("PUT /sync/sessions") } == 2 }
        await("answered") { controller.state.value.status.undecidedSessions == 0 }

        controller.unlink()
        await("unlinked") { controller.state.value.status.state == AccountStatus.State.NOT_LINKED }
        assertEquals("DELETE /sync/link", paths().last())
        val after = server.requests.size
        controller.syncingSink(data.sessions).save(record(demo = true))
        controller.requestSync(forced = true)
        delay(300)
        assertEquals(after, server.requests.size)
    }

    /** A workout finished while the app is looking at its token is sent all the same: the request to synchronise is not dropped. */
    @Test fun aSyncAskedForWhileTheTokenIsCheckedIsNotLost() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        var holdNext = false
        val memory = Tokens()
        tokens = object : TokenStore by memory {
            override suspend fun read(): String? {
                if (holdNext) { holdNext = false; held.complete(Unit); gate.await() }
                return memory.read()
            }
        }
        controller.link("48291573")
        await("first sync") { controller.state.value.status.lastSyncAt != null && !controller.state.value.syncing }

        holdNext = true
        val check = launch(Dispatchers.Default) { controller.refresh() }
        held.await()
        controller.syncingSink(data.sessions).save(record(demo = false))
        // long enough for the controller to have asked the engine while the check holds it
        delay(300)
        gate.complete(Unit)
        check.join()
        await("upload") { paths().any { it.startsWith("PUT /sync/sessions") } }
    }

    @Test fun olderSessionsThatAreNotWantedStayOnThePhoneAndTheQuestionIsNotAskedAgain() = runBlocking {
        data.sessions.save(record(demo = null))
        controller.link("48291573")
        await("linked") { controller.state.value.status.undecidedSessions == 1 }
        controller.decideOlderSessions(send = false)
        await("answered") { controller.state.value.status.undecidedSessions == 0 }
        controller.requestSync(forced = true)
        delay(300)
        assertTrue(paths().none { it.startsWith("PUT /sync/sessions") })
        assertEquals(0, controller.state.value.status.pending)
    }
}
