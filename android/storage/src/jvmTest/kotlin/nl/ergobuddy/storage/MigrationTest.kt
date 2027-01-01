package nl.ergobuddy.storage

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.SamplePoint
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer
import okio.use
import org.junit.Rule
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** The migrations on filled databases, as an installed app has them: sessions with the machine's own split and a sample file each. */
class MigrationTest {
    private val folder: Path = Files.createTempDirectory("ergo-migration")
    private val dbPath: Path = folder.resolve("ergo.db")

    @get:Rule val helper = MigrationTestHelper(
        Paths.get("schemas"), dbPath, BundledSQLiteDriver(), ErgoDatabase::class, { ErgoDatabaseConstructor.initialize() },
    )

    private val samples = List(30) { SamplePoint(it + 1, 120, 118, 22, 143) }
    private val startedAt = 1_798_300_000_000

    private fun SQLiteConnection.fill() {
        execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', NULL, " +
                "'[111,130,148,167]', 5, 1)",
        )
        execSQL("INSERT INTO devices (address, name, kind, lastSeen) VALUES ('AA:01', 'WaterRower', 'FTMS_ROWER', 9)")
        execSQL(
            "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, ftpEstimated, completed) VALUES (4, 'ramp-test', 'Ramp', 99, 600, 1, 1)",
        )
        for (i in 1..3) {
            execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, avgHr, avgSplitS, avgSpm, " +
                    "timeInTargetPct, ftpUsedW, ftpEstimated, completed, ftpCandidateW, samplesPath) VALUES ($i, 'duur-45', 'Duur 45 min', " +
                    "${startedAt + i}, 2700, 9000, 122, 120, 151, 21, 80, 200, 0, 1, NULL, 's$i.ebs')",
            )
            execSQL(
                "INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS, inTargetPct, avgPowerW, avgHr) " +
                    "VALUES ($i, 0, 'Warming-up', 'WARMUP', '100-130 W', 600, 70, 115, 110)",
            )
            FileSystem.SYSTEM.sink(folder.toOkioPath() / "s$i.ebs").buffer().use { SampleFile.write(it, samples, machineDistance = true) }
        }
    }

    @Test fun allDataSurvivesAndSessionsGetAStableId() = runTest {
        val old = helper.createDatabase(1)
        old.fill()
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            assertEquals("Sanne", data.profile.get()?.name)
            assertEquals(172, data.profile.get()?.heightCm)
            assertEquals(listOf(111, 130, 148, 167), data.profile.get()?.hrZoneBounds)
            assertEquals(listOf("WaterRower"), db.devices().all().map { it.name })
            val all = db.sessions().allEntities()
            assertEquals(listOf("ramp-test"), all.filter { it.ftpTest }.map { it.workoutId })
            val entities = all.filterNot { it.ftpTest }
            assertEquals(3, entities.size)
            for (e in entities) {
                assertEquals(e.uuid, Uuid.parse(e.uuid).toString(), "a canonical UUID")
                assertEquals('7', e.uuid[14], "version 7")
                assertTrue(e.uuid[19] in "89ab", "variant")
                assertEquals(e.startedAt, (e.uuid.take(8) + e.uuid.substring(9, 13)).toLong(16), "made from the start time")
                assertNull(e.demo, "whether a version 1 session was a demo is not known")
                assertNull(e.machineKind)
                assertNull(e.heartRateSource)
                assertEquals(151, e.avgSplitS, "the stored split stays as it was")
                assertEquals(9000, e.distanceM)
                assertEquals(samples, data.sessions.loadSamples(e.id))
                assertEquals(listOf("Warming-up"), data.sessions.get(e.id)?.record?.blocks?.map { it.name })
            }
            assertEquals(3, entities.map { it.uuid }.toSet().size)
            assertEquals(4, db.sessions().countUnknownOrigin())
            // and the new tables are there and empty
            assertTrue(data.favorites.ids().isEmpty() && data.workouts.all().isEmpty() && data.plans.all().isEmpty() && data.fitness.all().isEmpty())
            assertNull(db.sync().account())
        } finally { db.close() }
    }

    @Test fun anEmptyDatabaseMigratesToo() = runTest {
        helper.createDatabase(1).close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()
    }

    /** What a backup does not hold: favourites, own and shared workouts, and changes still waiting to be sent to a linked account. */
    @Test fun favouritesOwnWorkoutsAndTheSyncQueueOfVersionTwoStay() = runTest {
        val account = SyncAccountEntity(
            installationId = "installation-1", status = SyncAccountEntity.LINKED, accountId = "account-1", accountName = "Sanne", deviceId = "device-1",
            linkedAt = 1, heartRateConsent = true, cursor = "cursor-42", cursorContract = 1, lastSyncAt = 2,
        )
        val own = CustomWorkoutEntity("own-1", CustomWorkoutEntity.OWN, "Eigen", "DUUR", null, 3, 1, "{\"blocks\":[]}", "account-1", null, 7)
        val shared = CustomWorkoutEntity("shared-1", CustomWorkoutEntity.SHARED, "Gedeeld", null, "Piet", 1, 1, "{}", null, "code-1", 8)
        // every state an item of the queue can wait in, with what a retry needs
        val queue = listOf(
            SyncItemEntity("account-1", SyncKind.FAVORITE, "duur-45", SyncState.PENDING_UPSERT),
            SyncItemEntity("account-1", SyncKind.FAVORITE, "own-1", SyncState.PENDING_DELETE, mayBeOnServer = true, attempts = 2, nextAttemptAt = 99, lastError = "timeout"),
            SyncItemEntity("account-1", SyncKind.PROFILE, SyncKind.PROFILE_ID, SyncState.SENT, mayBeOnServer = true, sentValue = "{\"ftp\":200}"),
            SyncItemEntity("account-1", SyncKind.SESSION, "session-1", SyncState.REJECTED, attempts = 1, rejectedByVersion = "0.1.0"),
        )

        val old = helper.createDatabase(2)
        old.execSQL("INSERT INTO favorites (workoutId, createdAt) VALUES ('duur-45', 11), ('own-1', 12)")
        for (w in listOf(own, shared)) {
            old.insert(
                "INSERT INTO custom_workouts (id, origin, name, category, sharedBy, version, schemaVersion, document, accountId, shareCode, updatedAt) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                w.id, w.origin, w.name, w.category, w.sharedBy, w.version, w.schemaVersion, w.document, w.accountId, w.shareCode, w.updatedAt,
            )
        }
        old.insert(
            "INSERT INTO sync_account (id, installationId, status, accountId, accountName, deviceId, linkedAt, heartRateConsent, cursor, " +
                "cursorContract, lastSyncAt, lastError, failures, notBefore, upgradeBlockedVersion) VALUES (1, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, NULL, 0, 0, NULL)",
            account.installationId, account.status, account.accountId, account.accountName, account.deviceId, account.linkedAt, account.cursor,
            account.cursorContract, account.lastSyncAt,
        )
        for (i in queue) {
            old.insert(
                "INSERT INTO sync_items (accountId, kind, entityId, state, mayBeOnServer, attempts, nextAttemptAt, lastError, rejectedByVersion, " +
                    "sentValue) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                i.accountId, i.kind, i.entityId, i.state, if (i.mayBeOnServer) 1 else 0, i.attempts, i.nextAttemptAt, i.lastError, i.rejectedByVersion,
                i.sentValue,
            )
        }
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            assertEquals(setOf("duur-45", "own-1"), data.favorites.ids())
            assertEquals(listOf(own, shared), data.workouts.all().sortedBy { it.id })
            assertEquals(account, db.sync().account())
            assertEquals(queue.sortedBy { it.kind + it.entityId }, db.sync().allItems().sortedBy { it.kind + it.entityId })
            assertEquals(2, db.sync().pendingCount("account-1"))
        } finally { db.close() }
    }

    /** Version 4 rebuilds the profile table: every value of the old one is still there, and the height can now be cleared. */
    @Test fun theProfileOfVersionThreeStaysAndItsHeightCanBeCleared() = runTest {
        val old = helper.createDatabase(3)
        old.execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', " +
                "'[55,75,90,105,120]', '[111,130,148,167]', 6, 1)",
        )
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val stored = db.profile().get()!!
            assertEquals(
                ProfileEntity(1, "Sanne", 1986, "VROUW", 78.5, 172, 185, 52, 200, 5, "KARVONEN", "[55,75,90,105,120]", "[111,130,148,167]", 6, true),
                stored,
            )
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            data.profile.save(data.profile.get()!!.copy(heightCm = null))
            assertNull(data.profile.get()!!.heightCm)
        } finally { db.close() }
    }

    private fun SQLiteConnection.insert(sql: String, vararg values: Any?) {
        val statement = prepare(sql)
        try {
            values.forEachIndexed { i, v ->
                when (v) {
                    null -> statement.bindNull(i + 1)
                    is String -> statement.bindText(i + 1, v)
                    is Int -> statement.bindLong(i + 1, v.toLong())
                    is Long -> statement.bindLong(i + 1, v)
                    else -> error("unsupported value $v")
                }
            }
            statement.step()
        } finally {
            statement.close()
        }
    }

    /** As an installed app has it after version 2: a stopped plan with its weeks and workouts, and a running one of a race. */
    @Test fun thePlansOfVersionTwoStayAsTheyWere() = runTest {
        val old = helper.createDatabase(2)
        for ((id, status) in listOf(1 to "STOPPED", 2 to "ACTIVE")) {
            old.execSQL(
                "INSERT INTO plans (id, status, createdAt, goal, weeks, perWeek, maxMinutes, level, startEpochDay, fixedDays, raceEpochDay, " +
                    "raceDistanceM, ftpAtStartW, pausedSince, missedAnsweredThrough, revision) VALUES ($id, '$status', ${id * 10}, 'RACE', NULL, 3, 45, " +
                    "'ONCE_OR_TWICE', 20808, '[1,4,6]', 20860, 5000, 200, NULL, NULL, 0)",
            )
            old.execSQL("INSERT INTO plan_weeks (planId, number, mondays, kind, skipped) VALUES ($id, 1, '[20808]', 'BUILD', 0)")
            old.execSQL(
                "INSERT INTO planned_workouts (planId, weekNumber, position, workoutKey, workoutId, weekday, importance, stimulus, load) " +
                    "VALUES ($id, 1, 0, 'w1-1', 'duur-45', 1, 'KEY', 'ENDURANCE', 30)",
            )
        }
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val plans = AppData(db, FileSystem.SYSTEM, folder.toOkioPath()).plans.all().sortedBy { it.plan.id }
            assertEquals(listOf("STOPPED", "ACTIVE"), plans.map { it.plan.status })
            for (stored in plans) {
                assertNull(stored.plan.longDay)
                assertNull(stored.plan.turnOnMinutes)
                assertNull(stored.plan.raceStartMinute)
                val running = stored.toRunningPlan()!!
                assertEquals(5000, running.plan.request.race?.distanceM)
                assertNull(running.plan.request.race?.turns)
                assertEquals(listOf("duur-45"), running.plan.weeks.single().workouts.map { it.workoutId })
            }
        } finally { db.close() }
    }

    /**
     * Version 5 adds columns and a table: a filled version 4 (a profile, sessions, a stopped and a running plan, a linked account) comes out the same,
     * the plans are generated ones, and the new parts are empty.
     */
    @Test fun aFilledVersionFourStaysAsItWasWithARunningGeneratedPlan() = runTest {
        val old = helper.createDatabase(4)
        old.execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, NULL, 185, 52, 200, 5, 'KARVONEN', NULL, NULL, 5, 1)",
        )
        for (i in 1..3) {
            old.execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, ftpEstimated, completed, uuid, ftpTest) " +
                    "VALUES ($i, 'duur-45', 'Duur 45 min', ${startedAt + i}, 2700, 9000, 122, 0, 1, 'uuid-$i', 0)",
            )
        }
        for ((id, status) in listOf(1 to "STOPPED", 2 to "ACTIVE")) {
            old.execSQL(
                "INSERT INTO plans (id, status, createdAt, goal, weeks, perWeek, maxMinutes, level, startEpochDay, fixedDays, raceEpochDay, " +
                    "raceDistanceM, ftpAtStartW, pausedSince, missedAnsweredThrough, revision, turnOnMinutes, turnOffMinutes, longDay, longDayMinutes, " +
                    "raceStartMinute) VALUES ($id, '$status', ${id * 10}, 'RACE', NULL, 3, 60, 'ONCE_OR_TWICE', 20808, '[3,6,7]', 20940, 100000, 200, " +
                    "20850, 20843, 2, 45, 30, 7, 45, 600)",
            )
            old.execSQL("INSERT INTO plan_weeks (planId, number, mondays, kind, skipped) VALUES ($id, 1, '[20808]', 'BUILD', 0)")
            old.execSQL("INSERT INTO plan_weeks (planId, number, mondays, kind, skipped) VALUES ($id, 2, '[20815,20822]', 'LIGHT', 1)")
            old.execSQL(
                "INSERT INTO planned_workouts (planId, weekNumber, position, workoutKey, workoutId, weekday, importance, stimulus, load) " +
                    "VALUES ($id, 1, 0, 'w1-1', 'duur-45', 3, 'KEY', 'ENDURANCE', 30)",
            )
        }
        old.execSQL(
            "INSERT INTO sync_account (id, installationId, status, accountId, accountName, deviceId, linkedAt, heartRateConsent, cursor, " +
                "cursorContract, lastSyncAt, lastError, failures, notBefore, upgradeBlockedVersion) VALUES (1, 'i-1', 'LINKED', 'a-1', 'Sanne', 'd-1', 1, " +
                "1, 'c-1', 1, 2, NULL, 0, 0, NULL)",
        )
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            assertEquals("Sanne", data.profile.get()?.name)
            assertEquals(3, db.sessions().allEntities().filterNot { it.ftpTest }.size)
            assertEquals(listOf("uuid-1", "uuid-2", "uuid-3"), db.sessions().allEntities().map { it.uuid }.sorted())
            val plans = data.plans.all().sortedBy { it.plan.id }
            assertEquals(listOf("STOPPED", "ACTIVE"), plans.map { it.plan.status })
            for (stored in plans) {
                assertEquals(PlanEntity.GENERATED, stored.plan.source)
                assertNull(stored.plan.title)
                assertNull(stored.plan.remoteId)
                assertNull(stored.plan.remoteState)
                assertEquals(emptyList(), stored.ownWorkouts)
                assertNull(stored.workouts.single().note)
                // a running plan keeps everything of it: a pause, the answered weeks, the long day and the turns
                val running = stored.toRunningPlan()!!
                assertEquals(20850, running.pausedSince)
                assertEquals(20843, running.missedAnsweredThrough)
                assertEquals(7, running.plan.request.longDay)
                assertEquals(30, running.plan.request.race?.turns?.offMinutes)
                assertEquals(listOf(20815L, 20822L), running.plan.weeks[1].mondays)
                assertTrue(!running.plan.request.uploaded)
            }
            val account = db.sync().account()!!
            assertEquals("a-1", account.accountId)
            assertTrue(!account.schedulesConsent, "nothing goes to the account until the owner says so")
        } finally { db.close() }
    }

    /** What an installed 0.5.x app has: sessions with blocks and a sample file, a profile and a device, all in schema 5. */
    @Test fun versionFiveDataSurvivesTheGameColumnAndTakesARaceAfterwards() = runTest {
        val old = helper.createDatabase(5)
        old.execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', NULL, '[111,130,148,167]', 5, 1)",
        )
        old.execSQL("INSERT INTO devices (address, name, kind, lastSeen) VALUES ('AA:01', 'PM5', 'PM5', 9)")
        for (i in 1..3) {
            old.execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, avgHr, avgSplitS, avgSpm, timeInTargetPct, " +
                    "ftpUsedW, ftpEstimated, completed, ftpCandidateW, samplesPath, uuid, demo, machineKind, machineId, heartRateSource, ftpTest) " +
                    "VALUES ($i, 'duur-45', 'Duur 45 min', ${startedAt + i}, 2700, 9000, 122, 120, 151, 21, 80, 200, 0, 1, NULL, 's-uuid-$i.ebs', 'uuid-$i', 0, 'PM5', NULL, 'STRAP', 0)",
            )
            old.execSQL(
                "INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS, inTargetPct, avgPowerW, avgHr) " +
                    "VALUES ($i, 0, 'Warming-up', 'WARMUP', '100-130 W', 600, 70, 115, 110)",
            )
            FileSystem.SYSTEM.sink(folder.toOkioPath() / "s-uuid-$i.ebs").buffer().use { SampleFile.write(it, samples) }
        }
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            assertEquals("Sanne", data.profile.get()?.name)
            val all = db.sessions().allEntities().sortedBy { it.id }
            assertEquals(listOf("uuid-1", "uuid-2", "uuid-3"), all.map { it.uuid })
            for (e in all) {
                assertNull(e.game, "an existing session is no game")
                assertEquals(9000, e.distanceM)
                assertEquals(80, e.timeInTargetPct)
                assertEquals("PM5", e.machineKind)
                assertEquals(samples, data.sessions.loadSamples(e.id))
                val record = data.sessions.get(e.id)!!.record
                assertNull(record.game)
                assertEquals(listOf("Warming-up"), record.blocks.map { it.name })
            }
            // and a race can be stored next to them
            val game = nl.ergobuddy.core.session.GameRecord.parse("""{"type":"race","v":1,"course":"500"}""")!!
            val id = data.sessions.save(all.first().let { data.sessions.get(it.id)!!.record }.copy(workoutId = "race-500", workoutName = "Race 500 m", game = game))
            assertEquals(game, data.sessions.get(id)!!.record.game)
            assertEquals(4, db.sessions().allEntities().size)
        } finally { db.close() }
    }

    /**
     * Version 7 adds the energy columns to the sessions. A filled version 6 (sessions with samples, a game, a demo session and one without a sample
     * file) comes out the same, its energy is not computed yet, and the background fill then gives it the energy and a comparison, oldest first.
     */
    @Test fun versionSixSessionsStayAndGetTheirEnergyInTheBackground() = runTest {
        val old = helper.createDatabase(6)
        old.execSQL("INSERT INTO devices (address, name, kind, lastSeen) VALUES ('AA:01', 'PM5', 'PM5', 9)")
        val watts = listOf(100, 150, 200)
        for (i in 1..3) {
            old.execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, avgHr, avgSplitS, avgSpm, timeInTargetPct, " +
                    "ftpUsedW, ftpEstimated, completed, ftpCandidateW, samplesPath, uuid, demo, machineKind, machineId, heartRateSource, ftpTest, game) " +
                    "VALUES ($i, 'duur-45', 'Duur 45 min', ${startedAt + i * 1000}, 2700, 9000, ${watts[i - 1]}, 120, 151, 21, 80, 200, 0, 1, NULL, " +
                    "'s-uuid-$i.ebs', 'uuid-$i', ${if (i == 3) 1 else 0}, 'PM5', NULL, 'STRAP', 0, NULL)",
            )
            old.execSQL(
                "INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS, inTargetPct, avgPowerW, avgHr) " +
                    "VALUES ($i, 0, 'Warming-up', 'WARMUP', '100-130 W', 600, 70, 115, 110)",
            )
            FileSystem.SYSTEM.sink(folder.toOkioPath() / "s-uuid-$i.ebs").buffer().use {
                SampleFile.write(it, List(3600) { t -> SamplePoint(t, watts[i - 1], 120, 22, 140) })
            }
        }
        // one without a sample file and one whose file is gone: their blocks and average are used
        old.execSQL(
            "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, avgPowerW, ftpEstimated, completed, uuid, ftpTest) " +
                "VALUES (4, 'duur-45', 'Zonder', ${startedAt + 4000}, 1800, 120, 0, 1, 'uuid-4', 0)",
        )
        old.execSQL("INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS, inTargetPct, avgPowerW, avgHr) VALUES (4, 0, 'A', 'FREE', '', 1800, NULL, 120, NULL)")
        old.execSQL(
            "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, ftpEstimated, completed, samplesPath, uuid, ftpTest) " +
                "VALUES (5, 'duur-45', 'Geen vermogen', ${startedAt + 5000}, 600, 0, 1, 's-weg.ebs', 'uuid-5', 0)",
        )
        old.close()
        helper.runMigrationsAndValidate(7, Migrations.ALL.toList()).close()

        val db = openErgoDatabase(dbPath.toOkioPath())
        try {
            val data = AppData(db, FileSystem.SYSTEM, folder.toOkioPath())
            val before = db.sessions().allEntities().sortedBy { it.id }
            assertEquals(5, before.size)
            for (e in before) {
                assertNull(e.energyWh)
                assertEquals(0, e.energyVersion, "not computed yet")
                assertNull(e.comparisonId)
            }
            // what existed is unchanged and readable while the energy is not there yet
            assertEquals(listOf("uuid-1", "uuid-2", "uuid-3", "uuid-4", "uuid-5"), before.map { it.uuid })
            assertEquals(9000, before[0].distanceM)
            assertEquals(null, data.sessions.get(1)!!.energyWh)

            assertEquals(5, data.sessions.backfillEnergy(batchSize = 2))
            val after = db.sessions().allEntities().sortedBy { it.id }
            assertEquals(listOf(100 * 3600 / 3600.0, 150.0, 200.0), after.take(3).map { it.energyWh })
            assertEquals(120 * 1800 / 3600.0, after[3].energyWh, "no file: the blocks")
            assertNull(after[4].energyWh, "no power at all: none")
            assertTrue(after.all { it.energyVersion >= 1 })
            assertNull(after[4].comparisonId)
            val picks = after.take(4).map { it.comparisonId }
            assertTrue(picks.all { it != null })
            assertEquals(picks.size, picks.toSet().size, "neighbours differ: $picks")
            // and the rest of the row is what it was
            for ((b, a) in before.zip(after)) assertEquals(b.copy(energyWh = a.energyWh, energyVersion = a.energyVersion, comparisonId = a.comparisonId), a)
            assertEquals(0, data.sessions.backfillEnergy(), "done once")
        } finally { db.close() }
    }
}
