package nl.ergobuddy.ui

import okio.FileHandle
import okio.ForwardingFileSystem
import okio.Path
import okio.Sink
import okio.Source
import okio.fakefilesystem.FakeFileSystem

/**
 * A [FakeFileSystem] that may be used from several threads. The fake itself is not thread safe: reading the samples of a session on `Dispatchers.IO` while
 * the test thread opens or closes another file made it fail with a NullPointerException in `findOpenFile`, which showed up as the random
 * "UncaughtExceptionsBeforeTest" in a later, unrelated test. Every call, and closing what it returned, takes the same lock.
 */
class SynchronizedFileSystem(private val fake: FakeFileSystem = FakeFileSystem()) : ForwardingFileSystem(fake) {
    private val lock = Any()

    private class LockedSource(val d: Source, val lock: Any) : Source by d {
        override fun read(sink: okio.Buffer, byteCount: Long): Long = synchronized(lock) { d.read(sink, byteCount) }
        override fun close() = synchronized(lock) { d.close() }
    }

    private class LockedSink(val d: Sink, val lock: Any) : Sink by d {
        override fun write(source: okio.Buffer, byteCount: Long) = synchronized(lock) { d.write(source, byteCount) }
        override fun flush() = synchronized(lock) { d.flush() }
        override fun close() = synchronized(lock) { d.close() }
    }

    override fun source(file: Path): Source = synchronized(lock) { LockedSource(super.source(file), lock) }
    override fun sink(file: Path, mustCreate: Boolean): Sink = synchronized(lock) { LockedSink(super.sink(file, mustCreate), lock) }
    override fun appendingSink(file: Path, mustExist: Boolean): Sink = synchronized(lock) { LockedSink(super.appendingSink(file, mustExist), lock) }
    override fun openReadOnly(file: Path): FileHandle = synchronized(lock) { super.openReadOnly(file) }
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle = synchronized(lock) { super.openReadWrite(file, mustCreate, mustExist) }
    override fun metadataOrNull(path: Path) = synchronized(lock) { super.metadataOrNull(path) }
    override fun listOrNull(dir: Path) = synchronized(lock) { super.listOrNull(dir) }
    override fun createDirectory(dir: Path, mustCreate: Boolean) = synchronized(lock) { super.createDirectory(dir, mustCreate) }
    override fun atomicMove(source: Path, target: Path) = synchronized(lock) { super.atomicMove(source, target) }
    override fun delete(path: Path, mustExist: Boolean) = synchronized(lock) { super.delete(path, mustExist) }
}
