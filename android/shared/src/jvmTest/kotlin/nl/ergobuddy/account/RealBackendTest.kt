package nl.ergobuddy.account

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.schedule.ScheduleState
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.sync.ApiResult
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.SyncResult
import nl.ergobuddy.storage.sync.TokenStore
import nl.ergobuddy.storage.toRunningPlan
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.plan.PlanController
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The whole story of schedules against a real backend (the local stack of the website), with two simulated phones. Only runs when `ERGO_E2E_URL` is
 * set (the address of the API, for example `http://api`) together with `ERGO_E2E_CODE_A` (a link code), `ERGO_E2E_SCHEDULE` (the id of an uploaded schedule
 * saved in that account: the example `fixed-days-with-rest-week`) and a folder `ERGO_E2E_DIR` through which the test asks for a second link code
 * (`need-code` appears, a `code` file must answer).
 */
class RealBackendTest {
    private val url = System.getenv("ERGO_E2E_URL")
    private val monday = 20_808L // 21 December 2026

    private class Memory : TokenStore {
        var token: String? = null
        override suspend fun read() = token
        override suspend fun write(token: String) { this.token = token }
        override suspend fun clear() { token = null }
    }

    private inner class Phone(val name: String) {
        val db = inMemoryErgoDatabase()
        val tokens = Memory()
        val data = AppData(db, FakeFileSystem(), "/sessions".toPath(), tokens)
        val http = HttpSyncApi(url, appVersion = "0.5.0")
        /** Runs once just before the next write of a schedule: another phone writes in between. */
        var beforePut: (suspend () -> Unit)? = null
        val api = object : nl.ergobuddy.storage.sync.SyncApi by http {
            override suspend fun putSchedule(token: String, id: String, put: nl.ergobuddy.storage.sync.SchedulePut): ApiResult<nl.ergobuddy.storage.sync.ScheduleSaved> {
                beforePut?.let { hook -> beforePut = null; hook() }
                return http.putSchedule(token, id, put)
            }
        }
        var now = monday * 86_400_000L + 9 * 3_600_000L
        val engine = data.syncEngine(api, DeviceInfo(name, "android", "0.5.0"), { now }, schedulesEnabled = true)
        val plan = PlanController(data, AppEnv(nowMs = { now }, utcOffsetMinutes = { 0 }, appVersion = "0.5.0"), CoroutineScope(SupervisorJob() + Dispatchers.Default), true)

        suspend fun link(code: String) = assertIs<LinkResult.Linked>(engine.link(code))
        suspend fun sync(): SyncResult.Done = assertIs<SyncResult.Done>(engine.sync(force = true))
        suspend fun active() = data.plans.active()!!
        suspend fun remoteState() = active().plan.remoteState
        suspend fun <T : Any> eventually(read: suspend () -> T?): T = withTimeout(15_000) {
            var v = read()
            while (v == null) { delay(50); v = read() }
            v
        }
        suspend fun eventuallyState(state: String) = eventually { if (remoteState() == state) true else null }
    }

    /** A task for the website's side, done by the script that runs the test (`need-site` with the task and the schedule id; `site-done` answers). */
    private fun askSite(task: String, id: String) {
        val dir = File(System.getenv("ERGO_E2E_DIR"))
        File(dir, "site-done").delete()
        File(dir, "need-site").writeText("$task $id")
        repeat(300) { if (File(dir, "site-done").exists()) return; Thread.sleep(100) }
        error("the site did not do $task")
    }

    private fun secondCode(): String {
        val dir = File(System.getenv("ERGO_E2E_DIR")).apply { mkdirs() }
        File(dir, "code").delete()
        File(dir, "need-code").writeText("1")
        repeat(300) { if (File(dir, "code").exists()) return File(dir, "code").readText().trim(); Thread.sleep(100) }
        error("no second link code")
    }

