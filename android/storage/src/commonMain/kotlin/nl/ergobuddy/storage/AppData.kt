package nl.ergobuddy.storage

import kotlinx.coroutines.flow.first
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.importing.Importer
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.NoTokenStore
import nl.ergobuddy.storage.sync.SyncApi
import nl.ergobuddy.storage.sync.SyncEngine
import nl.ergobuddy.storage.sync.TokenStore
import okio.FileSystem
import okio.Path

/** Everything the app stores, in one place: the repositories plus the operations that span them (export, import and wipe). */
class AppData(
    private val db: ErgoDatabase,
    private val fileSystem: FileSystem,
    private val root: Path,
    private val tokens: TokenStore = NoTokenStore,
) {
    val profile = ProfileRepository(db.profile())
    val sessions = SessionRepository(db, fileSystem, root)
    val devices = DeviceRepository(db.devices())
    val favorites = FavoriteRepository(db)
    val workouts = CustomWorkoutRepository(db.workouts())
    val fitness = FitnessRepository(db.fitness())
    val plans = PlanRepository(db.plans())
    val schedules = ScheduleRepository(db.schedules())
    val account = AccountRepository(db)
    val testAdvice = TestAdviceRepository(db.testAdvice())

    /** One per process: the engine only lets one sync run at a time within itself. */
    /** The token of the linked app, for making a group workout; null when not (or no longer) linked. */
    suspend fun deviceToken(): String? = if (account.status().state == AccountStatus.State.LINKED) tokens.read() else null

    fun syncEngine(
        api: SyncApi, device: DeviceInfo, clock: () -> Long, schedulesEnabled: Boolean = false, utcOffsetMinutes: (Long) -> Int = { 0 },
        scheduleName: suspend (nl.ergobuddy.core.plan.RunningPlan) -> String = { "Schema " + nl.ergobuddy.core.plan.schedule.isoDate(it.plan.request.startEpochDay) },
    ): SyncEngine = SyncEngine(db, sessions, api, tokens, device, schedulesEnabled, utcOffsetMinutes, scheduleName, clock)

    /**
     * How far the fitness measurements have been derived from the sessions (a small text the app owns). It lives next to the sample files, so
     * "Alle gegevens wissen" removes it too.
     */
    fun fitnessMarker(): String? = root.resolve(FITNESS_MARKER).let { file ->
        if (fileSystem.exists(file)) fileSystem.read(file) { readUtf8() } else null
    }

    fun setFitnessMarker(value: String) {
        fileSystem.createDirectories(root)
        fileSystem.write(root.resolve(FITNESS_MARKER)) { writeUtf8(value) }
    }

    /** Which FTP test is planned and where that came from (a small text the app owns). Whether one is planned at all is in [testAdvice]. */
    fun plannedTestMarker(): String? = root.resolve(PLANNED_TEST).let { file ->
        if (fileSystem.exists(file)) fileSystem.read(file) { readUtf8() } else null
    }

    fun setPlannedTestMarker(value: String) {
        fileSystem.createDirectories(root)
        fileSystem.write(root.resolve(PLANNED_TEST)) { writeUtf8(value) }
    }

    /**
     * How this device shows power targets, "WATT" or "SPLIT" (a device setting, a small text the app owns; display only, so never exported or synced).
     * Next to the sample files like the other markers, so "Alle gegevens wissen" removes it and the device goes back to watts. Null = not chosen.
     */
    fun powerDisplayMarker(): String? = root.resolve(POWER_DISPLAY).let { file ->
        if (fileSystem.exists(file)) fileSystem.read(file) { readUtf8() } else null
    }

    fun setPowerDisplayMarker(value: String) {
        fileSystem.createDirectories(root)
        fileSystem.write(root.resolve(POWER_DISPLAY)) { writeUtf8(value) }
    }

    /**
     * The language chosen on this device (a device setting like the power display: never exported or synced). Next to the sample files like the other
     * markers, so "Alle gegevens wissen" removes it. Null = never decided.
     */
    fun languageMarker(): String? = root.resolve(LANGUAGE).let { file ->
        if (fileSystem.exists(file)) fileSystem.read(file) { readUtf8() } else null
    }

    fun setLanguageMarker(value: String) {
        fileSystem.createDirectories(root)
        fileSystem.write(root.resolve(LANGUAGE)) { writeUtf8(value) }
    }

    /**
     * "Alle gegevens wissen": everything on this phone, including the link with an account and its token. Local only: what is on the server stays.
     */
    suspend fun wipeAll() {
        // first, so that a sync that is running can no longer write what it received
        db.sync().deleteAccount()
        tokens.clear()
        sessions.deleteAll()
        db.transactions().run {
            db.sync().deleteAllItems()
            db.favorites().deleteAll()
            db.workouts().deleteAll()
            db.fitness().deleteAll()
            db.plans().deleteAll()
            db.schedules().deleteAll()
            db.testAdvice().delete()
            db.devices().deleteAll()
            db.profile().delete()
        }
    }

    /**
     * A copy of everything as JSON text (export format 2; 3 without a height, 4 with an uploaded schedule): profile, devices, sessions with block results and the 1 Hz samples, favourites,
     * custom and shared workouts, fitness measurements, plans, the test suggestion state and the sync state (never the token). Nothing leaves the device by itself.
     */
    suspend fun exportJson(exportedAtMs: Long, appVersion: String): String = ExportJson.build(
        exportedAtMs, appVersion, profile.get(), devices.observeAll().first(), sessions.all(), ExportExtras.load(db),
    ) { sessions.loadSamples(it) }

    /** What [importJson] would do, without changing anything. */
    suspend fun previewImport(json: String, replaceProfile: Boolean = false): ImportReport =
        Importer(db, fileSystem, root).import(json, replaceProfile, dryRun = true)

    /** Restores an export (format 1 to 4), all or nothing. See [Importer]. */
    suspend fun importJson(json: String, replaceProfile: Boolean = false): ImportReport =
        Importer(db, fileSystem, root).import(json, replaceProfile)

    private companion object {
        const val FITNESS_MARKER = "fitness-derived"
        const val PLANNED_TEST = "planned-test"
        const val POWER_DISPLAY = "power-display"
        const val LANGUAGE = "language"
    }
}
