package nl.ergobuddy.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.storage.TestAdviceEntity
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.plan.ActivePlan
import nl.ergobuddy.ui.plan.DatePickDialog
import nl.ergobuddy.ui.plan.Manage
import nl.ergobuddy.ui.plan.PlanActions
import nl.ergobuddy.ui.plan.PlanContent
import nl.ergobuddy.ui.plan.StartQuestion
import nl.ergobuddy.ui.plan.StopQuestion
import nl.ergobuddy.ui.plan.WizardStep
import kotlin.test.Test

/**
 * The plan screens on the reference phone (both orientations), to compare with the designs. PNGs go to `ergobuddy.screenshotDir/telefoon`,
 * names starting with `schema-`. The clock is Monday 21 December 2026.
 */
class PlanScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private val monday = 20_808L // 21 December 2026
    private val sanne = UserProfile(
        name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1,
        onboardingDone = true,
    )
    private val progress = PlanProgress(PlanCatalog.forFtp(200))

    private fun request(start: Long, days: List<Int> = listOf(1, 4, 6), goal: PlanGoal = PlanGoal.FASTER_2K, weeks: Int = 8, perWeek: Int = 3) =
        PlanRequest(goal, weeks, perWeek, 45, Level.ONCE_OR_TWICE, start, days)

    private fun rowed(host: TestHost, workout: PlannedWorkout, day: Long) = runBlocking {
        val at = day * 86_400_000L + 9 * 3_600_000L
        host.data.sessions.save(
            SessionRecord(
                workout.workoutId, nl.ergobuddy.core.workout.library.WorkoutLibrary.byId(workout.workoutId)!!.name, at, 2400, 8500, 180, 150, 125, 24, 80, 200, false, true, null, emptyList(), emptyList(),
                RecordingSource(false, null, null, null),
            ),
        )
    }

    /** The workouts of the weeks before [monday] rowed on their days. */
    private fun rowedWeeks(host: TestHost, plan: RunningPlan, upTo: Long = monday, except: Set<String> = emptySet()) {
        for (week in plan.plan.weeks) {
            week.workouts.filter { week.monday + (it.weekday ?: 1) - 1 < upTo && it.key !in except }.forEach { rowed(host, it, week.monday + (it.weekday ?: 1) - 1) }
        }
    }

    private fun shot(name: String, profile: UserProfile = sanne, plan: RunningPlan? = null, arrange: (TestHost, RunningPlan) -> Unit = { _, _ -> }, scroll: Int = 0, setup: (AppViewModel) -> Unit) {
        for (landscape in listOf(true, false)) {
            val host = TestHost()
            runBlocking { host.data.profile.save(profile) }
            if (plan != null) {
                runBlocking { host.data.plans.save(plan.toStored(1)) }
                arrange(host, plan)
            }
            val vm = track(AppViewModel(host.data, AppEnv(host)))
            runBlocking {
                withTimeout(10_000) {
                    vm.profile.first { it !is nl.ergobuddy.ui.app.ProfileLoad.Loading }
                    vm.plan.content.first { if (plan == null) it == PlanContent.None else it is PlanContent.Active }
                    if (plan != null) vm.sessions.first { it.size >= host.data.sessions.all().size }
                }
            }
            setup(vm)
            ReferencePhone.shot(ReferencePhone.dir, "schema-$name", landscape, scroll = scroll) { AppContent(vm, host) }
        }
    }

    private fun wizard(name: String, profile: UserProfile = sanne, steps: (AppViewModel) -> Unit) = shot(name, profile) { vm ->
        vm.plan.startWizard()
        vm.openWizard()
        steps(vm)
    }

    private fun toStep(vm: AppViewModel, goal: PlanGoal, clicks: Int, days: List<Int> = emptyList()) {
        vm.plan.chooseGoal(goal)
        repeat(minOf(clicks, 3)) { vm.plan.next() }
        days.forEach(vm.plan::toggleDay)
        repeat(clicks - minOf(clicks, 3)) { vm.plan.next() }
    }

    @Test fun wizardScreens() {
        wizard("02-doel") {}
        wizard("03-lengte") { toStep(it, PlanGoal.FASTER_2K, 1) }
        wizard("04-wedstrijd") { toStep(it, PlanGoal.RACE, 1) }
        wizard("05-aantal") { toStep(it, PlanGoal.FASTER_2K, 2) }
        wizard("06-dagen") { toStep(it, PlanGoal.FASTER_2K, 3, listOf(1, 4, 6)) }
        wizard("07-tijd") { toStep(it, PlanGoal.FASTER_2K, 4, listOf(1, 4, 6)) }
        wizard("08-niveau") { toStep(it, PlanGoal.FASTER_2K, 5, listOf(1, 4, 6)) }
        wizard("09-overzicht") { toStep(it, PlanGoal.FASTER_2K, 6, listOf(1, 4, 6)) }
        wizard("09-overzicht-wedstrijd-6x") { vm ->
            vm.plan.chooseGoal(PlanGoal.RACE)
            vm.plan.chooseRaceDay(monday + 7 * 30 + 5)
            vm.plan.next(); vm.plan.chooseCount(6)
            repeat(5) { vm.plan.next() }
        }
    }

    @Test fun dashboardStates() {
        // started last Monday, so today is the training day of week 2
        val fixed = progress.start(request(monday - 7), ftpW = 200)
        val dashboard = { vm: AppViewModel -> vm.open(NavItem.DASHBOARD) }
        shot("10-vandaag", plan = fixed, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
        val restDays = progress.start(request(monday - 7, listOf(2, 4, 6)), ftpW = 200)
        shot("11-rustdag", plan = restDays, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
        val flex = progress.start(request(monday - 7, emptyList()), ftpW = 200)
        shot("12-zonder-vaste-dagen", plan = flex, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
        shot("12b-alles-gedaan", plan = flex, arrange = { h, p ->
            rowedWeeks(h, p)
            p.plan.weeks[1].workouts.forEach { rowed(h, it, monday) }
        }, setup = dashboard)
        val later = progress.start(request(monday + 7), ftpW = 200)
        shot("12c-begint-later", plan = later, setup = dashboard)
        shot("12d-gepauzeerd", plan = progress.pause(fixed, monday - 2), arrange = { h, p -> rowedWeeks(h, p, monday - 2) }, setup = dashboard)
        val noFtp = progress.start(request(monday - 7), ftpW = null)
        shot("12e-ftp-geschat", profile = sanne.copy(ftpW = null), plan = noFtp, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
        val race = progress.start(PlanRequest(PlanGoal.RACE, null, 3, 45, Level.ONCE_OR_TWICE, monday - 28, listOf(1, 3, 6), Race(monday, 2000)), 200)
        shot("12f-wedstrijddag", plan = race, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
        // the whole of last week was missed
        val missed = progress.start(request(monday - 14), ftpW = 200)
        shot("16-week-gemist", plan = missed, arrange = { h, p -> rowedWeeks(h, p, monday - 7) }, setup = dashboard)
        val finished = progress.start(request(monday - 28, weeks = 4), ftpW = 190)
        shot("22b-dashboard-afgerond", plan = finished, arrange = { h, p -> rowedWeeks(h, p) }, setup = dashboard)
    }

    @Test fun dialogs() {
        val running = progress.start(request(monday - 7), ftpW = 200)
        val view = progress.weekView(running, running.plan.weeks[1], emptyList(), monday)
        val plan = ActivePlan(1, 1, running, progress.today(running, emptyList(), monday), monday, listOf(view), progress.summary(running, emptyList()))
        val actions = PlanActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(ReferencePhone.dir, "schema-14-beheer", landscape) { Manage(plan, landscape, {}, {}, actions) }
            ReferencePhone.shot(ReferencePhone.dir, "schema-14b-beheer-test-gepland", landscape) { Manage(plan, landscape, {}, {}, actions, "ramp-test") }
            ReferencePhone.shot(ReferencePhone.dir, "schema-15-stoppen", landscape) { StopQuestion({}, {}) }
            ReferencePhone.shot(ReferencePhone.dir, "schema-09b-datum", landscape) {
                DatePickDialog("Wanneer wil je beginnen?", monday + 7, monday..monday + 90, landscape, {}) {}
            }
        }
    }

    /** A running plan together with a planned fitness test, and the history of that rower. */
    @Test fun plannedTestAndHistory() {
        val fixed = progress.start(request(monday - 7), ftpW = 200)
        val planned = { h: TestHost, p: RunningPlan ->
            rowedWeeks(h, p)
            runBlocking { h.data.testAdvice.save(TestAdviceEntity(comparisonSinceMs = null, quietUntilMs = null, testPlanned = true)) }
        }
        val dashboard = { vm: AppViewModel ->
            vm.open(NavItem.DASHBOARD)
            runBlocking { withTimeout(10_000) { vm.fitness.state.first { it.testPlanned } } }
            Unit
        }
        shot("10b-test-gepland", plan = fixed, arrange = planned, setup = dashboard)
        val rest = progress.start(request(monday - 7, listOf(2, 4, 6)), ftpW = 200)
        shot("11b-test-gepland-rustdag", plan = rest, arrange = planned, setup = dashboard)
        shot("30-geschiedenis", plan = fixed, arrange = planned) { it.open(NavItem.HISTORY) }
        shot("31-geschiedenis-conditie", plan = fixed, arrange = planned) { vm ->
            vm.open(NavItem.HISTORY)
            vm.fitness.selectHistoryTab(1)
            runBlocking { withTimeout(10_000) { vm.fitness.state.first { it.loaded } } }
        }
    }

    /** Planning a test by hand: the menu, the page of the test, the notice and the dashboard without a plan. */
    @Test fun planningATest() {
        val fixed = progress.start(request(monday - 7), ftpW = 200)
        val arrange = { h: TestHost, p: RunningPlan -> rowedWeeks(h, p) }
        fun planned(vm: AppViewModel) = runBlocking { withTimeout(10_000) { vm.fitness.state.first { it.testPlanned } } }
        val plan = { vm: AppViewModel, id: String, notice: Boolean ->
            vm.fitness.planOwnTest(id)
            planned(vm)
            if (!notice) vm.fitness.noticeShown()
        }
        for (id in listOf("ramp-test", "ftp-test-20")) {
            shot("40-test-$id", plan = fixed, arrange = arrange, scroll = 30) { vm -> vm.openWorkoutDetail(id) }
            shot("41-test-$id-gepland", plan = fixed, arrange = arrange, scroll = 30) { vm -> plan(vm, id, false); vm.openWorkoutDetail(id) }
        }
        shot("42-test-melding", plan = fixed, arrange = arrange) { vm -> vm.open(NavItem.SCHEMA); plan(vm, "ramp-test", true) }
        shot("43-test-20-dashboard", plan = fixed, arrange = arrange) { vm -> plan(vm, "ftp-test-20", false); vm.open(NavItem.DASHBOARD) }
        shot("44-test-zonder-schema") { vm -> plan(vm, "ftp-test-20", false); vm.open(NavItem.DASHBOARD) }
    }

    /** The long race: the new steps of the wizard, the two blocks of a day and race day. */
    @Test fun longRace() {
        for ((name, step) in listOf(
            "50-afstand" to WizardStep.LENGTH, "51-beurt" to WizardStep.TURNS, "52-dagen" to WizardStep.DAYS, "53-lange-dag" to WizardStep.LONG_DAY,
            "54-overzicht" to WizardStep.PREVIEW,
        )) shot(name) { LongRaceFixtures.wizard(it, step) }
        shot("54b-overzicht-onder", scroll = 40) { LongRaceFixtures.wizard(it, WizardStep.PREVIEW) }
        val running = LongRaceFixtures.running
        val dashboard = { vm: AppViewModel -> vm.open(NavItem.DASHBOARD) }
        val tab = { vm: AppViewModel -> vm.open(NavItem.SCHEMA) }
        shot("55-blok-1", plan = running, setup = dashboard)
        shot("56-blok-2", plan = running, arrange = { h, _ -> LongRaceFixtures.rowFirstBlock(h) }, setup = dashboard)
        shot("57-week", plan = running, arrange = { h, _ -> LongRaceFixtures.rowFirstBlock(h) }, setup = tab)
        shot("58-wedstrijddag", plan = LongRaceFixtures.raceDay, setup = dashboard)
        shot("59-wedstrijddag-schema", plan = LongRaceFixtures.raceDay, setup = tab)
        shot("59b-wedstrijddag-onder", plan = LongRaceFixtures.raceDay, scroll = 40, setup = tab)
        shot("59c-wedstrijddag-midden", plan = LongRaceFixtures.raceDay, scroll = 1, setup = tab)
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(ReferencePhone.dir, "schema-60-lees-eerst", landscape) { StartQuestion(long = true, replaces = true, onCancel = {}, onStart = {}) }
        }
    }

    @Test fun planTab() {
        val schema = { vm: AppViewModel -> vm.open(NavItem.SCHEMA) }
        val fixed = progress.start(request(monday - 9), ftpW = 200)
        shot("13-tab", plan = fixed, arrange = { h, p -> rowedWeeks(h, p, except = setOf(p.plan.weeks[0].workouts.last().key)) }, setup = schema)
        shot("13b-tab-gepauzeerd", plan = progress.pause(fixed, monday), arrange = { h, p -> rowedWeeks(h, p) }, setup = schema)
        val long = progress.start(request(monday - 7, emptyList(), PlanGoal.WEIGHT_HEALTH, 12, 6), ftpW = 200)
        shot("13c-tab-zes-per-week", plan = long, arrange = { h, p -> rowedWeeks(h, p) }, setup = schema)
        shot("13d-geen-schema", setup = schema)
        val finished = progress.start(request(monday - 28, weeks = 4), ftpW = 190)
        shot("22-afgerond", plan = finished, arrange = { h, p -> rowedWeeks(h, p) }, setup = schema)
    }
}
