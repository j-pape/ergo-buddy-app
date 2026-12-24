package nl.ergobuddy.account

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.SyncResult
import nl.ergobuddy.storage.sync.TokenStore
import nl.ergobuddy.storage.toStored
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What goes over the wire: nothing of a schedule before the owner said Ja, and again nothing after Nee. */
class SchedulesOnTheWireTest {
    private val server = TestServer { r ->
        when {
            r.method == "POST" && r.path.endsWith("/sync/link") -> Response(201, contractExample("link-response.json"))
            r.path.endsWith("/sync/changes") -> Response(200, """{"changes":[],"cursor":"1","hasMore":false,"consent":{"heartRate":false}}""")
            r.path.contains("/sync/schedules/") && r.method == "PUT" -> Response(200, """{"version":1}""")
            else -> Response(204)
        }
    }
    private val db = inMemoryErgoDatabase()
    private val tokens = object : TokenStore {
        var token: String? = null
        override suspend fun read() = token
        override suspend fun write(token: String) { this.token = token }
        override suspend fun clear() { token = null }
    }
    private val data = AppData(db, FakeFileSystem(), "/sessions".toPath(), tokens)
    private val api = HttpSyncApi(server.url, appVersion = "0.5.0")
    private val engine = data.syncEngine(api, DeviceInfo("Pixel", "android", "0.5.0"), { 1_800_000_000_000 }, schedulesEnabled = true)

    @AfterTest fun tearDown() { api.close(); server.close(); db.close() }

    private fun schedulePaths() = server.requests.filter { it.path.contains("/sync/schedules") }

    private suspend fun syncOnce() = assertIs<SyncResult.Done>(engine.sync(force = true))

    @Test fun nothingOfAScheduleIsSentBeforeJaAndNotAfterNee() = runBlocking {
        assertIs<LinkResult.Linked>(engine.link("48291573"))
        data.plans.save(
            PlanProgress().start(PlanRequest(PlanGoal.WEIGHT_HEALTH, 4, 3, 45, Level.HARDLY, 20_822L, listOf(1, 3, 5)), 200).toStored(1),
        )
        // linked, the question not answered: whatever else is synchronised, no request about a schedule
        syncOnce()
        syncOnce()
        assertEquals(emptyList(), schedulePaths().map { it.method to it.path })
        // Nee: remembered, and still nothing
        data.account.setSchedulesConsent(false)
        syncOnce()
        syncOnce()
        assertEquals(emptyList(), schedulePaths().map { it.method to it.path })
        assertTrue(server.requests.any { it.path.endsWith("/sync/changes") }, "the sync itself did run")
        // Ja: now the schedule goes, once
        data.account.setSchedulesConsent(true)
        syncOnce()
        syncOnce()
        assertEquals(1, schedulePaths().size)
        assertEquals("PUT", schedulePaths().single().method)
        assertEquals("0.5.0", schedulePaths().single().headers["x-app-version"])
    }
}
