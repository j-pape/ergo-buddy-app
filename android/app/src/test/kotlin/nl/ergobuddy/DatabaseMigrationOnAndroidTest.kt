package nl.ergobuddy

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.Migrations
import nl.ergobuddy.storage.toRunningPlan
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The migrations on Android's own SQLite (the phone does not use the bundled one of the JVM tests): a filled database of an older version, made from
 * the exported schema, is opened the way the app opens it. Room checks the migrated tables against version 4 while opening.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DatabaseMigrationOnAndroidTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun open(name: String) = Room.databaseBuilder(context, ErgoDatabase::class.java, name).addMigrations(*Migrations.ALL).build()

    private fun SQLiteDatabase.profileAndSession() {
        execSQL(
            "INSERT INTO profile (id, name, birthYear, sex, weightKg, heightCm, maxHr, restHr, ftpW, ftpTestedAt, hrZoneMethod, powerZoneBounds, " +
                "hrZoneBounds, createdAt, onboardingDone) VALUES (1, 'Sanne', 1986, 'VROUW', 78.5, 172, 185, 52, 200, 5, 'KARVONEN', NULL, NULL, 5, 1)",
        )
    }

    @Test
    fun aDatabaseOfVersionOneOpens() = runBlocking {
        val db = open(
            context.oldDatabase(1) {
                profileAndSession()
                execSQL(
                    "INSERT INTO sessions (id, workoutId, workoutName, startedAt, durationS, distanceM, avgPowerW, avgHr, avgSplitS, avgSpm, " +
                        "timeInTargetPct, ftpUsedW, ftpEstimated, completed, ftpCandidateW, samplesPath) VALUES (1, 'duur-45', 'Duur 45 min', 99, " +
                        "2700, 9000, 122, 120, 151, 21, 80, 200, 0, 1, NULL, NULL)",
                )
            },
        )
        try {
            val data = AppData(db, FileSystem.SYSTEM, context.filesDir.toOkioPath())
            assertEquals("Sanne", data.profile.get()?.name)
            assertEquals(172, data.profile.get()?.heightCm)
            assertEquals(listOf("duur-45"), data.sessions.all().map { it.record.workoutId })
            assertEquals(0, data.plans.all().size)
        } finally { db.close() }
    }

    @Test
    fun aDatabaseOfVersionThreeKeepsTheHeightAndAllowsNone() = runBlocking {
        val db = open(context.oldDatabase(3) { profileAndSession() })
        try {
            val data = AppData(db, FileSystem.SYSTEM, context.filesDir.toOkioPath())
            val profile = data.profile.get()!!
            assertEquals(172, profile.heightCm)
            data.profile.save(profile.copy(heightCm = null))
            assertNull(data.profile.get()!!.heightCm)
        } finally { db.close() }
    }

    @Test
    fun aDatabaseOfVersionTwoKeepsItsStoppedPlan() = runBlocking {
        val db = open(
            context.oldDatabase(2) {
                profileAndSession()
                execSQL(
                    "INSERT INTO plans (id, status, createdAt, goal, weeks, perWeek, maxMinutes, level, startEpochDay, fixedDays, raceEpochDay, " +
                        "raceDistanceM, ftpAtStartW, pausedSince, missedAnsweredThrough, revision) VALUES (1, 'STOPPED', 10, 'FASTER_2K', 8, 3, 45, " +
                        "'ONCE_OR_TWICE', 20808, '[1,4,6]', NULL, NULL, 200, NULL, NULL, 0)",
                )
                execSQL("INSERT INTO plan_weeks (planId, number, mondays, kind, skipped) VALUES (1, 1, '[20808]', 'BUILD', 0)")
                execSQL(
                    "INSERT INTO planned_workouts (planId, weekNumber, position, workoutKey, workoutId, weekday, importance, stimulus, load) " +
                        "VALUES (1, 1, 0, 'w1-1', 'duur-45', 1, 'KEY', 'ENDURANCE', 30)",
                )
            },
        )
        try {
            val plan = AppData(db, FileSystem.SYSTEM, context.filesDir.toOkioPath()).plans.all().single()
            assertEquals("STOPPED", plan.plan.status)
            assertNull(plan.plan.longDay)
            assertEquals(172, db.profile().get()?.heightCm)
            assertEquals(listOf("duur-45"), plan.toRunningPlan()!!.plan.weeks.single().workouts.map { it.workoutId })
        } finally { db.close() }
    }
}
