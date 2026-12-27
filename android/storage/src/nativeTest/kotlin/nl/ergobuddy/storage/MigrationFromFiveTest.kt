package nl.ergobuddy.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import okio.FileSystem
import okio.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An installed app of the version before the games (database version 5) is replaced by one with version 6, and what the owner has must stay: profile,
 * sessions with their blocks, the linked account and what still waits to be sent. This runs where the app runs (iOS simulator in CI, linuxX64 locally):
 * the database of version 5 is made from the SQL that Room ran for it ([SchemaSql]), filled, and then opened by the app's own `openErgoDatabase`.
 */
class MigrationFromFiveTest {
    private fun tempDir(): Path {
        val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "ergo-migration-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}"
        FileSystem.SYSTEM.createDirectories(dir)
        return dir
    }

    private fun SQLiteConnection.fillVersionFive() {
        for (sql in SchemaSql.STATEMENTS) execSQL(sql)
        execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, hrZoneBounds, " +
                "createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', NULL, '[111,130,148,167]', 5, 1)",
        )
        execSQL("INSERT INTO devices (address, name, kind, lastSeen) VALUES ('AA:01', 'WaterRower', 'FTMS_ROWER', 9)")
        for (i in 1..3) {
            execSQL(
                "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, avgHr, avgSplitS, avgSpm, timeInTargetPct, ftpUsedW, " +
                    "ftpEstimated, completed, ftpCandidateW, samplesPath, uuid, demo, machineKind, machineId, heartRateSource, ftpTest) VALUES ($i, 'duur-45', " +
                    "'Duur 45 min', ${1_798_300_000_000L + i}, 2700, 9000, 122, 120, 151, 21, 80, 200, 0, 1, NULL, 's$i.ebs', '0000000$i-0000-7000-8000-00000000000$i', " +
                    "0, 'FTMS_ROWER', NULL, 'STRAP', 0)",
            )
            execSQL(
                "INSERT INTO session_blocks (sessionId, idx, name, kind, targetText, durationS, inTargetPct, avgPowerW, avgHr) VALUES ($i, 0, 'Warming-up', 'WARMUP', " +
                    "'100-130 W', 600, 70, 115, 110)",
            )
        }
        // a linked account with a session that still waits to be sent
        execSQL(
            "INSERT INTO sync_account (id, installationId, status, accountId, accountName, deviceId, linkedAt, heartRateConsent, cursor, cursorContract, lastSyncAt, " +
                "lastError, failures, notBefore, upgradeBlockedVersion, schedulesConsent, cursorAppVersion, schedulesAsked, schedulesWipe) VALUES (1, 'installation-1', " +
                "'LINKED', 'account-1', 'Sanne', 'device-1', 1, 1, 'cursor-42', 1, 2, NULL, 0, 0, NULL, 0, NULL, 0, 0)",
        )
        execSQL(
            "INSERT INTO sync_items (accountId, kind, entityId, state, mayBeOnServer, attempts, nextAttemptAt, lastError, rejectedByVersion, sentValue) VALUES " +
                "('account-1', 'SESSION', '00000002-0000-7000-8000-000000000002', 'PENDING_UPSERT', 0, 0, 0, NULL, NULL, NULL)",
        )
        execSQL("PRAGMA user_version = ${SchemaSql.VERSION}")
    }

    @Test fun anInstalledAppOfVersionFiveKeepsEverythingAndGainsTheGameColumn() = runTest {
        val dir = tempDir()
        try {
            BundledSQLiteDriver().open((dir / ErgoDatabase.NAME).toString()).also { it.fillVersionFive() }.close()

            val db = openErgoDatabase(dir)
            try {
                val data = AppData(db, FileSystem.SYSTEM, dir)
                // what the owner had
                assertEquals("Sanne", data.profile.get()?.name)
                assertEquals(listOf(111, 130, 148, 167), data.profile.get()?.hrZoneBounds)
                assertEquals(listOf("WaterRower"), db.devices().all().map { it.name })
                val sessions = db.sessions().allEntities()
                assertEquals(3, sessions.size)
                assertTrue(sessions.all { it.workoutId == "duur-45" && it.avgSplitS == 151 && it.distanceM == 9000 })
                for (s in sessions) assertEquals(listOf("Warming-up"), data.sessions.get(s.id)?.record?.blocks?.map { it.name })
                // the new column: empty for what was there before, and every session still reads as a plain session
                assertTrue(sessions.all { it.game == null })
                assertTrue(sessions.all { data.sessions.get(it.id)?.record?.game == null })
                // a linked account stays linked and what still waits to be sent stays in the queue
                val account = db.sync().account()
                assertNotNull(account)
                assertEquals(SyncAccountEntity.LINKED, account.status)
                assertEquals("account-1", account.accountId)
                assertEquals("cursor-42", account.cursor)
                assertEquals(1, db.sync().pendingCount("account-1"))

                // and a game can be stored and read back
                val game = GameRecord("slingshot", 1, "{\"type\":\"slingshot\",\"v\":1}")
                val id = data.sessions.save(
                    SessionRecord(
                        "slingshot", "Slingshot", 1_798_400_000_000L, 480, null, 150, 140, null, 24, null, null, false, true, null,
                        listOf(BlockRecord(0, "Ronde 1", BlockKind.INTERVAL, "", 30, null, null, null)), emptyList(), null, game,
                    ),
                )
                assertEquals(game, data.sessions.get(id)?.record?.game)
            } finally { db.close() }
        } finally { FileSystem.SYSTEM.deleteRecursively(dir) }
    }

    @Test fun theDatabaseOfVersionFiveIsReallyVersionFive() {
        // a guard on the test itself: the schema file it is made from is the one of the version before the games, without the game column
        assertEquals(5, SchemaSql.VERSION)
        assertTrue(SchemaSql.STATEMENTS.none { it.contains("`game`") })
    }
}