    @Test fun theStoryOfSchedulesWithTwoPhones(): Unit = runBlocking {
        assumeTrue("no real backend given", url != null)
        val a = Phone("Phone A")
        val b = Phone("Phone B")
        val remote = System.getenv("ERGO_E2E_SCHEDULE")

        // 1. phone A links, says yes to schedules and sees the schedule that the site holds
        a.link(System.getenv("ERGO_E2E_CODE_A"))
        a.data.account.setSchedulesConsent(true)
        a.sync()
        val received = assertNotNull(a.data.schedules.get(remote), "the schedule of the site arrived")
        assertEquals("uploaded", received.source)
        assertNull(received.ownerDeviceId)
        assertNull(received.state)

        // 2. it is started; the account learns that it runs on A (state only, the document stays what the site made)
        a.plan.startSchedule(remote, monday)
        a.eventually { a.data.plans.active() }
        a.sync()
        assertEquals(PlanEntity.REMOTE_SENT, a.remoteState())
        a.sync()
        val onA = a.data.schedules.get(remote)!!
        assertEquals(1, onA.version, "writing a state does not change the version of the document")
        assertNotNull(onA.ownerDeviceId)
        assertEquals(a.data.account.status().deviceId, onA.ownerDeviceId)

        // 3. a training is done on A: the account learns which one
        val first = a.active().toRunningPlan()!!.plan.weeks[0].workouts[0]
        a.data.sessions.save(
            SessionRecord(first.workoutId, "Training", a.now + 3_600_000, 2400, 8500, 180, 150, 125, 24, 80, 200, false, true, null, emptyList(), emptyList(), RecordingSource(false, null, null, null)),
        )
        a.sync()
        a.sync()
        val trained = ScheduleState.parse(assertNotNull(a.data.schedules.get(remote)!!.state))!!
        assertEquals(listOf(first.key), trained.doneKeys)
        assertEquals(ScheduleState.ACTIVE, trained.status)

        // 4. a pause on A goes to the account, with the weeks as they stand
        a.plan.pause()
        a.eventually { a.active().toRunningPlan()!!.pausedSince }
        a.sync()
        a.sync()
        val paused = ScheduleState.parse(a.data.schedules.get(remote)!!.state!!)!!
        assertEquals(monday, paused.pausedSince)
        assertNotNull(paused.weekMondays)

        // 5. phone B links to the same account, sees that the schedule runs on another phone and takes it over where A was
        b.link(secondCode())
        b.data.account.setSchedulesConsent(true)
        b.sync()
        val offer = b.eventually { b.plan.offers.value.firstOrNull { it.remoteId == remote } }
        assertTrue(offer.elsewhere, "it runs on another phone")
        b.plan.startSchedule(remote, monday)
        b.eventually { b.data.plans.active() }
        val restored = b.active().toRunningPlan()!!
        assertEquals(monday, restored.pausedSince, "the pause comes along")
        assertTrue(first.key in restored.doneElsewhere, "the training done on A is done on B")
        assertEquals(PlanEntity.REMOTE_TAKEOVER, b.remoteState())
        b.sync()
        assertEquals(PlanEntity.REMOTE_SENT, b.remoteState())

        // 6. A learns that B runs it now and sends nothing until its user takes it back
        a.sync()
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, a.remoteState())
        a.plan.resume()
        a.eventually { if (a.active().toRunningPlan()!!.pausedSince == null) true else null }
        a.sync()
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, a.remoteState())
        a.plan.takeOverHere()
        a.eventuallyState(PlanEntity.REMOTE_TAKEOVER)
        a.sync()
        assertEquals(PlanEntity.REMOTE_SENT, a.remoteState())
        assertNull(ScheduleState.parse(a.data.schedules.get(remote)!!.state!!)!!.pausedSince, "the resume of A is what the account holds now")
        b.sync()
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, b.remoteState())

        // 7. a plan of the planner goes up as a whole; the other phone sees it
        a.data.plans.active()?.let { a.data.plans.save(it.copy(plan = it.plan.copy(status = "STOPPED"))) }
        val generated = PlanProgress().start(PlanRequest(PlanGoal.FITTER, 4, 3, 45, Level.ONCE_OR_TWICE, monday, listOf(1, 3, 5)), 200)
        val generatedId = a.data.plans.save(generated.toStored(1))
        a.sync()
        val generatedRemote = assertNotNull(a.data.plans.get(generatedId)!!.plan.remoteId)
        assertEquals(PlanEntity.REMOTE_SENT, a.data.plans.get(generatedId)!!.plan.remoteState)
        b.sync()
        val onB = assertNotNull(b.data.schedules.get(generatedRemote), "B sees the generated schedule")
        assertEquals("generated", onB.source)
        assertTrue(onB.name.isNotBlank())
        // a real conflict: B writes the document just before A does, with a version that A has not seen
        b.plan.startSchedule(generatedRemote, monday)
        b.eventually { b.data.plans.all().firstOrNull { it.plan.remoteId == generatedRemote } }
        b.sync()
        a.beforePut = {
            val doc = a.data.schedules.get(generatedRemote)!!.document.replace("\"name\":\"", "\"name\":\"B ")
            assertIs<ApiResult.Success<*>>(b.http.putSchedule(b.tokens.token!!, generatedRemote, nl.ergobuddy.storage.sync.SchedulePut(1, doc, null, takeOver = true)))
        }
        val mine = a.data.plans.get(generatedId)!!
        a.data.plans.save(mine.copy(plan = mine.plan.copy(title = "Mine", remoteState = PlanEntity.REMOTE_TAKEOVER)))
        a.sync()
        assertEquals(PlanEntity.REMOTE_CONFLICT, a.data.plans.get(generatedId)!!.plan.remoteState)
        assertEquals(2, a.data.plans.get(generatedId)!!.plan.remoteVersion)
        val untouched = a.data.plans.get(generatedId)!!.weeks
        a.sync()
        assertEquals(PlanEntity.REMOTE_CONFLICT, a.data.plans.get(generatedId)!!.plan.remoteState, "nothing is sent while it waits for the user")
        assertEquals(untouched, a.data.plans.get(generatedId)!!.weeks)
        // "keep mine": the plan takes the schedule over and its document is what the account holds from then on
        a.data.plans.save(a.data.plans.get(generatedId)!!.let { it.copy(plan = it.plan.copy(remoteState = PlanEntity.REMOTE_TAKEOVER)) })
        a.sync()
        assertEquals(PlanEntity.REMOTE_SENT, a.data.plans.get(generatedId)!!.plan.remoteState)
        assertEquals(3, a.data.plans.get(generatedId)!!.plan.remoteVersion)

        // a second conflict, answered with "Versie uit je account": remembered at once, applied when the sync has pulled it, no second tap
        a.beforePut = {
            val doc = a.data.schedules.get(generatedRemote)!!.document.replace("\"name\":\"", "\"name\":\"B2 ")
            assertIs<ApiResult.Success<*>>(b.http.putSchedule(b.tokens.token!!, generatedRemote, nl.ergobuddy.storage.sync.SchedulePut(3, doc, null, takeOver = true)))
        }
        val again = a.data.plans.get(generatedId)!!
        a.data.plans.save(again.copy(plan = again.plan.copy(title = "Mine2", remoteState = PlanEntity.REMOTE_TAKEOVER)))
        a.sync()
        assertEquals(PlanEntity.REMOTE_CONFLICT, a.data.plans.get(generatedId)!!.plan.remoteState)
        assertEquals(4, a.data.plans.get(generatedId)!!.plan.remoteVersion)
        assertEquals(false, a.data.plans.requestAccountVersion(generatedId, a.data.schedules), "the version is not here yet")
        assertEquals(PlanEntity.REMOTE_TAKE_ACCOUNT, a.data.plans.get(generatedId)!!.plan.remoteState)
        a.sync()
        assertEquals(PlanEntity.REMOTE_SENT, a.data.plans.get(generatedId)!!.plan.remoteState)
        assertEquals(4, a.data.plans.get(generatedId)!!.plan.remoteVersion)
        assertTrue(a.data.schedules.get(generatedRemote)!!.document.contains("B2 "), "what the account holds")

        // 8. deleted on the site itself (the website's own action, asked for through the folder): both phones keep their plan, as a plan of their own
        askSite("delete", remote)
        a.sync()
        b.sync()
        assertNull(a.data.schedules.get(remote))
        assertNull(b.data.schedules.get(remote))
        val kept = b.data.plans.all().first { it.plan.source == PlanEntity.UPLOADED }.plan
        assertNull(kept.remoteId)
        assertNull(kept.remoteState)
        // 9. withdrawing with deleting: what the planner sent is deleted at the account, the other phone sees it go; nothing is sent after it
        assertNotNull(a.data.schedules.get(generatedRemote))
        a.data.account.setSchedulesConsent(false, wipe = true)
        a.sync()
        b.sync()
        assertNull(a.data.schedules.get(generatedRemote))
        assertNull(b.data.schedules.get(generatedRemote), "deleted at the account, B sees the tombstone")
        assertTrue(!a.db.sync().account()!!.schedulesWipe)
        val puts = a.data.plans.all().count { it.plan.remoteId != null && it.plan.source == PlanEntity.GENERATED }
        assertEquals(0, puts)
        a.sync()
        assertNull(a.data.schedules.get(generatedRemote), "and it does not come back")

        // and a write of it is answered "gone" and never tried again
        assertIs<ApiResult.Failure>(a.api.putSchedule(a.tokens.token!!, remote, nl.ergobuddy.storage.sync.SchedulePut(1, null, ScheduleState("active"), false))).also { assertEquals(410, it.status) }
    }
}
