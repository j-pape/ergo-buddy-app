package nl.ergobuddy.ui.app

import nl.ergobuddy.ui.game.frame.scoreText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.history.HistoryStats
import nl.ergobuddy.core.history.SessionBrief
import nl.ergobuddy.core.history.WorkoutSuggestion
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.device.deviceChips
import nl.ergobuddy.device.toKnown
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.components.dateLong
import nl.ergobuddy.ui.dashboard.DashboardScreen
import nl.ergobuddy.ui.history.HistoryScreen
import nl.ergobuddy.ui.history.ResultScreen
import nl.ergobuddy.ui.plan.PlanController
import nl.ergobuddy.ui.plan.dashboardPlan
import nl.ergobuddy.ui.plan.planActions
import nl.ergobuddy.core.workout.library.resolveContext
import nl.ergobuddy.ui.workouts.WorkoutDetailScreen
import nl.ergobuddy.ui.workouts.WorkoutsScreen
import nl.ergobuddy.ui.workouts.TestPlanning
import nl.ergobuddy.ui.workouts.workoutView
import nl.ergobuddy.ui.workouts.LibraryExtras
import nl.ergobuddy.ui.workouts.LibrarySource

internal fun List<StoredSession>.briefs() = map { SessionBrief(it.record.startedAtMs, it.record.durationSec, it.record.distanceM, it.record.workoutId, demo = it.record.isDemo) }

@Composable
fun DashboardRoute(vm: AppViewModel, plan: PlanController, profile: UserProfile, landscape: Boolean, plannedTest: String? = null, messageShown: Boolean = false) {
    val sessions by vm.sessions.collectAsState()
    val now = vm.nowMs
    val offset = vm.utcOffsetMinutes(now)
    val briefs = sessions.briefs()
    // "Test plannen" after a fitness message makes the test the next workout
    val id = plannedTest ?: WorkoutSuggestion.suggest(briefs, profile.ftpW != null, now, offset)
    val template = WorkoutLibrary.byId(id) ?: WorkoutLibrary.rustigDuur30
    val view = workoutView(template, profile, vm.currentYear)
    DashboardScreen(
        name = profile.name, nowMs = now, utcOffsetMinutes = offset, suggestion = view, ftpEstimated = view.ctx.ftp.estimated,
        last7 = HistoryStats.last7Days(briefs, now), recent = sessions, landscape = landscape,
        onStart = { vm.startWorkout(template.id) }, onChooseGoal = planActions(vm, plan).chooseGoal, plan = dashboardPlan(vm, plan, profile, plannedTest, messageShown),
        onRemoveTest = if (plannedTest != null) vm.fitness::cancelTest else null, onAllHistory = { vm.open(NavItem.HISTORY) }, onOpenSession = { vm.openSession(it) },
    )
}

@Composable
fun WorkoutsRoute(vm: AppViewModel, host: AppHost, profile: UserProfile, landscape: Boolean, detail: String?) {
    val filter by vm.workoutFilter.collectAsState()
    val duration by vm.durationFilter.collectAsState()
    val source by vm.librarySource.collectAsState()
    val ownWorkouts by vm.ownWorkouts.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val side by vm.workoutsSide.collectAsState()
    val year = vm.currentYear
    val ownViews = remember(ownWorkouts, profile, year) { ownWorkouts.mapNotNull { it.view(profile, year) } }
    val template = detail?.let { WorkoutLibrary.byId(it) }
    val selected = if (detail == null) null else template?.let { workoutView(it, profile, year) } ?: ownViews.firstOrNull { it.template.id == detail } ?: detail?.let { vm.planOwn(it)?.view(profile, year) }
    if (selected != null) {
        val id = selected.template.id
        val connections by host.devices.connections.collectAsState()
        val known by host.data.devices.observeAll().collectAsState(emptyList())
        val chips = deviceChips(connections, known.mapNotNull { it.toKnown() })
        val groupable = remember(profile, year, id) { nl.ergobuddy.core.group.GroupLibrary.offers(profile.resolveContext(year)).any { it.template.id == id } }
        // only the FTP tests can be planned
        val planning = if (nl.ergobuddy.core.profile.FtpTest.isTest(id)) {
            val fitness by vm.fitness.state.collectAsState()
            val planned = fitness.plannedTest == id
            TestPlanning(planned) { if (planned) vm.fitness.cancelTest() else vm.fitness.planOwnTest(id) }
        } else null
        WorkoutDetailScreen(
            selected, chips, landscape, onBack = { vm.open(NavItem.WORKOUTS) }, onStart = { vm.startWorkout(id) },
            // "Start groep" only for what a group can do (the library workouts it offers) and only where groups are built in
            onGroup = if (host.groups != null && groupable) ({ vm.openGroupMake(id, Screen.Tab(NavItem.WORKOUTS, null, id)) }) else null,
            groupLinked = nl.ergobuddy.ui.group.hostLinked(host),
            planning = planning, favorite = id in favorites, onFavorite = { vm.toggleFavorite(id) },
        )
    } else {
        val views = remember(profile, year, ownViews) { ownViews + WorkoutLibrary.all.map { workoutView(it, profile, year) } }
        val readable = ownViews.map { it.template.id }.toSet()
        val extras = LibraryExtras(
            source = source,
            onSource = { chosen ->
                vm.setLibrarySource(chosen)
                // what was just built on the website should be there
                if (chosen != LibrarySource.FAVORITES) host.account?.requestSync()
            },
            showOwn = ownWorkouts.any { !it.shared },
            showShared = ownWorkouts.any { it.shared },
            favorites = favorites,
            onFavorite = vm::toggleFavorite,
            side = side,
            bests = gameBests(vm),
            resume = groupResume(vm, host),
            onSide = vm::setWorkoutsSide,
            onEnterCode = if (host.groups != null) vm::openGroup else null,
            onRace = if (host.raceEnabled) vm::openRace else null,
            onSlingshot = if (host.raceEnabled) vm::openSlingshot else null,
            onBingo = if (host.raceEnabled) vm::openBingo else null,
            newGames = if (host.raceEnabled) nl.ergobuddy.ui.game.frame.SoloGames.playable.map { def ->
                nl.ergobuddy.ui.workouts.NewGameEntry(def, gameBest(vm, def)) { vm.openNewGame(def.id) }
            } else emptyList(),
            unusable = ownWorkouts.filter { it.id !in readable },
        )
        WorkoutsScreen(views, filter, vm::setWorkoutFilter, duration, vm::setDurationFilter, vm::resetWorkoutFilters, landscape, onOpen = vm::openWorkoutDetail, extras = extras)
    }
}

