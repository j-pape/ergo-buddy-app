package nl.ergobuddy.storage

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path

/** Native (iOS, and linuxX64 for tests on Linux): bundled SQLite, database file `ergo-buddy.db` in [dir] (created if needed). */
fun openErgoDatabase(dir: Path): ErgoDatabase {
    FileSystem.SYSTEM.createDirectories(dir)
    return Room.databaseBuilder<ErgoDatabase>(name = (dir / ErgoDatabase.NAME).toString())
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(*Migrations.ALL)
        .build()
}

/** In-memory database for tests. */
fun inMemoryErgoDatabase(): ErgoDatabase = Room.inMemoryDatabaseBuilder<ErgoDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
