package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.core.plan.schedule.ScheduleReader
import nl.ergobuddy.core.plan.schedule.ScheduleResult
import nl.ergobuddy.core.plan.schedule.ScheduleState
import nl.ergobuddy.core.plan.schedule.UploadedSchedule
import nl.ergobuddy.core.plan.schedule.UploadedStart
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.ScheduleEntity
import nl.ergobuddy.storage.toRunningPlan
import nl.ergobuddy.storage.toStoredUpload
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.plan.PlanContent
import nl.ergobuddy.ui.settings.SettingsChips
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The plan screens with a schedule of the account, in both orientations: week with notes, a week of rest, an own workout opened, the schedules that
 * can be started and the account page. PNGs go to `ergobuddy.screenshotDir/schema-account`. The clock is Monday 21 December 2026.
 */
class UploadedScheduleScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private val monday = 20_808L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "schema-account")
    private val sanne = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1,
        onboardingDone = true,
    )

    private val own = """{"schemaVersion": 1, "id": "drempel-3x8", "name": "Drempel 3 x 8", "description": "Rustig opbouwen naar drempelvermogen.", "category": "interval", "steps": [
        {"type": "block", "kind": "warmup", "name": "Inroeien", "length": {"type": "time", "seconds": 600}, "target": {"type": "powerPctFtp", "min": 55, "max": 70}},
        {"type": "repeat", "times": 3, "steps": [
          {"type": "block", "kind": "interval", "name": "Drempel", "length": {"type": "time", "seconds": 480}, "target": {"type": "powerPctFtp", "min": 90, "max": 98}},
          {"type": "block", "kind": "rest", "name": "Rust", "length": {"type": "time", "seconds": 180}}]},
        {"type": "block", "kind": "cooldown", "name": "Uitroeien", "length": {"type": "time", "seconds": 300}, "target": {"type": "powerPctFtp", "min": 50, "max": 65}}]}"""

    private val schedule = """{"schemaVersion": 1, "source": "uploaded", "name": "Winterblok", "description": "Vier weken opbouwen met een rustweek.", "goal": "fitter",
        "workouts": [$own],
        "weeks": [
          {"kind": "build", "note": "Rustig beginnen: houd de slagfrequentie laag.", "days": [
            {"day": 2, "library": "duur-45", "note": "Praattempo, geen gehijg."},
            {"day": 4, "own": "drempel-3x8", "importance": "key", "note": "Drie blokken, laatste net zo vlot als de eerste."},
            {"day": 6, "library": "duur-25"}]},
          {"kind": "rest", "note": "Rustweek: laat je benen herstellen."},
          {"kind": "build", "days": [{"day": 2, "library": "duur-45"}, {"day": 4, "own": "drempel-3x8"}, {"day": 6, "library": "duur-25"}]},
          {"kind": "taper", "days": [{"day": 3, "library": "duur-25"}]}]}"""

    private fun doc() = (ScheduleReader.read(schedule) as ScheduleResult.Readable).document

    /** Everything of the weeks before [monday] is rowed on its day. */
    private fun rowedBefore(host: TestHost) = runBlocking {
        val running = host.data.plans.active()!!.toRunningPlan()!!
        for (week in running.plan.weeks.filter { it.monday < monday }) for (w in week.workouts) {
            val at = (week.monday + (w.weekday ?: 1) - 1) * 86_400_000L + 9 * 3_600_000L
            host.data.sessions.save(
                SessionRecord(w.workoutId, "Training", at, 2400, 8500, 180, 150, 125, 24, 80, 200, false, true, null, emptyList(), emptyList(), RecordingSource(false, null, null, null)),
            )
        }
    }

    private fun host(startDay: Long, remoteState: String? = PlanEntity.REMOTE_SENT, withPlan: Boolean = true): TestHost {
        val host = TestHost()
        runBlocking {
            host.data.profile.save(sanne)
            if (withPlan) {
                val started = UploadedSchedule.start(doc(), startDay, "abcdef0123456789", 200) as UploadedStart.Started
                val stored = started.plan.toStoredUpload(1, "Winterblok", started.ownWorkouts)
                host.data.plans.save(stored.copy(plan = stored.plan.copy(remoteId = "s1", remoteVersion = 1, remoteState = remoteState)))
            }
        }
        return host
    }

    private fun shot(name: String, host: TestHost, schedules: Boolean = false, scroll: Int = 0, setup: (AppViewModel) -> Unit = {}) {
        for (landscape in listOf(true, false)) {
            val vm = track(AppViewModel(host.data, AppEnv(host), schedulesEnabled = schedules))
            runBlocking { withTimeout(10_000) { vm.profile.first { it !is nl.ergobuddy.ui.app.ProfileLoad.Loading }; vm.plan.content.first { it != PlanContent.Loading } } }
            setup(vm)
            ReferencePhone.shot(dir, name, landscape, scroll = scroll) { AppContent(vm, host) }
            assertTrue(File(dir, "$name${if (landscape) "" else "-staand"}.png").length() > 5_000)
        }
    }

    @Test fun weekWithNotes() = shot("schema-01-week", host(monday)) { it.open(NavItem.SCHEMA) }

    @Test fun weekOfRest() = shot("schema-02-rustweek", host(monday - 7).also { rowedBefore(it) }) { it.open(NavItem.SCHEMA) }

    @Test fun ownWorkoutOpened() {
        val host = host(monday)
        val id = runBlocking { host.data.plans.active()!!.ownWorkouts.single().workoutId }
        shot("schema-03-eigen-workout", host) { it.openWorkoutDetail(id) }
    }

    @Test fun runsOnAnotherPhone() = shot("schema-04-andere-telefoon", host(monday, PlanEntity.REMOTE_OTHER_PHONE), schedules = true) { it.open(NavItem.SCHEMA) }

    @Test fun schedulesOfTheAccount() {
        val host = host(monday, withPlan = false)
        runBlocking {
            val db = host.db
            db.schedules().upsert(ScheduleEntity("s1", "a", 1, "uploaded", "Winterblok", schedule))
            db.schedules().upsert(
                ScheduleEntity("s2", "a", 2, "uploaded", "Wedstrijdschema 2000 m", schedule.replace("Winterblok", "Wedstrijdschema 2000 m"), ScheduleState(ScheduleState.ACTIVE, monday).toJson(), "another-phone"),
            )
        }
        shot("schema-05-schemas-uit-account", host, schedules = true) { it.open(NavItem.SCHEMA) }
        // the page scrolls: the same screen after three steps down
        shot("schema-05b-schemas-uit-account-scroll", host, schedules = true, scroll = 4) { it.open(NavItem.SCHEMA) }
    }

    @Test fun ownWorkoutOfTheScheduleCanBeResolvedForARun() {
        val host = host(monday)
        val vm = track(AppViewModel(host.data, AppEnv(host)))
        runBlocking { withTimeout(10_000) { vm.plan.content.first { it is PlanContent.Active } } }
        val id = runBlocking { host.data.plans.active()!!.ownWorkouts.single().workoutId }
        val active = (vm.plan.content.value as PlanContent.Active).plan
        assertEquals(setOf(id), active.own.keys)
        assertTrue(active.template(id, 200) != null, "the plan screens find the own workout")
        assertEquals(setOf("duur-45", id, "duur-25"), active.current.items.map { it.workout.workoutId }.toSet())

        assertEquals(3, active.current.items.size, active.current.items.map { it.workout.workoutId to it.status }.toString())
        val resolved = vm.resolveWorkout(id)
        assertEquals(id, resolved?.workoutId)
        assertTrue(resolved != null)
    }

    @Test fun accountPageWithTheSwitch() {
        for (landscape in listOf(true, false)) {
            val name = "schema-06-account"
            val actions = AccountActions({}, {}, {}, {}, schedulesEnabled = true)
            val state = AccountUiState(AccountStatus(AccountStatus.State.LINKED, "Sanne", lastSyncAt = 1_797_840_000_000, schedulesConsent = true))
            ReferencePhone.shot(dir, name, landscape) {
                CompositionLocalProvider(nl.ergobuddy.ui.app.LocalAccountAvailable provides true) {
                    NavShell(NavItem.SETTINGS, {}) { l ->
                        if (l) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SettingsChips(SettingsPage.ACCOUNT, {}); AccountPage(state, actions, true, { 60 }, {}) }
                        else Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) { AccountPage(state, actions, false, { 60 }, {}) }
                    }
                }
            }
        }
    }

    /** A dialog on its own on the page, as it shows on the phone. */
    private fun dialogShot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(dir, name, landscape) {
                Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    content()
                }
            }
        }
    }

    @Test fun theQuestionAndTheDialogs() {
        val offer = nl.ergobuddy.ui.plan.ScheduleOffer("s1", "Winterblok", 4, 7, readable = true, generated = false, runningHere = false, elsewhere = false)
        fun card(content: @androidx.compose.runtime.Composable () -> Unit): @androidx.compose.runtime.Composable () -> Unit = {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg), contentAlignment = androidx.compose.ui.Alignment.Center) {
                androidx.compose.foundation.layout.Box(
                    Modifier.widthIn(max = 380.dp).fillMaxWidth().background(androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).padding(22.dp),
                ) { content() }
            }
        }
        dialogShot("schema-07-vraag-meesturen", card { nl.ergobuddy.ui.account.SchedulesQuestion {} })
        dialogShot("schema-08-vraag-uitzetten", card { nl.ergobuddy.ui.account.SchedulesOffQuestion({}, {}, {}) })
        dialogShot("schema-09-start-dialoog", card { nl.ergobuddy.ui.plan.ScheduleStartQuestion(offer, replacing = true, onCancel = {}, onStart = {}) })
    }

    @Test fun theConflictCardAndThePlanMenu() {
        shot("schema-10-conflict", host(monday, PlanEntity.REMOTE_CONFLICT)) { it.open(NavItem.SCHEMA) }
        // the choice for the account's version is waiting for the sync
        shot("schema-12-conflict-wacht", host(monday, PlanEntity.REMOTE_TAKE_ACCOUNT)) { it.open(NavItem.SCHEMA) }
        val host = host(monday)
        val plan = runBlocking { host.data.plans.active()!!.toRunningPlan()!! }
        for (landscape in listOf(true, false)) {
            val vm = track(AppViewModel(host.data, AppEnv(host), schedulesEnabled = true))
            runBlocking { withTimeout(10_000) { vm.plan.content.first { it is PlanContent.Active } } }
            val active = (vm.plan.content.value as PlanContent.Active).plan
            ReferencePhone.shot(dir, "schema-11-planmenu", landscape) {
                Box(Modifier.fillMaxSize().background(nl.ergobuddy.ui.theme.Palette.bg)) {
                    nl.ergobuddy.ui.plan.Manage(active, landscape, {}, {}, nl.ergobuddy.ui.plan.PlanActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}), null, onOffers = {})
                }
            }
            assertEquals(plan.plan.weeks.size, active.running.plan.weeks.size)
        }
    }
}
