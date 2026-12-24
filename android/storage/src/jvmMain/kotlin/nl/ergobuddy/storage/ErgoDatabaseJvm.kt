package nl.ergobuddy.storage

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import okio.Path

/** JVM (tests and tooling only): bundled SQLite, as on iOS. */
fun openErgoDatabase(file: Path): ErgoDatabase = Room.databaseBuilder<ErgoDatabase>(name = file.toString())
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .addMigrations(*Migrations.ALL)
    .build()

/** In-memory database for tests. */
fun inMemoryErgoDatabase(): ErgoDatabase = Room.inMemoryDatabaseBuilder<ErgoDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
