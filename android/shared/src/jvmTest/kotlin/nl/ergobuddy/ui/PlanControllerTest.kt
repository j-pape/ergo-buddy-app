package nl.ergobuddy.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanStatus
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.schedule.ScheduleReader
import nl.ergobuddy.core.plan.schedule.ScheduleResult
import nl.ergobuddy.core.plan.schedule.UploadedStart
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.storage.PlanState
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.plan.ActivePlan
import nl.ergobuddy.ui.plan.PlanContent
import nl.ergobuddy.ui.plan.PlanController
import nl.ergobuddy.ui.plan.WizardStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanControllerTest : ViewModelTestBase() {
    private val profile = UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 184, ftpW = 200, createdAt = 1, onboardingDone = true)

    /** Monday 21 December 2026, the fixed clock of [TestHost]. */
    private var now = 1_797_845_400_000L
    private val host = TestHost()
    private val env = AppEnv(nowMs = { now }, utcOffsetMinutes = { 0 }, appVersion = "t")

    private fun model(): PlanController {
        runBlocking { host.data.profile.save(profile) }
        return track(AppViewModel(host.data, env)).plan
    }

    private fun days(n: Int) {
        now += n * 86_400_000L
    }

    private fun PlanController.until(condition: (PlanContent) -> Boolean): PlanContent = runBlocking { withTimeout(10_000) { content.first(condition) } }

    private fun PlanController.plan(condition: (ActivePlan) -> Boolean = { true }): ActivePlan =
        (until { it is PlanContent.Active && condition(it.plan) } as PlanContent.Active).plan

    private fun PlanController.start(fixedDays: List<Int> = emptyList()): ActivePlan {
        startWizard()
        fixedDays.forEach(::toggleDay)
        startPlan {}
        return plan()
    }

    private fun rowed(workout: PlannedWorkout, demo: Boolean = false, completed: Boolean = true) = runBlocking {
        host.data.sessions.save(
            SessionRecord(
                workout.workoutId, "w", now, 1800, null, null, null, null, null, null, 200, false, completed, null, emptyList(), emptyList(),
                RecordingSource(demo, null, null, null),
            ),
        )
    }

    @Test
    fun theWizardWalksThroughItsStepsAndBack() {
        val vm = model()
        vm.startWizard()
        assertEquals(WizardStep.GOAL, vm.wizard.value.step)
        assertFalse(vm.back(), "nothing before the first question")
        vm.chooseGoal(PlanGoal.WEIGHT_HEALTH)
        assertEquals(12, vm.wizard.value.weeks, "the advice of the goal")
        vm.next(); vm.next(); vm.next()
        assertEquals(WizardStep.DAYS, vm.wizard.value.step)
        vm.toggleDay(1); vm.toggleDay(3)
        assertFalse(vm.canContinue(vm.wizard.value), "two of three days")
        vm.next()
        assertEquals(WizardStep.DAYS, vm.wizard.value.step)
        vm.toggleDay(5); vm.toggleDay(6)
        assertEquals(setOf(1, 3, 5), vm.wizard.value.fixedDays, "no more days than sessions a week")
        vm.next(); vm.chooseMinutes(30); vm.next(); vm.chooseLevel(Level.HARDLY); vm.next()
        assertEquals(WizardStep.PREVIEW, vm.wizard.value.step)
        val preview = vm.preview()!!
        assertEquals(12, preview.plan.weeks.size)
        assertEquals(30, preview.plan.request.maxMinutes)
        assertTrue(vm.back())
        assertEquals(WizardStep.LEVEL, vm.wizard.value.step)
        vm.chooseCount(2)
        assertTrue(vm.wizard.value.fixedDays.isEmpty(), "too many days for two sessions are dropped")
    }

    @Test
    fun aRaceNeedsADateAfterTheStart() {
        val vm = model()
        vm.startWizard()
        vm.chooseGoal(PlanGoal.RACE)
        vm.next()
        assertTrue(vm.canContinue(vm.wizard.value))
        vm.chooseRaceDay(vm.wizard.value.startDay)
        assertFalse(vm.canContinue(vm.wizard.value))
        assertNull(vm.wizard.value.request())
    }

    @Test
    fun aStartedPlanIsStoredAndShownOnTheDay() {
        val vm = model()
        assertIs<PlanContent.None>(vm.until { it !is PlanContent.Loading })
        val plan = vm.start(listOf(1, 4, 6))
        val today = assertIs<PlanToday.TrainingDay>(plan.today)
        assertEquals(8, today.weeks)
        assertEquals(200, plan.running.ftpAtStartW)
        assertEquals("ACTIVE", runBlocking { host.data.plans.active()!!.plan.status })
    }

    @Test
    fun rowedWorkoutsCountButDemoAndStoppedOnesDoNot() {
        val vm = model()
        val workout = assertIs<PlanToday.TrainingDay>(vm.start(listOf(1, 4, 6)).today).workout
        rowed(workout, demo = true)
        rowed(workout, completed = false)
        rowed(workout)
        val plan = vm.plan { it.current.done == 1 }
        assertEquals(1, plan.current.done)
        assertTrue(assertIs<PlanToday.RestDay>(plan.today).doneToday)
    }

    @Test
    fun aMissedWeekCanBeContinued() {
        val vm = model()
        vm.start(listOf(1, 4, 6))
        days(7); vm.refresh()
        val missed = vm.plan { it.today is PlanToday.WeekMissed }
        vm.continueWhereLeft()
        val after = vm.plan { it.today !is PlanToday.WeekMissed }
        assertEquals(1, after.current.week.number)
        assertEquals(missed.weeks.first().week.monday + 7, after.current.week.monday)
    }

    @Test
    fun aMissedWeekCanRunOn() {
        val vm = model()
        vm.start(listOf(1, 4, 6))
        days(7); vm.refresh()
        vm.plan { it.today is PlanToday.WeekMissed }
        vm.runOn()
        assertEquals(2, vm.plan { it.today !is PlanToday.WeekMissed }.current.week.number)
    }

    @Test
    fun pausingAndResuming() {
        val vm = model()
        val first = vm.start()
        vm.pause()
        assertIs<PlanToday.Paused>(vm.plan { it.paused }.today)
        days(14); vm.refresh()
        vm.resume()
        val after = vm.plan { !it.paused }
        assertEquals(first.weeks.first().week.monday + 14, after.current.week.monday)
    }

    @Test
    fun changingDaysKeepsTheSamePlan() {
        val vm = model()
        val first = vm.start(listOf(1, 4, 6))
        vm.startChange()
        assertEquals(WizardStep.COUNT, vm.wizard.value.step)
        assertEquals(setOf(1, 4, 6), vm.wizard.value.fixedDays)
        assertFalse(vm.back())
        vm.chooseCount(2); vm.next(); vm.toggleDay(2); vm.toggleDay(5); vm.next(); vm.chooseMinutes(60)
        vm.applyChange {}
        val changed = vm.plan { it.request.perWeek == 2 }
        assertEquals(first.id, changed.id)
        assertEquals(60, changed.request.maxMinutes)
        assertTrue(changed.current.items.all { it.status == PlanStatus.DROPPED || it.workout.weekday in listOf(2, 5) })
    }

    @Test
    fun stoppingAndReplacingAPlan() {
        val vm = model()
        vm.start()
        vm.stop()
        vm.until { it == PlanContent.None }
        val second = vm.start()
        val third = run {
            vm.startWizard(); vm.chooseGoal(PlanGoal.FITTER); vm.startPlan {}
            vm.plan { it.request.goal == PlanGoal.FITTER }
        }
        val stored = runBlocking { host.data.plans.all() }
        assertEquals(3, stored.size)
        assertEquals(listOf(third.id), stored.filter { it.plan.status == PlanState.ACTIVE.name }.map { it.plan.id })
        assertTrue(second.id != third.id)
    }

    @Test
    fun aFinishedPlanIsClosedByTheUser() {
        val vm = model()
        vm.startWizard(); vm.chooseWeeks(4); vm.startPlan {}
        vm.plan()
        days(40); vm.refresh()
        // the last weeks were missed; letting the plan run on finishes it
        vm.plan { it.today is PlanToday.WeekMissed }
        vm.runOn()
        val summary = assertIs<PlanToday.Completed>(vm.plan { it.today is PlanToday.Completed }.today).summary
        assertEquals(4, summary.weeks)
        vm.finish()
        vm.until { it == PlanContent.None }
    }

    @Test
    fun aLongRaceAsksTurnsAndALongDayAndDefaultsToAnHour() = runVmTest {
        host.data.profile.save(profile)
        val plan = track(AppViewModel(host.data, AppEnv(host))).plan
        plan.startWizard()
        plan.chooseGoal(PlanGoal.RACE)
        plan.chooseRaceDay(plan.today() + 142)
        plan.chooseDistance(100_000)
        assertEquals(60, plan.wizard.value.maxMinutes)
        val steps = generateSequence(WizardStep.GOAL) {
            if (plan.wizard.value.step == WizardStep.DAYS) listOf(3, 6, 7).forEach(plan::toggleDay)
            plan.next()
            plan.wizard.value.step.takeIf { step -> step != it }
        }.toList()
        assertEquals(WizardStep.entries, steps)
        assertEquals(7, plan.wizard.value.request()!!.longDay)
    }

    private val schedule = """{"schemaVersion": 1, "source": "uploaded", "name": "Four weeks", "goal": "fitter", "weeks": [
        {"kind": "build", "days": [{"day": 2, "library": "duur-45"}, {"day": 5, "library": "duur-25"}]},
        {"kind": "build", "days": [{"day": 2, "library": "duur-45"}, {"day": 5, "library": "duur-25"}]},
        {"kind": "rest"}, {"kind": "taper", "days": [{"day": 3, "library": "duur-25"}]}]}"""

    @Test
    fun anUploadedScheduleStartsStopsThePlanBeforeItAndCannotBePlannedAgain() {
        val plan = model()
        plan.start(listOf(1, 3, 5))
        val document = (ScheduleReader.read(schedule) as ScheduleResult.Readable).document
        // the answer comes after the plan is stored, so the plan can be seen before it: wait for both
        val answer = CompletableDeferred<UploadedStart>()
        plan.startUploaded(document, "abcdef0123456789") { answer.complete(it) }
        val shown = plan.plan { it.uploaded }
        assertIs<UploadedStart.Started>(runBlocking { withTimeout(10_000) { answer.await() } })
        assertTrue(shown.request.uploaded)
        assertEquals(4, shown.running.plan.weeks.size)
        // the plan before it is stopped, there is one active plan
        assertEquals(listOf(PlanState.STOPPED.name, PlanState.ACTIVE.name), runBlocking { host.data.plans.all() }.map { it.plan.status })
        // Monday 21 December 2026: the week of rest comes as the third week
        assertEquals(emptyList(), shown.running.plan.weeks[2].workouts)
        // moving the race or changing the plan does nothing to it
        plan.moveRace(shown.todayDay + 30)
        plan.applyChange {}
        assertEquals(shown.running, plan.plan { it.uploaded }.running)
    }
}
