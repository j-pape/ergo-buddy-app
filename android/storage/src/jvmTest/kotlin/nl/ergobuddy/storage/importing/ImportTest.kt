package nl.ergobuddy.storage.importing

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.displaySplitSec
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.FitnessMeasurementEntity
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.PlanWeekEntity
import nl.ergobuddy.storage.PlannedWorkoutEntity
import nl.ergobuddy.storage.StoredPlan
import nl.ergobuddy.storage.SyncItemEntity
import nl.ergobuddy.storage.SyncKind
import nl.ergobuddy.storage.SyncState
import nl.ergobuddy.storage.TestAdviceEntity
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.testProfile
import nl.ergobuddy.storage.testRecord
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportTest {
    private val databases = mutableListOf<ErgoDatabase>()
    private val fs = FakeFileSystem()

    private fun database() = inMemoryErgoDatabase().also { databases += it }

    private fun data(db: ErgoDatabase = database(), folder: String = "/b") = AppData(db, fs, folder.toPath())

    @AfterTest fun close() { databases.forEach { it.close() }; fs.checkNoOpenFiles() }

    /** An export of the app of schema version 1, as that version wrote it. */
    private val v1 = javaClass.getResource("/export-v1.json")!!.readText()

    private suspend fun filled(): AppData {
        val db = database()
        val data = data(db, "/a")
        data.profile.save(testProfile.copy(name = "Sa\"nne\n", powerZoneBoundsPct = listOf(50, 70, 85, 100, 115)))
        data.devices.save(DeviceEntity("AA:01", "WaterRower", "FTMS_ROWER", 5))
        val first = data.sessions.save(testRecord("eerste", 1000))
        data.sessions.save(testRecord("demo", 2000, nl.ergobuddy.storage.realRower.copy(demo = true)))
        data.sessions.save(testRecord("onbekend", 3000, null, seconds = 0))
        data.favorites.set("duur-45", true, 7)
        data.workouts.addShared(CustomWorkoutEntity("s1", "SHARED", "Van Jos", "interval", "Jos", 2, 1, "{\"a\":\"ü\"}", null, "k7Xp2", 8))
        data.fitness.save(FitnessMeasurementEntity(first, 1000, "FTMS_ROWER", "STRAP", 122.5, 120.0, null, 200, 1))
        data.plans.save(
            StoredPlan(
                PlanEntity(0, "ACTIVE", 9, "FITTER", 8, 3, 45, "HARDLY", 20_000, "[1,3,5]", null, null, 200, null, 19_990, 1),
                listOf(PlanWeekEntity(1, 1, "[19999,20006]", "BUILD", false), PlanWeekEntity(1, 2, "[20013]", "LIGHT", true)),
                listOf(
                    PlannedWorkoutEntity(1, 1, 0, "w1-a", "duur-45", 1, "KEY", "ENDURANCE", 40),
                    PlannedWorkoutEntity(1, 2, 0, "w2-a", "duur-45", null, "EASY", "ENDURANCE", 20),
                ),
            ),
        )
        data.testAdvice.save(TestAdviceEntity(comparisonSinceMs = 5, quietUntilMs = null, testPlanned = true))
        return data
    }

    private fun imported(report: ImportReport) = assertIs<ImportReport.Imported>(report, "$report")

    @Test fun exportImportIntoAnEmptyDatabaseGivesTheSameData() = runTest {
        val source = filled()
        val json = source.exportJson(1234, "1.0")
        val target = data()
        val report = imported(target.importJson(json))
        assertEquals(2, report.format)
        assertEquals(3, report.added[ImportKind.SESSION])
        assertEquals(
            setOf(ImportKind.PROFILE, ImportKind.DEVICE, ImportKind.SESSION, ImportKind.FAVORITE, ImportKind.WORKOUT, ImportKind.MEASUREMENT, ImportKind.PLAN, ImportKind.TEST_ADVICE),
            report.added.keys,
        )
        assertTrue(report.skipped.isEmpty(), "${report.skipped}")
        assertEquals(json, target.exportJson(1234, "1.0"))
        // everything, except that the export gives the split the app shows (from the watts), not a stored machine split
        assertEquals(source.sessions.loadSamples(1).map { it.copy(splitSec = it.displaySplitSec) }, target.sessions.loadSamples(1))
    }

    @Test fun importedSessionsGetTheirEnergyAndTheExportStaysTheSame() = runTest {
        val source = filled()
        val json = source.exportJson(1234, "1.0")
        val target = data()
        imported(target.importJson(json))
        val all = target.sessions.all().sortedBy { it.record.startedAtMs }
        // the session without samples has the block averages to go by; every session with power has energy and a comparison
        assertTrue(all.all { it.energyWh != null }, "${all.map { it.energyWh }}")
        val big = all.filter { it.energyWh!! >= 7.2 } // the short ones of the test data are too small to compare with anything
        assertTrue(big.isNotEmpty() && big.all { it.comparisonId != null })
        // the energy is local: not in the export, and importing the same file again changes nothing
        assertEquals(json, target.exportJson(1234, "1.0"))
        val before = all.map { it.energyWh to it.comparisonId }
        imported(target.importJson(json))
        assertEquals(before, target.sessions.all().sortedBy { it.record.startedAtMs }.map { it.energyWh to it.comparisonId })
    }

    @Test fun aProfileWithoutAHeightGivesFormatThreeAndComesBackWithoutOne() = runTest {
        val source = data(folder = "/a")
        source.profile.save(testProfile.copy(heightCm = null))
        val json = source.exportJson(1234, "1.0")
        assertTrue("\"format\": 3," in json && "\"heightCm\": null," in json, json)
        val target = data()
        assertEquals(3, imported(target.importJson(json)).format)
        assertEquals(source.profile.get(), target.profile.get())
        assertEquals(json, target.exportJson(1234, "1.0"))
    }

    @Test fun aPreviewSaysWhatWouldHappenAndChangesNothing() = runTest {
        val json = filled().exportJson(1234, "1.0")
        val db = database()
        val target = data(db)
        val preview = imported(target.previewImport(json))
        assertNull(target.profile.get())
        assertTrue(db.sessions().allEntities().isEmpty() && target.favorites.ids().isEmpty() && target.plans.all().isEmpty())
        assertTrue(!fs.exists("/b".toPath()) || fs.list("/b".toPath()).isEmpty())
        assertEquals(preview, target.importJson(json))
    }

    @Test fun importingTwiceAddsNothing() = runTest {
        val json = filled().exportJson(1234, "1.0")
        val target = data()
        target.importJson(json)
        val report = imported(target.importJson(json))
        assertTrue(report.added.isEmpty() && report.replaced.isEmpty(), "$report")
        assertTrue(report.skipped.all { it.reason == SkipReason.ALREADY_PRESENT }, "${report.skipped}")
        assertEquals(json, target.exportJson(1234, "1.0"))
    }

    @Test fun importingTheOwnExportReportsEverythingAsPresent() = runTest {
        val source = filled()
        val report = imported(source.importJson(source.exportJson(1234, "1.0")))
        assertTrue(report.added.isEmpty() && report.replaced.isEmpty(), "$report")
        assertTrue(report.skipped.all { it.reason == SkipReason.ALREADY_PRESENT }, "${report.skipped}")
    }

    @Test fun aVersionOneExportIsReadAndImportedOnlyOnce() = runTest {
        val db = database()
        val target = data(db)
        val report = imported(target.importJson(v1))
        assertEquals(1, report.format)
        assertEquals(2, report.added[ImportKind.SESSION])
        assertEquals("Sa\"nne", target.profile.get()?.name)
        assertTrue(target.profile.get()!!.onboardingDone)
        val sessions = db.sessions().allEntities()
        assertEquals(listOf("Vrij", "Drempel 3×8"), sessions.map { it.workoutName })
        assertTrue(sessions.all { it.demo == null && it.uuid[14] == '7' })
        assertEquals(151, sessions[1].avgSplitS)
        assertEquals(listOf(SamplePoint(1, 120, 118, 22, 143), SamplePoint(2, null, null, null, null)), target.sessions.loadSamples(sessions[1].id))
        assertEquals(listOf("Warming-up"), target.sessions.get(sessions[1].id)!!.record.blocks.map { it.name })

        val again = imported(target.importJson(v1))
        assertTrue(again.added.isEmpty(), "$again")
        assertEquals(sessions.map { it.uuid }, db.sessions().allEntities().map { it.uuid })

        val otherPhone = data(database(), "/c")
        otherPhone.importJson(v1)
        assertEquals(sessions.map { it.uuid }.toSet(), otherPhone.sessions.all().map { it.uuid }.toSet(), "the derived id is stable")
    }

    @Test fun theDistanceOfAVersionOneExportIsShownFromTheWattsNotTheMachine() = runTest {
        val db = database()
        val target = data(db)
        imported(target.importJson(v1))
        val id = db.sessions().allEntities().single { it.workoutName == "Drempel 3×8" }.id
        // the file says 2400 m (the machine's own); its samples hold one second at 120 W, which is 3.499 m
        assertEquals(3, target.sessions.get(id)!!.record.distanceM)
        assertEquals(2400, db.sessions().get(id)!!.distanceM, "what was stored is not rewritten")
        assertTrue(target.exportJson(1, "1.0").contains("\"distanceM\": 3,"), "a new export holds the distance from the watts")
        val again = imported(target.importJson(v1))
        assertTrue(again.skipped.filter { it.kind == ImportKind.SESSION }.all { it.reason == SkipReason.ALREADY_PRESENT }, "${again.skipped}")
    }

    @Test fun aVersionOneExportDoesNotDuplicateSessionsThatTheMigrationGaveAnotherId() = runTest {
        val db = database()
        val target = data(db)
        target.importJson(v1)
        val migrated = db.sessions().allEntities().first()
        db.sessions().delete(migrated.id)
        db.sessions().insertSession(migrated.copy(id = 0, uuid = "01900000-0000-7000-8000-000000000001"))
        val report = imported(target.importJson(v1))
        assertNull(report.added[ImportKind.SESSION])
        assertEquals(2, db.sessions().allEntities().size)
    }

    @Test fun aDamagedOrUnknownFileChangesNothing() = runTest {
        val good = filled().exportJson(1234, "1.0")
        val db = database()
        val target = data(db)
        val damaged = listOf(
            "", "not json", good.take(good.length / 2), good.replace("\"format\": 2", "\"format\": 6"),
            // a missing height is only allowed from format 3 on
            good.replace("\"heightCm\": ${testProfile.heightCm},", "\"heightCm\": null,"),
            good.replace("\"app\": \"ergo-buddy\"", "\"app\": \"other\""), good.replace("\"durationS\": 2700", "\"durationS\": 27x0"),
            good.replace("\"completed\": true", "\"completed\": \"yes\""), good.replace("\"testAdvice\":", "\"somethingElse\":"),
            good.replace("\"powerW\": [100,", "\"powerW\": ["), good.replace("\"avgPowerW\": 180", "\"avgPowerW\": -1"),
            // the last session of the file is wrong: the ones before it must not be stored either
            v1.replace("\"workoutName\": \"Vrij\"", "\"workoutName\": 5"),
        )
        for ((i, file) in damaged.withIndex()) {
            assertTrue(file != good && file != v1, "case $i changes something")
            assertIs<ImportReport.Rejected>(target.importJson(file), "case $i")
        }
        assertNull(target.profile.get())
        assertTrue(db.sessions().allEntities().isEmpty())
        assertTrue(target.favorites.ids().isEmpty())
        assertTrue(!fs.exists("/b".toPath()) || fs.list("/b".toPath()).isEmpty())
    }

    @Test fun aFailureWhileStoringRollsEverythingBack() = runTest {
        val json = filled().exportJson(1234, "1.0")
        var moves = 0
        val failing = object : ForwardingFileSystem(fs) {
            override fun atomicMove(source: Path, target: Path) {
                if (++moves == 2) throw okio.IOException("disk full")
                super.atomicMove(source, target)
            }
        }
        val db = database()
        assertFailsWith<okio.IOException> { AppData(db, failing, "/b".toPath()).importJson(json) }
        assertNull(db.profile().get())
        assertTrue(db.sessions().allEntities().isEmpty())
        assertTrue(fs.list("/b".toPath()).isEmpty(), "${fs.list("/b".toPath())}")
    }

    @Test fun localDataIsKeptAndReported() = runTest {
        val source = filled()
        val json = source.exportJson(1234, "1.0")
        val target = data()
        target.profile.save(testProfile.copy(name = "Nieuw", ftpW = 230))
        target.workouts.addShared(CustomWorkoutEntity("s1", "SHARED", "Nieuwer", null, "Jos", 3, 1, "{}", null, null, 99))
        val report = imported(target.importJson(json))
        assertEquals(230, target.profile.get()?.ftpW)
        assertEquals("Nieuwer", target.workouts.get("s1")?.name)
        assertEquals(setOf(ImportKind.PROFILE, ImportKind.WORKOUT), report.skipped.filter { it.reason == SkipReason.LOCAL_KEPT }.map { it.kind }.toSet())
        val replaced = imported(target.importJson(json, replaceProfile = true))
        assertEquals(1, replaced.replaced[ImportKind.PROFILE])
        assertEquals("Sa\"nne\n", target.profile.get()?.name)
    }

    @Test fun deletionsThatStillHaveToReachTheServerSurviveAReinstall() = runTest {
        val db = database()
        val source = data(db, "/a")
        val uuid = "01900000-0000-7000-8000-000000000009"
        db.sync().putItem(SyncItemEntity("acc-1", SyncKind.SESSION, uuid, SyncState.PENDING_DELETE, mayBeOnServer = true))
        db.sync().putItem(SyncItemEntity("acc-1", SyncKind.SESSION, "sent", SyncState.SENT, mayBeOnServer = true))
        val target = database()
        data(target).importJson(source.exportJson(1, "1.0"))
        assertEquals(listOf(uuid), target.sync().allItems().map { it.entityId })
        assertNull(target.sync().account(), "linking is done again by the user")
    }
}