@Composable
fun HistoryRoute(vm: AppViewModel, host: AppHost, profile: UserProfile, landscape: Boolean, detail: String?, header: Boolean = true) {
    val sessions by vm.sessions.collectAsState()
    val now = vm.nowMs
    val offset = vm.utcOffsetMinutes(now)
    val selected = detail?.toLongOrNull()?.let { id -> sessions.firstOrNull { it.id == id } }
    if (selected != null) {
        val samples by produceState(emptyList<SamplePoint>(), selected.id) { value = host.data.sessions.loadSamples(selected.id) }
        val d = civilDateOf(selected.record.startedAtMs, vm.utcOffsetMinutes(selected.record.startedAtMs))
        val offer = selected.record.ftpCandidateW?.takeIf { it != profile.ftpW }
        ResultScreen(
            selected, samples, profile.heartRateZones(vm.currentYear), dateLong(d, withYear = true), offer, profile.ftpW, landscape,
            onBack = { vm.open(NavItem.HISTORY) }, onSaveFtp = vm::saveFtpFromTest, onDelete = { vm.deleteSession(selected.id) },
            sharing = host.imageSharing, utcOffsetMinutes = vm.utcOffsetMinutes(selected.record.startedAtMs),
            extra = { host.groups?.kept?.let { nl.ergobuddy.ui.group.KeepWorkoutCard(it, selected.record.workoutId, onLater = null) } },
        )
    } else {
        val briefs = sessions.briefs()
        val weekly = HistoryStats.weeklyMinutes(briefs, now, offset)
        HistoryScreen(
            sessions, HistoryStats.last7Days(briefs, now), weekly, HistoryStats.last7DaysChangePercent(briefs, now), offset, landscape,
            onOpen = { vm.openSession(it) }, onToWorkouts = { vm.open(NavItem.WORKOUTS) }, header = header, nowMs = now,
        )
    }
}

/** The own best of a game of the frame, as the text of its badge (null = not played yet). */
@Composable
private fun gameBest(vm: AppViewModel, def: nl.ergobuddy.ui.game.frame.SoloGameDef): String? {
    val sessions by vm.sessions.collectAsState()
    return remember(sessions, def) { vm.newGameHistory(def).best?.score }?.let { def.scoreText(it) }
}

/** The own best of each game for the cards on the Games side. */
@Composable
private fun gameBests(vm: AppViewModel): nl.ergobuddy.ui.workouts.GameBests {
    val raceBests by vm.raceBests.collectAsState()
    val slingshot by vm.slingshotHistory.collectAsState()
    val level by vm.bingoLevel.collectAsState()
    val sessionCount by vm.bingoSessions.collectAsState()
    val bingo = remember(level, sessionCount) { vm.bingoHistory(level).best }
    // the 2 km when there is a time on it, else the first other distance that has one
    val raceCourse = listOf("2000", "1000", "500", "6000", "broken-2000").firstOrNull { it in raceBests }?.let(nl.ergobuddy.core.race.RaceCourse::byId)
    val language = nl.ergobuddy.ui.components.LocalLanguage.current
    return nl.ergobuddy.ui.workouts.GameBests(
        raceCourse = raceCourse,
        race = raceCourse?.let { raceBests[it.id] }?.let { nl.ergobuddy.core.race.RaceTime.format(it.scoredMs, language) },
        slingshot = slingshot.best?.let { nl.ergobuddy.ui.slingshot.metresText(it.metres) },
        bingo = bingo?.points?.toString(),
    )
}

/** The card "Terug naar de groep" at the top of the Workouts tab while the app remembers a group that was running. */
@Composable
private fun groupResume(vm: AppViewModel, host: AppHost): nl.ergobuddy.ui.workouts.GroupResume? {
    val groups = host.groups ?: return null
    val state by groups.state.collectAsState()
    val name = nl.ergobuddy.ui.group.groupWorkoutName(state.resume ?: return null, state.resumeLibraryId, state.resumeGame)
    return nl.ergobuddy.ui.workouts.GroupResume(name, { groups.resume(); vm.openGroup() }, groups::forget)
}
