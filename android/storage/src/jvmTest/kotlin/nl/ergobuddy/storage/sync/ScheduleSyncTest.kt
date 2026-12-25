package nl.ergobuddy.storage.sync

import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.schedule.ScheduleReader
import nl.ergobuddy.core.plan.schedule.ScheduleResult
import nl.ergobuddy.core.plan.schedule.ScheduleState
import nl.ergobuddy.core.plan.schedule.UploadedSchedule
import nl.ergobuddy.core.plan.schedule.UploadedStart
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.toRunningPlan
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.storage.toStoredUpload
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Schedules through the sync engine, against an in-memory server that follows the schedule rules of the sync contract. */
class ScheduleSyncTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val server = FakeSyncServer()
    private val tokens = MemoryTokenStore()
    private var now = 1_800_000_000_000
    private var appVersion = "0.5.0"
    private val data by lazy { AppData(db, fs, "/data".toPath(), tokens) }
    private val monday = 20_822L

    private val document = """{"schemaVersion": 1, "source": "uploaded", "name": "Four weeks", "goal": "fitter", "weeks": [
        {"kind": "build", "note": "Easy start", "days": [{"day": 2, "library": "duur-45", "note": "Stay calm"}, {"day": 5, "library": "duur-25"}]},
        {"kind": "rest"},
        {"kind": "build", "days": [{"day": 2, "library": "duur-45"}]}]}"""

    private fun engine(enabled: Boolean = true) =
        SyncEngine(db, data.sessions, server, tokens, DeviceInfo("Pixel 8", "android", appVersion), enabled, clock = { now })

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }

    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private suspend fun link() {
        assertIs<LinkResult.Linked>(engine().link(server.newCode()))
    }

    private suspend fun sync(enabled: Boolean = true) = assertIs<SyncResult.Done>(engine(enabled).sync(force = true))

    private suspend fun consent() = data.account.setSchedulesConsent(true)

    private suspend fun generatedPlan(): Long = data.plans.save(
        PlanProgress().start(PlanRequest(PlanGoal.FITTER, 4, 3, 45, Level.ONCE_OR_TWICE, monday, listOf(1, 3, 5)), 200).toStored(createdAtMs = 5),
    )

    private suspend fun startUploaded(id: String): Long {
        val doc = (ScheduleReader.read(document) as ScheduleResult.Readable).document
        val started = UploadedSchedule.start(doc, monday, id, 200) as UploadedStart.Started
        val stored = started.plan.toStoredUpload(createdAtMs = 6, title = "Four weeks", ownWorkouts = started.ownWorkouts)
        return data.plans.save(stored.copy(plan = stored.plan.copy(remoteId = id, remoteVersion = 1, remoteState = PlanEntity.REMOTE_PENDING)))
    }

    private suspend fun plan(id: Long) = data.plans.get(id)!!.plan

    @Test
    fun nothingOfASchedulePassesBeforeTheOwnerSaidYes() = runTest {
        link()
        val id = generatedPlan()
        sync()
        assertTrue(server.account().schedules.isEmpty())
        assertEquals(PlanEntity.REMOTE_PENDING, plan(id).remoteState)
        consent()
        val done = sync()
        assertEquals(1, done.sent)
        val schedule = server.account().schedules.values.single()
        assertEquals("generated", schedule.source)
        assertEquals(ScheduleState.ACTIVE, schedule.state!!.status)
        val after = plan(id)
        assertEquals(PlanEntity.REMOTE_SENT, after.remoteState)
        assertEquals(1, after.remoteVersion)
        // the document the server holds reads back as this plan
        val read = (ScheduleReader.read(schedule.document) as ScheduleResult.Readable).document
        assertEquals(data.plans.get(id)!!.toRunningPlan()!!.plan.weeks.size, read.weeks.size)
        // nothing changed: nothing is sent again
        assertEquals(0, sync().sent)
    }

    @Test
    fun aScheduleOffTheSiteIsReceivedAndStartedWithItsOwnStateOnly() = runTest {
        link()
        consent()
        server.account().uploadSchedule("0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21", document)
        assertEquals(1, sync().received)
        val received = db.schedules().get("0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21")!!
        assertEquals("Four weeks", received.name)
        assertNull(received.state)
        assertNull(received.ownerDeviceId)
        // started here: only its state goes, never the document
        val id = startUploaded("0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21")
        val before = server.account().schedules.getValue("0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21").document
        // the session itself and the state of the schedule
        assertEquals(1, sync().sent)
        val held = server.account().schedules.getValue("0193f0a2-5555-7b3a-9d42-5a1f0c2e9b21")
        assertEquals(before, held.document)
        assertEquals(1, held.version)
        assertEquals(ScheduleState.ACTIVE, held.state!!.status)
        assertEquals(monday, held.state!!.startEpochDay)
        assertNotNull(held.owner)
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
        // the training notes and the week note of the document are in the plan
        val running = data.plans.get(id)!!.toRunningPlan()!!
        assertEquals("Easy start", running.plan.weeks[0].note)
        assertEquals("Stay calm", running.plan.weeks[0].workouts[0].note)
    }

    @Test
    fun aPauseAndTheEndOfARunAreSentAsState() = runTest {
        link()
        consent()
        server.account().uploadSchedule("s1", document)
        sync()
        val id = startUploaded("s1")
        sync()
        val stored = data.plans.get(id)!!
        val paused = stored.toRunningPlan()!!.let { PlanProgress().pause(it, monday + 3) }
        data.plans.save(paused.toStored(createdAtMs = 6, id = id, previous = stored))
        assertEquals(PlanEntity.REMOTE_PENDING, plan(id).remoteState)
        assertEquals(1, sync().sent)
        assertEquals(monday + 3, server.account().schedules.getValue("s1").state!!.pausedSince)
        data.plans.save(data.plans.get(id)!!.let { it.copy(plan = it.plan.copy(status = "STOPPED")) })
        sync()
        assertEquals(ScheduleState.STOPPED, server.account().schedules.getValue("s1").state!!.status)
    }

    @Test
    fun anotherPhoneTakesItOverAndThisOneTakesItBackOnlyWhenTheUserChooses() = runTest {
        link()
        consent()
        server.account().uploadSchedule("s1", document)
        sync()
        val id = startUploaded("s1")
        sync()
        server.account().otherPhoneRuns("s1", ScheduleState(ScheduleState.ACTIVE, monday, revision = 0))
        // pulled: this phone is no longer the one that runs it, and sends nothing
        sync()
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, plan(id).remoteState)
        val log = server.log.size
        sync()
        assertTrue(server.log.drop(log).none { it == Op.PUT_SCHEDULE })
        // a change made here is not sent either
        val stored = data.plans.get(id)!!
        data.plans.save(PlanProgress().pause(stored.toRunningPlan()!!, monday + 2).toStored(createdAtMs = 6, id = id, previous = stored))
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, plan(id).remoteState)
        // a write that is tried anyway is refused with the owner
        db.plans().setRemote(id, "s1", plan(id).remoteVersion, PlanEntity.REMOTE_PENDING)
        sync()
        assertEquals(PlanEntity.REMOTE_OTHER_PHONE, plan(id).remoteState)
        // the user takes it over here
        db.plans().setRemote(id, "s1", plan(id).remoteVersion, PlanEntity.REMOTE_TAKEOVER)
        assertEquals(1, sync().sent)
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
        assertEquals(monday + 2, server.account().schedules.getValue("s1").state!!.pausedSince)
        assertTrue(server.account().schedules.getValue("s1").owner != "another-phone")
    }

    @Test
    fun aNewerDocumentOnTheServerIsAConflictThatWaitsForTheUser() = runTest {
        link()
        consent()
        val id = generatedPlan()
        sync()
        val remote = plan(id).remoteId!!
        // the server has a newer, different document than the one this phone based its change on, and the phone did not pull it yet
        server.account().schedules.getValue(remote).apply { document = document.replace("\"name\":\"", "\"name\":\"Site "); version = 3 }
        val stored = data.plans.get(id)!!
        data.plans.save(stored.copy(plan = stored.plan.copy(title = "Mine")))
        val saved = data.plans.get(id)!!
        // the plan is changed on the phone: its document is rebuilt and differs from the server's
        db.plans().setRemote(id, remote, 1, PlanEntity.REMOTE_PENDING)
        sync()
        assertEquals(PlanEntity.REMOTE_CONFLICT, plan(id).remoteState)
        assertEquals(3, plan(id).remoteVersion)
        assertEquals(saved.weeks, data.plans.get(id)!!.weeks, "the plan on the phone is not touched")
        // nothing is sent while it waits for the user
        val before = server.log.count { it == Op.PUT_SCHEDULE }
        sync()
        assertEquals(before, server.log.count { it == Op.PUT_SCHEDULE })
    }

    @Test
    fun deletedOnTheSiteTheScheduleStaysAsAPlanOfThisPhoneOnly() = runTest {
        link()
        consent()
        server.account().uploadSchedule("s1", document)
        sync()
        val id = startUploaded("s1")
        sync()
        server.account().deleteScheduleOnSite("s1")
        sync()
        assertNull(db.schedules().get("s1"))
        val after = plan(id)
        assertNull(after.remoteId)
        assertNull(after.remoteState)
        assertEquals("ACTIVE", after.status)
        // and it is never sent again
        val before = server.log.count { it == Op.PUT_SCHEDULE }
        sync()
        assertEquals(before, server.log.count { it == Op.PUT_SCHEDULE })
    }

    @Test
    fun aSwitchedOffServerStopsSchedulesAndKeepsTheRestGoing() = runTest {
        link()
        consent()
        generatedPlan()
        server.account().schedulesOff = true
        assertEquals(0, sync().sent)
        server.account().schedulesOff = false
        assertEquals(1, sync().sent)
    }

    @Test
    fun theLimitOfTheServerKeepsThePlanOnThePhone() = runTest {
        link()
        consent()
        val id = generatedPlan()
        repeat(50) { server.account().uploadSchedule("fill-$it", document) }
        sync()
        assertEquals(PlanEntity.REMOTE_LIMIT, plan(id).remoteState)
        assertTrue(data.account.status().schedulesLimited)
        assertEquals(0, sync().sent)
    }

    @Test
    fun afterAnAppUpdateTheCursorIsDroppedSoSchedulesPulledPastAreSeen() = runTest {
        link()
        consent()
        // an app that does not know schedules pulled past this one
        server.account().uploadSchedule("s1", document)
        assertEquals(0, sync(enabled = false).received.coerceAtMost(0))
        assertNull(db.schedules().get("s1"))
        // the update: the same cursor would skip it
        appVersion = "0.6.0"
        assertEquals(1, sync().received)
        assertNotNull(db.schedules().get("s1"))
        // no update: the cursor holds and nothing is received again
        assertEquals(0, sync().received)
    }

    @Test
    fun withTheSwitchOffTheScheduleChangesAreLeftAlone() = runTest {
        link()
        consent()
        generatedPlan()
        server.account().uploadSchedule("s1", document)
        val done = sync(enabled = false)
        assertEquals(0, done.sent)
        assertNull(db.schedules().get("s1"))
        assertTrue(server.account().schedules.values.none { it.source == "generated" })
    }

    @Test
    fun aTrainingThatIsDoneAndTheMovedWeeksGoToTheAccountSoAnotherPhoneContinuesThere() = runTest {
        link()
        consent()
        server.account().uploadSchedule("s1", document)
        sync()
        val id = startUploaded("s1")
        sync()
        assertEquals(emptyList(), server.account().schedules.getValue("s1").state!!.doneKeys)
        // the first training is rowed on its day (Tuesday of the first week), no change of the plan itself
        val at = (monday + 1) * 86_400_000L + 9 * 3_600_000L
        data.sessions.save(nl.ergobuddy.storage.testRecord("Duur 45 min", at, nl.ergobuddy.storage.realRower).copy(workoutId = "duur-45", completed = true))
        // the session itself and the state of the schedule
        assertEquals(2, sync().sent)
        val held = server.account().schedules.getValue("s1").state!!
        assertEquals(listOf("u1-0"), held.doneKeys)
        assertEquals(3, held.weekMondays!!.size)
        // nothing new: nothing is sent again
        assertEquals(0, sync().sent)
        // a second phone restores from what the account holds
        val doc = (ScheduleReader.read(server.account().schedules.getValue("s1").document) as ScheduleResult.Readable).document
        val other = (UploadedSchedule.restore(doc, held, "s1", 200) as UploadedStart.Started).plan
        assertEquals(setOf("u1-0"), other.doneElsewhere)
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
    }

    @Test
    fun noIsRememberedAndNothingIsSentAfterIt() = runTest {
        link()
        assertTrue(!data.account.status().schedulesAsked)
        generatedPlan()
        // not answered yet: nothing goes
        sync()
        assertEquals(0, server.log.count { it == Op.PUT_SCHEDULE })
        data.account.setSchedulesConsent(false)
        val status = data.account.status()
        assertTrue(status.schedulesAsked && !status.schedulesConsent)
        sync()
        sync()
        assertEquals(0, server.log.count { it == Op.PUT_SCHEDULE || it == Op.DELETE_SCHEDULE })
        // yes later: what waited goes
        data.account.setSchedulesConsent(true)
        assertEquals(1, sync().sent)
    }

    @Test
    fun withdrawingWithDeletingDeletesWhatTheAccountHoldsAndRetriesWhenOffline() = runTest {
        link()
        consent()
        val id = generatedPlan()
        server.account().uploadSchedule("from-the-site", document)
        sync()
        val generatedRemote = plan(id).remoteId!!
        assertTrue(server.account().schedules.containsKey(generatedRemote))
        // no, and delete: the first try meets no connection
        server.fail(Op.DELETE_SCHEDULE, Fault.Answer(null))
        data.account.setSchedulesConsent(false, wipe = true)
        assertNull(plan(id).remoteId, "the plan stays on the phone, no longer linked to the account")
        assertIs<SyncResult.Failed>(engine().sync(force = true))
        assertTrue(server.account().schedules.containsKey(generatedRemote), "not deleted yet")
        assertTrue(db.sync().account()!!.schedulesWipe, "still asked for")
        // the next sync does it, also without consent; what the site made stays
        now += 3_600_000
        sync()
        assertTrue(!server.account().schedules.containsKey(generatedRemote))
        assertTrue(server.account().goneSchedules.contains(generatedRemote))
        assertTrue(server.account().schedules.containsKey("from-the-site"))
        assertTrue(!db.sync().account()!!.schedulesWipe)
        assertNull(db.schedules().get(generatedRemote))
        assertNotNull(db.schedules().get("from-the-site"))
        // and it is not asked again, nor is anything sent again
        val deletes = server.log.count { it == Op.DELETE_SCHEDULE }
        sync()
        assertEquals(deletes, server.log.count { it == Op.DELETE_SCHEDULE })
        assertEquals(1, server.log.count { it == Op.PUT_SCHEDULE })
    }

    @Test
    fun withdrawingWithoutDeletingLeavesWhatTheAccountHolds() = runTest {
        link()
        consent()
        val id = generatedPlan()
        sync()
        val remote = plan(id).remoteId!!
        data.account.setSchedulesConsent(false, wipe = false)
        sync()
        assertTrue(server.account().schedules.containsKey(remote))
        assertEquals(0, server.log.count { it == Op.DELETE_SCHEDULE })
        assertEquals(remote, plan(id).remoteId)
    }

    /** A plan of the planner that waits in a conflict: the account holds version 3 (another document), this phone has pulled version 1 only. */
    private suspend fun conflict(): Pair<Long, String> {
        link()
        consent()
        val id = generatedPlan()
        sync()
        val remote = plan(id).remoteId!!
        server.account().schedules.getValue(remote).apply { document = document.replace("\"name\":\"", "\"name\":\"Site "); version = 3 }
        server.account().publishSchedule(remote)
        db.plans().setRemote(id, remote, 3, PlanEntity.REMOTE_CONFLICT)
        assertEquals(1, db.schedules().get(remote)!!.version, "not pulled yet")
        return id to remote
    }

    @Test
    fun theAccountsVersionIsRememberedAsAChoiceAndAppliedWhenItIsPulled() = runTest {
        val (id, remote) = conflict()
        val puts = server.log.count { it == Op.PUT_SCHEDULE }
        assertEquals(false, data.plans.requestAccountVersion(id, data.schedules), "not here yet")
        assertEquals(PlanEntity.REMOTE_TAKE_ACCOUNT, plan(id).remoteState)
        // one sync, no second tap
        sync()
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
        assertEquals(3, plan(id).remoteVersion)
        assertTrue(db.schedules().get(remote)!!.document.contains("Site "))
        assertEquals(puts, server.log.count { it == Op.PUT_SCHEDULE }, "nothing of this phone is sent over the account's version")
        // and when the version is already here, the tap applies it at once
        server.account().schedules.getValue(remote).apply { version = 4 }
        server.account().publishSchedule(remote)
        sync()
        db.plans().setRemote(id, remote, 4, PlanEntity.REMOTE_CONFLICT)
        assertEquals(true, data.plans.requestAccountVersion(id, data.schedules))
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
    }

    @Test
    fun aFailedSyncGivesTheChoiceUpAndTheUntouchedPlanCanBeChosenAgain() = runTest {
        val (id, remote) = conflict()
        val weeks = data.plans.get(id)!!.weeks
        data.plans.requestAccountVersion(id, data.schedules)
        server.fail(Op.CHANGES, Fault.Answer(null))
        assertIs<SyncResult.Failed>(engine().sync(force = true))
        assertEquals(PlanEntity.REMOTE_CONFLICT, plan(id).remoteState, "the buttons work again")
        assertEquals(weeks, data.plans.get(id)!!.weeks)
        assertEquals(1, db.schedules().get(remote)!!.version)
        // again, online
        data.plans.requestAccountVersion(id, data.schedules)
        sync()
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
        assertEquals(3, plan(id).remoteVersion)
    }

    @Test
    fun keepingMineReplacesAWaitingChoice() = runTest {
        val (id, remote) = conflict()
        data.plans.requestAccountVersion(id, data.schedules)
        assertEquals(PlanEntity.REMOTE_TAKE_ACCOUNT, plan(id).remoteState)
        data.plans.keepMine(id)
        assertEquals(PlanEntity.REMOTE_TAKEOVER, plan(id).remoteState)
        val mineWeeks = data.plans.get(id)!!.weeks
        sync()
        // the plan of this phone is what the account holds now (a newer document than the version that was in conflict)
        assertEquals(PlanEntity.REMOTE_SENT, plan(id).remoteState)
        assertEquals(mineWeeks, data.plans.get(id)!!.weeks)
        assertEquals(4, plan(id).remoteVersion)
        assertTrue(!server.account().schedules.getValue(remote).document.contains("Site "), "the document of this phone replaced it")
    }

    @Test
    fun theAccountMayHoldSchedulesOfThePlannerOnlyAfterJaOrWhatWasSentIsStillThere() = runTest {
        suspend fun onSite() = data.account.status().schedulesOnSite
        link()
        assertEquals(false, onSite(), "not asked yet")
        // Nee: never, also with a plan of the planner on the phone
        data.account.setSchedulesConsent(false)
        generatedPlan()
        sync()
        assertEquals(false, onSite())
        // Ja: on the site, also before anything was sent
        data.account.setSchedulesConsent(true)
        assertEquals(true, onSite())
        sync()
        // off, leaving what is there: still on the site
        data.account.setSchedulesConsent(false, wipe = false)
        assertEquals(true, onSite(), "what was sent is kept")
        // off with deleting, not finished (no connection): still on the site until it is done
        server.fail(Op.DELETE_SCHEDULE, Fault.Answer(null))
        data.account.setSchedulesConsent(false, wipe = true)
        assertEquals(true, onSite())
        assertIs<SyncResult.Failed>(engine().sync(force = true))
        assertEquals(true, onSite(), "the deletion has not finished")
        now += 3_600_000
        sync()
        assertEquals(false, onSite(), "deleted: nothing of the planner is at the account")
    }
}
