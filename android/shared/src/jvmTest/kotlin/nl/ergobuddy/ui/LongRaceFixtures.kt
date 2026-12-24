package nl.ergobuddy.ui

import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.Turns
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.plan.WizardStep

/**
 * A 100 km race in turns, on the fixed clock of the test host (Monday 21 December 2026). The long day is that Monday, so the dashboard shows its two
 * blocks.
 */
internal object LongRaceFixtures {
    const val TODAY = 20_808L
    const val RACE_DAY = TODAY + 142 // Wednesday 12 May 2027

    private fun request(start: Long, race: Long) = PlanRequest(
        PlanGoal.RACE, null, 3, 60, Level.ONCE_OR_TWICE, start, listOf(1, 3, 6), Race(race, 100_000, Turns()), longDay = 1,
    )

    private val progress = PlanProgress(PlanCatalog.forFtp(200))

    /** In the second week; the question about the unrowed first week has been answered. */
    val running: RunningPlan = progress.start(request(TODAY - 7, RACE_DAY), ftpW = 200).copy(missedAnsweredThrough = TODAY - 7)

    /** Race day is today and the start time is filled in. */
    val raceDay: RunningPlan = progress.start(request(TODAY - 133, TODAY), ftpW = 200).copy(raceStartMinute = 6 * 60, missedAnsweredThrough = TODAY - 7)

    /** The first block of today's long day was rowed half an hour ago. */
    fun rowFirstBlock(host: TestHost) = runBlocking {
        val id = running.plan.weeks[1].workouts.first { WorkoutLibrary.longSpellMinutesOf(it.workoutId) != null }.workoutId
        host.data.sessions.save(
            SessionRecord(
                id, WorkoutLibrary.byId(id)!!.name, host.nowMs() - 55 * 60_000L, 25 * 60, 5200, 130, 132, 140, 20, 85, 200, false, true, null,
                emptyList(), emptyList(), RecordingSource(false, null, null, null),
            ),
        )
        Unit
    }

    /** The wizard of a long race, moved on to [step]. */
    fun wizard(vm: AppViewModel, step: WizardStep, goal: PlanGoal = PlanGoal.RACE) {
        vm.plan.startWizard()
        vm.openWizard()
        vm.plan.chooseGoal(goal)
        vm.plan.chooseDistance(100_000)
        vm.plan.chooseRaceDay(RACE_DAY)
        vm.plan.chooseTurns(true)
        repeat(WizardStep.entries.size) {
            val at = vm.plan.wizard.value.step
            if (at == step) return
            if (at == WizardStep.DAYS) listOf(3, 6, 7).forEach(vm.plan::toggleDay)
            vm.plan.next()
        }
    }
}
