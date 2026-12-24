package nl.ergobuddy.storage.sync

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.importing.ImportKind
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.testProfile
import nl.ergobuddy.storage.testRecord
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The move from the debug-signed app to the release-signed one (docs/release.md): Android refuses to install over an app with another certificate, so
 * the user exports, uninstalls, installs the release, imports and links again. This test does exactly that, on a fake server that follows the
 * contract, and checks what comes back and that nothing is on the server twice.
 */
class ReinstallTest {
    private val databases = mutableListOf<ErgoDatabase>()
    private val fs = FakeFileSystem()
    private val server = FakeSyncServer()
    private var now = 1_800_000_000_000

    private class Phone(val db: ErgoDatabase, val data: AppData, val tokens: MemoryTokenStore, val server: FakeSyncServer, val clock: () -> Long) {
        fun engine() = SyncEngine(db, data.sessions, server, tokens, DeviceInfo("Pixel 8", "android", "1.0"), clock = clock)
    }

    private fun phone(folder: String): Phone {
        val db = inMemoryErgoDatabase().also { databases += it }
        val tokens = MemoryTokenStore()
        return Phone(db, AppData(db, fs, "/$folder".toPath(), tokens), tokens, server) { now }
    }

    @AfterTest fun close() { databases.forEach { it.close() }; fs.checkNoOpenFiles() }

    @Test fun exportUninstallInstallImportLinkAgainKeepsEverythingAndSendsNothingTwice() = runTest {
        // the debug phone: a profile, three trainings (one with a hart rate), a favourite, linked and synchronised
        val debug = phone("debug")
        debug.data.profile.save(testProfile)
        val uuids = (1..3).map { debug.data.sessions.save(testRecord("Training $it", 1_798_000_000_000L + it * 86_400_000L)) }
            .map { debug.db.sessions().get(it)!!.uuid }
        debug.data.favorites.set("duur-45", true, now)
        assertEquals(LinkResult.Linked("Account acc-1"), debug.engine().link(server.newCode("acc-1", "11111111")))
        assertIs<SyncResult.Done>(debug.engine().sync())
        val onServer = server.account("acc-1").sessions.keys.toSet()
        assertEquals(uuids.toSet(), onServer)
        val putsBefore = server.log.count { it == Op.PUT_SESSION }
        val json = debug.data.exportJson(now, "0.1.0")

        // "uninstall" the debug app (the phone is gone) and install the release: a new database, no link, no token
        val release = phone("release")
        assertNull(release.db.sync().account())
        assertEquals(0, release.data.sessions.all().size)

        // import: everything is new on this phone
        val report = assertIs<ImportReport.Imported>(release.data.importJson(json))
        assertEquals(3, report.added[ImportKind.SESSION])
        assertEquals(1, report.added[ImportKind.PROFILE])
        assertEquals(1, report.added[ImportKind.FAVORITE])
        assertEquals(uuids.toSet(), release.data.sessions.all().map { release.db.sessions().get(it.id)!!.uuid }.toSet(), "the sessions keep their id: that is what prevents duplicates")
        // the link does not come out of an export: link again with a new code, the same account
        assertNull(release.tokens.token)
        assertEquals(LinkResult.Linked("Account acc-1"), release.engine().link(server.newCode("acc-1", "22222222")))
        assertIs<SyncResult.Done>(release.engine().sync(force = true))

        // the account has exactly the same trainings as before: nothing twice
        assertEquals(onServer, server.account("acc-1").sessions.keys.toSet())
        assertEquals(3, server.account("acc-1").sessions.size)
        assertTrue(server.account("acc-1").favorites.contains("duur-45"))
        // importing the file again changes nothing
        val again = assertIs<ImportReport.Imported>(release.data.importJson(json))
        assertTrue(again.added.values.all { it == 0 })
        println("PUT_SESSION before the move: $putsBefore, after: ${server.log.count { it == Op.PUT_SESSION }} (the app sends them again, the server knows the ids)")
    }
}
