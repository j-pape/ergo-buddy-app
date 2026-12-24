package nl.ergobuddy.storage

import android.content.Context
import androidx.room.Room
import okio.Path
import okio.Path.Companion.toOkioPath

@Volatile private var instance: ErgoDatabase? = null
private val lock = Any()

/** Android: the database on **framework SQLite** (the device's own SQLite), `ergo-buddy.db` in `Context.getDatabasePath`. One instance per process. */
fun ErgoDatabase.Companion.get(context: Context): ErgoDatabase = instance ?: synchronized(lock) {
    instance ?: Room.databaseBuilder(context.applicationContext, ErgoDatabase::class.java, ErgoDatabase.NAME)
        .addMigrations(*Migrations.ALL)
        .build().also { instance = it }
}

/** In-memory database for Android tests. */
fun ErgoDatabase.Companion.inMemory(context: Context): ErgoDatabase =
    Room.inMemoryDatabaseBuilder(context, ErgoDatabase::class.java).allowMainThreadQueries().build()

/** The folder for the sample files of sessions (`filesDir/sessions`). */
fun sessionsRoot(context: Context): Path = context.filesDir.resolve("sessions").toOkioPath()

/** Everything the app stores, on Android: the framework-SQLite database and `filesDir/sessions`. */
fun appData(context: Context): AppData =
    AppData(ErgoDatabase.get(context), okio.FileSystem.SYSTEM, sessionsRoot(context), keystoreTokenStore(context.applicationContext))
