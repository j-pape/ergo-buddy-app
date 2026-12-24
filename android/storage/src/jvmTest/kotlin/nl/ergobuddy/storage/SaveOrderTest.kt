package nl.ergobuddy.storage

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A session must never be visible without its samples: the fitness measurement, the sync, the history and the celebrations all look at a session the
 * moment it appears. These tests pause the save between its steps (through the file system) and look at the database at that moment.
 */
class SaveOrderTest {
    private lateinit var db: ErgoDatabase
    private val fake = FakeFileSystem()
    private val root = "/data/sessions".toPath()

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }
    @AfterTest fun close() { db.close() }

    /** Calls [onStep] with the name of the step before the file is moved into place and before it is opened. */
    private class Spy(delegate: FakeFileSystem, val onStep: suspend (String) -> Unit) : ForwardingFileSystem(delegate) {
        val steps = ArrayList<String>()
        override fun atomicMove(source: Path, target: Path) {
            steps += "move"
            kotlinx.coroutines.runBlocking { onStep("move") }
            super.atomicMove(source, target)
        }
    }

    private fun record(withSamples: Boolean = true) = SessionRecord(
        "duur-45", "Duur", 1000, 2700, 9000, 180, 150, 125, 24, 80, 200, false, true, null,
        listOf(BlockRecord(0, "Werk", BlockKind.INTERVAL, "100–200 W", 600, 80, 180, 150)),
        if (withSamples) (1..60).map { SamplePoint(it, 180, 150, 24, 125) } else emptyList(),
    )

    @Test
    fun noSessionIsVisibleBeforeItsSampleFileIsInPlace() = runTest {
        var visibleAtMove = -1
        val spy = Spy(fake) { visibleAtMove = db.sessions().allEntities().size }
        val repo = SessionRepository(db, spy, root)
        val id = repo.save(record())
        assertEquals(listOf("move"), spy.steps)
        assertEquals(0, visibleAtMove, "the session row must not exist while its file is still being written")
        // and once the row exists, its samples can be read
        assertEquals(60, repo.loadSamples(id).size)
        assertEquals(1, db.sessions().blocksOf(id).size, "blocks are stored with the session")
    }

    @Test
    fun aSessionWithoutSamplesHasNoFileAndNoPath() = runTest {
        val repo = SessionRepository(db, fake, root)
        val id = repo.save(record(withSamples = false))
        assertEquals(null, db.sessions().get(id)!!.samplesPath)
        assertFalse(fake.exists(root))
    }

    @Test
    fun aFailedStoreRemovesTheFile() = runTest {
        val repo = SessionRepository(db, fake, root)
        db.close()
        runCatching { repo.save(record()) }.exceptionOrNull() ?: error("saving into a closed database must fail")
        assertTrue(fake.listOrNull(root).orEmpty().isEmpty(), "no orphan file after a failed store")
        db = inMemoryErgoDatabase()
    }

    private val uuidA = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"
    private val uuidB = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5c"
    private val old = 1_000L
    private val now = 1_000_000_000L

    private fun write(name: String) = fake.write(root / name) { writeUtf8("x") }

    @Test
    fun onlyLeftoversOfASaveAreRemoved() = runTest {
        val repo = SessionRepository(db, fake, root)
        val id = repo.save(record())
        val kept = db.sessions().get(id)!!.samplesPath!!
        fake.createDirectories(root)
        write("s-$uuidA.ebs")          // no row: an orphan of a crashed save
        write("s-$uuidB.ebs.tmp")      // temporary
        write("s7.ebs.tmp")            // temporary of the old naming
        write("s7.ebs")                // old file without a row: still the user's data
        write("fitness-derived")       // markers live in the same folder
        write("planned-test")
        write("something-else.txt")
        fake.createDirectories(root / "s-$uuidA.ebs.d")
        val removed = repo.removeOrphans(nowMs = Long.MAX_VALUE / 2)
        assertEquals(3, removed)
        assertEquals(
            setOf(kept, "s7.ebs", "fitness-derived", "planned-test", "something-else.txt", "s-$uuidA.ebs.d"),
            fake.list(root).map { it.name }.toSet(),
        )
        assertEquals(60, repo.loadSamples(id).size)
    }

    @Test
    fun aFileThatIsRecentOrOfUnknownAgeIsLeftAlone() = runTest {
        val repo = SessionRepository(db, fake, root)
        fake.createDirectories(root)
        write("s-$uuidA.ebs")
        val modified = fake.metadata(root / "s-$uuidA.ebs").lastModifiedAtMillis!!
        assertEquals(0, repo.removeOrphans(nowMs = modified + 1_000))
        assertEquals(1, repo.removeOrphans(nowMs = modified + 11 * 60_000L))
        // a file system that does not know the age: nothing is deleted
        val unknown = object : ForwardingFileSystem(fake) {
            override fun metadataOrNull(path: Path) = super.metadataOrNull(path)?.let { okio.FileMetadata(it.isRegularFile, it.isDirectory, it.symlinkTarget, it.size, null, null, null) }
        }
        write("s-$uuidB.ebs")
        assertEquals(0, SessionRepository(db, unknown, root).removeOrphans(nowMs = Long.MAX_VALUE / 2))
    }

    @Test
    fun aCancellationDuringTheSaveNeverCostsTheSession() = runTest {
        var current: kotlinx.coroutines.Job? = null
        // the cancellation arrives right after the sample file is in place, before the row is stored
        val spy = object : ForwardingFileSystem(fake) {
            override fun atomicMove(source: Path, target: Path) { super.atomicMove(source, target); current!!.cancel() }
        }
        val repo = SessionRepository(db, spy, root)
        var id = -1L
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { current = coroutineContext[kotlinx.coroutines.Job]; id = repo.save(record()) }
        job.join()
        assertTrue(id > 0, "the save finished although it was cancelled")
        assertEquals(1, db.sessions().allEntities().size)
        assertEquals(60, repo.loadSamples(id).size)
    }
}
