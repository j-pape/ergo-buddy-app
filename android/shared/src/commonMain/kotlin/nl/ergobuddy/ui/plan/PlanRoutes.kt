package nl.ergobuddy.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.mondayOf
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem

/** The actions of the plan screens: the plan itself changes in [plan], navigation goes through [app]. */
fun planActions(app: AppViewModel, plan: PlanController) = PlanActions(
    startWorkout = app::startWorkout,
    openWorkout = app::openWorkoutDetail,
    chooseGoal = { plan.startWizard(); app.openWizard() },
    openPlan = { app.open(NavItem.SCHEMA) },
    pause = plan::pause,
    resume = plan::resume,
    continueWhereLeft = plan::continueWhereLeft,
    runOn = plan::runOn,
    change = { plan.startChange(); app.openChange() },
    stop = plan::stop,
    newPlan = { plan.finish(); plan.startWizard(); app.openWizard() },
    closeFinished = { plan.finish(); app.open(NavItem.DASHBOARD) },
    planTest = { app.fitness.planOwnTest(FtpTest.WORKOUT_ID) },
    removeTest = app.fitness::cancelTest,
    otherPlan = { plan.startWizard(); app.openWizard() },
    moveRace = plan::moveRace,
    startSchedule = { id, monday -> plan.startSchedule(id, plan.today().let { if (monday) mondayOf(it) + 7 else it }) { app.open(NavItem.SCHEMA) } },
    takeOver = plan::takeOverHere,
    keepMine = plan::keepMine,
    takeAccountVersion = plan::takeAccountVersion,
    setRaceStart = plan::setRaceStart,
    now = { app.nowMs },
)

@Composable
fun PlanTabRoute(app: AppViewModel, plan: PlanController, profile: UserProfile, landscape: Boolean) {
    LaunchedEffect(Unit) { plan.refresh() }
    val content by plan.content.collectAsState()
    val fitness by app.fitness.state.collectAsState()
    val offers by plan.offers.collectAsState()
    val account = app.accountState?.collectAsState()
    PlanTab(content, profile, app.currentYear, landscape, planActions(app, plan), fitness.plannedTest, offers, account?.value?.syncProblem)
}

@Composable
fun PlanWizardRoute(app: AppViewModel, plan: PlanController, profile: UserProfile) {
    val state by plan.wizard.collectAsState()
    // the preview is made once per set of answers: it takes a moment for a long plan
    val preview = remember(state, profile) { if (state.step == WizardStep.PREVIEW) plan.preview() else null }
    val content by plan.content.collectAsState()
    val running = (content as? PlanContent.Active)?.plan?.today
    PlanWizardScreen(
        state, plan.canContinue(state), preview, plan.today(), profile, app.currentYear,
        WizardActions(
            goal = plan::chooseGoal, weeks = plan::chooseWeeks, raceDay = plan::chooseRaceDay, distance = plan::chooseDistance, count = plan::chooseCount,
            day = plan::toggleDay, noDays = plan::noFixedDays, minutes = plan::chooseMinutes, level = plan::chooseLevel, start = plan::chooseStart,
            next = plan::next, back = { if (!plan.back()) app.leaveWizard(state.changing) }, startPlan = { plan.startPlan { app.open(NavItem.DASHBOARD) } },
            save = { plan.applyChange { app.open(NavItem.SCHEMA) } },
            inTurns = plan::chooseTurns, onMinutes = plan::chooseOnMinutes, offMinutes = plan::chooseOffMinutes, longDay = plan::chooseLongDay,
            longMinutes = plan::chooseLongMinutes,
        ),
        replaces = running != null && running !is PlanToday.Completed,
    )
}

/** The dashboard's part of the plan, or null when no plan is running. */
class DashboardPlan(val hero: @Composable () -> Unit, val week: @Composable () -> Unit)

@Composable
fun dashboardPlan(
    app: AppViewModel, plan: PlanController, profile: UserProfile,
    /** A planned FTP test (fitness tracking) is offered below the plan's workout. */
    plannedTest: String? = null,
    /** The fitness message covers the screen: no dialog on top of it. */
    messageShown: Boolean = false,
): DashboardPlan? {
    LaunchedEffect(Unit) { plan.refresh() }
    val content by plan.content.collectAsState()
    val active = (content as? PlanContent.Active)?.plan ?: return null
    val actions = planActions(app, plan)
    val missed = active.today as? PlanToday.WeekMissed
    var dismissed by remember(active.id, missed?.week) { mutableStateOf(false) }
    if (missed != null && !dismissed && !messageShown) MissedWeekDialog(active, missed.week, actions) { dismissed = true }
    return DashboardPlan(
        hero = { PlanHero(active, profile, app.currentYear, actions, plannedTest) },
        week = { PlanWeekCard(active, actions) },
    )
}
