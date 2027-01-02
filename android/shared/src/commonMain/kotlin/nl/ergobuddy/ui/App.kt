package nl.ergobuddy.ui

import nl.ergobuddy.ui.components.appInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.device.WorkoutSourceProvider
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.shared.resources.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.stored
import nl.ergobuddy.ui.app.backTarget
import nl.ergobuddy.ui.components.AdaptiveBox
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.ui.account.AccountRoute
import nl.ergobuddy.ui.account.ImportActions
import nl.ergobuddy.ui.account.ImportPage
import nl.ergobuddy.ui.account.ImportViewModel
import nl.ergobuddy.ui.app.IMPORT_DETAIL
import nl.ergobuddy.ui.app.LICENCES_DETAIL
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.LocalAccountLinked
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.DashboardRoute
import nl.ergobuddy.ui.app.HistoryRoute
import nl.ergobuddy.ui.app.WorkoutsRoute
import nl.ergobuddy.ui.plan.PlanTabRoute
import nl.ergobuddy.ui.plan.PlanContent
import nl.ergobuddy.ui.plan.PlanController
import nl.ergobuddy.ui.plan.offersTest
import org.jetbrains.compose.resources.StringResource
import nl.ergobuddy.ui.plan.PlanWizardRoute
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Title
import nl.ergobuddy.ui.onboarding.OnboardingActions
import nl.ergobuddy.ui.onboarding.OnboardingExit
import nl.ergobuddy.ui.onboarding.OnboardingScreen
import nl.ergobuddy.ui.devices.DemoDeviceRow
import nl.ergobuddy.ui.devices.DeviceRows
import nl.ergobuddy.ui.devices.DevicesList
import nl.ergobuddy.ui.devices.rememberDevices
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayControl
import nl.ergobuddy.ui.settings.AboutPage
import nl.ergobuddy.ui.settings.LicencesPage
import nl.ergobuddy.ui.settings.DevicesPage
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.SettingsChips
import nl.ergobuddy.ui.settings.PrivacyPage
import nl.ergobuddy.ui.settings.ProfilePage
import nl.ergobuddy.ui.settings.SettingsList
import nl.ergobuddy.ui.settings.ZonesPage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.WorkoutRoute
import nl.ergobuddy.ui.workout.WorkoutViewModel
import org.jetbrains.compose.resources.stringResource

/** Root composable of the app, hosted by the Android activity or the iOS view controller. */
@Composable
fun App(host: AppHost) {
    ErgoTheme(scale = 1f) {
        val vm: AppViewModel = viewModel { AppViewModel(
                host.data, AppEnv(host), host.devices, host.account?.schedulesEnabled == true, { host.account?.requestSync(forced = true) }, host.account?.state, host.usage,
            ) }
        Surface(modifier = Modifier.fillMaxSize(), color = Palette.bg) {
            AppContent(vm, host)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppContent(vm: AppViewModel, host: AppHost) {
    val account = host.account?.state?.collectAsState()
    val powerDisplay by vm.powerDisplay.collectAsState()
    val chosenLanguage by vm.language.collectAsState()
    val languageChoice by vm.languageChoice.collectAsState()
    androidx.compose.runtime.LaunchedEffect(vm) { vm.refreshLanguage() }
    // nothing is drawn before the language is decided (a moment at the very first start)
    val language = chosenLanguage ?: return Box(Modifier.fillMaxSize().background(Palette.bg))
    // before anything below reads a text: Compose Resources takes the language from the platform's locale
    remember(language) { nl.ergobuddy.language.AppLanguage.use(language) }
    // text and choices that must survive turning the phone live here, above the pages that build portrait and landscape differently
    val held = androidx.compose.runtime.saveable.rememberSaveable(saver = nl.ergobuddy.ui.components.HeldState.Saver) { nl.ergobuddy.ui.components.HeldState() }
    CompositionLocalProvider(
        nl.ergobuddy.ui.app.LocalAppPlatform provides host.platform,
        nl.ergobuddy.ui.components.LocalHeldState provides held,
        // static: a change recomposes the whole app (every text is read again) and keeps all state
        nl.ergobuddy.ui.components.LocalLanguage provides language,
        nl.ergobuddy.ui.components.LocalLanguageControl provides nl.ergobuddy.ui.components.LanguageControl(languageChoice, vm::setLanguage, vm.englishEnabled),
        LocalPowerDisplay provides remember(powerDisplay) { PowerDisplayControl(powerDisplay, vm::setPowerDisplay) },
        LocalAccountAvailable provides (host.account != null),
        LocalAccountLinked provides (account?.value?.status?.state == AccountStatus.State.LINKED),
        nl.ergobuddy.ui.app.LocalSchedulesEnabled provides (host.account?.schedulesEnabled == true),
        nl.ergobuddy.ui.app.LocalSchedulesOnSite provides (account?.value?.status?.schedulesOnSite == true),
    ) { nl.ergobuddy.ui.share.ProvideShareDialog { Content(vm, host) } }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Content(vm: AppViewModel, host: AppHost) {
    val load by vm.profile.collectAsState()
    val screen by vm.screen.collectAsState()
    val onboarding by vm.onboarding.collectAsState()
    val onboardingActive = load !is ProfileLoad.Loaded || (load as? ProfileLoad.Loaded)?.profile?.onboardingDone != true || onboarding.importing
    // the Android back button: back one step in the onboarding, else to the previous screen; nothing from the dashboard (the system leaves the app)
    BackHandler(enabled = onboardingActive && (onboarding.step != OnboardingStep.WELCOME || onboarding.importing)) {
        if (onboarding.importing) vm.onboardingImport(false) else vm.onboardingBack()
    }
    val plan = vm.plan
    AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
        val target = if (onboardingActive) null else backTarget(screen, landscape)
        // in the wizard, back goes one question back first
        BackHandler(enabled = target != null) { if (screen !is Screen.Wizard || !plan.back()) target?.let(vm::navigateTo) }
    }
    when (val p = load) {
        ProfileLoad.Loading -> Box(Modifier.fillMaxSize().background(Palette.bg))
        is ProfileLoad.Loaded -> if (p.profile.onboardingDone && !onboarding.importing) Main(vm, plan, host, p.profile) else OnboardingRoute(vm, host)
        ProfileLoad.None -> OnboardingRoute(vm, host)
    }
}

@Composable
private fun OnboardingRoute(vm: AppViewModel, host: AppHost) {
    val state by vm.onboarding.collectAsState()
    if (state.importing) {
        OnboardingImport(vm, host)
        return
    }
    val actions = OnboardingActions(
        onImport = { vm.onboardingImport(true) },
        onDraft = vm::onboardingDraft, onBack = vm::onboardingBack, onNext = vm::onboardingNext, onUsage = vm::onboardingUsage,
        onFinish = { exit ->
            vm.finishOnboarding { vm.afterOnboarding(exit) }
        },
    )
    val connections by host.devices.connections.collectAsState()
    fun connectedName(strap: Boolean) = connections.values.firstOrNull { (it.kind == nl.ergobuddy.core.ble.BleDeviceKind.HEART_RATE) == strap && it.state is nl.ergobuddy.erg.ErgConnState.Connected }?.name
    OnboardingScreen(state, vm.currentYear, actions, devicesContent = {
        val (ds, da) = rememberDevices(host, onForget = vm::forgetDevice)
        DevicesList(ds, da, forget = false)
    }, connected = nl.ergobuddy.ui.onboarding.ConnectedDevices(connectedName(strap = false), connectedName(strap = true)))
}

/** The import, reached from the first screen: with a profile from the file the introduction is over, without one it starts as before. */
@Composable
private fun OnboardingImport(vm: AppViewModel, host: AppHost) {
    val importer: ImportViewModel = viewModel(key = "onboarding-import") { ImportViewModel(host.data) { host.account?.requestSync() } }
    val state by importer.state.collectAsState()
    val choose = { host.pickImportFile(importer::fileChosen) }
    val back = {
        importer.reset()
        vm.onboardingImport(false)
    }
    AdaptiveBox(Modifier.fillMaxSize().background(Palette.bg)) { landscape ->
        Box(Modifier.fillMaxSize().windowInsetsPadding(appInsets().safeDrawing).padding(horizontal = if (landscape) 36.dp else 20.dp, vertical = if (landscape) 24.dp else 20.dp)) {
            ImportPage(state, ImportActions(choose, importer::setReplaceProfile, importer::confirm, importer::reset), landscape, onBack = back, backLabel = Res.string.back)
        }
    }
}

/** The easy library workout offered right after the onboarding. */
const val FIRST_WORKOUT_ID = "rustig-duur-30"

/**
 * Whether the renewed question about counting shows: only on the home screen, so never during a workout, a game, a group or the pairing, and not on top of another
 * question ([otherQuestion]). The first start is not this screen at all.
 */
internal fun showUsageQuestion(due: Boolean, screen: Screen, otherQuestion: Boolean): Boolean =
    due && !otherQuestion && (screen as? Screen.Tab)?.let { it.item == NavItem.DASHBOARD && it.page == null && it.detail == null } == true

@Composable
private fun Main(vm: AppViewModel, plan: PlanController, host: AppHost, profile: UserProfile) {
    val screen by vm.screen.collectAsState()
    val safety by vm.safety.collectAsState()
    val fitness by vm.fitness.state.collectAsState()
    // "Schema's meesturen?" once after linking (and once for a phone that was linked already), never during a workout or its pairing
    val accountState = host.account?.state?.collectAsState()
    val ask = host.account?.schedulesEnabled == true && screen is Screen.Tab && accountState?.value?.status?.let {
        it.state == nl.ergobuddy.storage.AccountStatus.State.LINKED && !it.schedulesAsked
    } == true
    if (ask) ModalCard({}) { nl.ergobuddy.ui.account.SchedulesQuestion { host.account?.setSchedulesConsent(it) } }
    // the renewed question about counting: calmly on the home screen, never during a workout, game, group or the first start; closing it asks again at the next cold start
    val usage = host.usage
    val usageDue = usage?.questionDue?.collectAsState()
    if (usage != null && showUsageQuestion(usageDue?.value == true, screen, ask || safety != null)) {
        nl.ergobuddy.ui.usage.UsageQuestionDialog(usage::dismissQuestion, usage::setConsent)
    }
    val ftpChoice by vm.ftpChoice.collectAsState()
    if (ftpChoice) ModalCard(vm::cancelFtpChoice, maxWidth = 760.dp) { nl.ergobuddy.ui.components.FtpTestChoice(vm::pickFtpTest, vm::cancelFtpChoice) }
    if (safety != null) ModalCard(vm::cancelSafety) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(stringResource(Res.string.safety_title), size = 20)
            Muted(stringResource(Res.string.safety_text), size = 14)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), vm::cancelSafety, style = ButtonStyle.OUTLINE, height = 40.dp)
                PillButton(stringResource(Res.string.safety_start), vm::confirmSafety, style = ButtonStyle.PRIMARY, height = 40.dp)
            }
        }
    }
    host.groups?.let { groups ->
        val state by groups.state.collectAsState()
        // never away from a running workout: the screen follows once that is over
        val rowing = screen is Screen.Workout || screen is Screen.GroupWorkout || screen is Screen.GroupRace || screen is Screen.GroupSlingshot || screen is Screen.GroupClimb || screen is Screen.GroupDive || screen is Screen.GroupCommand || screen is Screen.GroupBingo || screen is Screen.GroupTug || screen is Screen.GroupKnockout
        LaunchedEffect(state.linkOpened, rowing) {
            if (state.linkOpened && !rowing) {
                groups.linkShown()
                vm.openGroup()
            }
        }
    }
    when (val s = screen) {
        is Screen.Workout -> {
            val resolved = remember(s.run) { vm.workoutOfRun(s.run, s.workoutId) }
            // gone between choosing and starting: back to the library
            if (resolved == null) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else {
            val wvm: WorkoutViewModel = viewModel(key = "workout-${s.run}") {
                val r = resolved
                // the demo workout button always rows on the simulated ergometer; library workouts use a connected or remembered device, else the demo
                val provider = WorkoutSourceProvider(host.devices)
                val forceDemo = s.demo
                WorkoutViewModel(
                    r.workout, host.speaker, sourcesProvider = { scope -> provider.create(scope, forceDemo) },
                    usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
                    sessionInfo = SessionInfo(r.workoutId, r.ftp), zones = profile.heartRateZones(vm.currentYear),
                    runner = vm.runnerFor(s.workoutId) ?: nl.ergobuddy.core.workout.EngineRunner(r.workout, r.workoutId, r.ftp),
                    powerDisplay = vm.powerDisplay, energyStore = host.data.sessions,
                )
            }
            WorkoutRoute(wvm, host, onExit = vm::leaveWorkout, onSaveFtp = vm::saveFtpFromTest, knownFtpW = profile.ftpW)
            }
        }
        is Screen.Pair -> {
            val own by vm.ownWorkouts.collectAsState()
            val r = remember(s.workoutId, own) { vm.resolveWorkout(s.workoutId) }
            if (r == null) LaunchedEffect(s.workoutId) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.pairing.PairingScreen(
                host, nl.ergobuddy.ui.components.contentNames().workoutName(r.workoutId, r.workout.name), (r.workout.totalDurationSec + 30) / 60,
                onBack = { vm.leavePair(s.workoutId) }, onStart = { vm.startPaired(s.workoutId) }, onDemo = { vm.startWithDemo(s.workoutId) }, onForget = vm::forgetDevice,
            )
        }
        is Screen.Tab -> {
            Tabs(vm, plan, host, profile, s)
            // after a workout (or at a start of the app), never during one
            nl.ergobuddy.ui.fitness.FitnessMessage(fitness, onPlanTest = vm.fitness::planTest, onNotNow = vm.fitness::notNow)
            val justPlanned by vm.fitness.justPlanned.collectAsState()
            if (justPlanned) nl.ergobuddy.ui.fitness.TestPlannedNotice(stringResource(testPlannedText(plan)), vm.fitness::noticeShown)
        }
        is Screen.Wizard -> PlanWizardRoute(vm, plan, profile)
        Screen.Race -> if (!host.raceEnabled) LaunchedEffect(Unit) { vm.open(NavItem.WORKOUTS) } else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
            val setup by vm.raceSetup.collectAsState()
            val bests by vm.raceBests.collectAsState()
            // with a group only when the server has the race on; asked only of a linked app, which talks to it already
            val groups = host.groups
            val games = groups?.games?.collectAsState()?.value.orEmpty()
            LaunchedEffect(groups) { groups?.askGames() }
            nl.ergobuddy.ui.components.BarPage {
                nl.ergobuddy.ui.race.RacePage(
                    setup, bests, profile.ftpW, landscape, vm::utcOffsetMinutes, vm::setRaceSetup, onStart = vm::startRace, onBack = { vm.open(NavItem.WORKOUTS) },
                    onGroup = if (groups != null && host.raceEnabled) ({ vm.openGroupMake("race-${setup.course.id}", Screen.Race) }) else null,
                    groupLinked = nl.ergobuddy.ui.group.hostLinked(host),
                    onKnockout = { vm.startNewGame("knockout") },
                    onKnockoutGroup = if (groups != null && host.raceEnabled) ({
                        vm.openGroupMake(if (nl.ergobuddy.ui.knockout.KnockoutChoice.watts) "knockout-watt" else "knockout-ftp", Screen.Race)
                    }) else null,
                )
            }
        }
        Screen.RacePair -> {
            val setup by vm.raceSetup.collectAsState()
            nl.ergobuddy.ui.pairing.PairingScreen(
                host, stringResource(nl.ergobuddy.ui.race.raceNameRes(setup.course)), (setup.course.totalMetres / 4.4 / 60 + 0.5).toInt().coerceAtLeast(1),
                onBack = vm::leavePairRace, onStart = vm::startRacePaired, onDemo = vm::startRaceWithDemo, onForget = vm::forgetDevice,
            )
        }
        is Screen.RaceRun -> if (!host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) } else {
            val rvm: nl.ergobuddy.ui.race.RaceViewModel = viewModel(key = "race-${s.run}") {
                val setup = vm.raceSetup.value
                // the stored games as they are now, or as they were when the game before was stored ("Nog een keer!"): never what is derived from them later
                val stored = s.settled?.list ?: vm.sessions.value
                val bests = nl.ergobuddy.ui.app.raceBestsOf(stored)
                val best = bests[setup.course.id]
                val choice = setup.effectiveChoice(best)
                val target = setup.target(profile.ftpW)
                val (ghost, opponent) = when (choice) {
                    nl.ergobuddy.ui.app.RaceOpponentChoice.BEST -> nl.ergobuddy.ui.app.bestTrackOf(stored, setup.course) to choice.stored(best?.scoredMs)
                    nl.ergobuddy.ui.app.RaceOpponentChoice.TARGET -> target?.let { nl.ergobuddy.core.race.RaceTrack.constantPace(setup.course, it) } to choice.stored(target)
                    nl.ergobuddy.ui.app.RaceOpponentChoice.NONE -> null to choice.stored(null)
                }
                val provider = WorkoutSourceProvider(host.devices)
                nl.ergobuddy.ui.race.RaceViewModel(
                    setup.course, ghost, opponent, bests, host.speaker, sourcesProvider = { scope -> provider.create(scope, s.demo) },
                    usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
                )
            }
            nl.ergobuddy.ui.race.RaceRoute(rvm, host, vm::utcOffsetMinutes, onExit = vm::leaveRace, onAgain = { save -> vm.againRace(s.demo, save) })
        }
        Screen.Bingo -> if (!host.raceEnabled) LaunchedEffect(Unit) { vm.open(NavItem.WORKOUTS) } else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
            val level by vm.bingoLevel.collectAsState()
            val sessionCount by vm.bingoSessions.collectAsState()
            val best = remember(level, sessionCount) { vm.bingoHistory(level).best }
            nl.ergobuddy.ui.components.BarPage {
                nl.ergobuddy.ui.bingo.BingoPage(
                    level, best, landscape, vm::setBingoLevel, onStart = vm::startBingo, onBack = { vm.open(NavItem.WORKOUTS) },
                    onGroup = if (host.groups != null) ({ vm.openGroupMake("bingo-${level.id}", Screen.Bingo) }) else null,
                    groupLinked = nl.ergobuddy.ui.group.hostLinked(host),
                )
            }
        }
        Screen.BingoPair -> nl.ergobuddy.ui.pairing.PairingScreen(
            host, stringResource(Res.string.bingo_title), nl.ergobuddy.core.group.Game.Bingo(vm.bingoLevel.value).minutes, onBack = vm::leavePairBingo, onStart = vm::startBingoPaired, onDemo = vm::startBingoWithDemo, onForget = vm::forgetDevice,
        )
        is Screen.BingoRun -> if (!host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) } else {
            val bvm: nl.ergobuddy.ui.bingo.BingoViewModel = viewModel(key = "bingo-${s.run}") {
                val provider = WorkoutSourceProvider(host.devices)
                nl.ergobuddy.ui.bingo.BingoViewModel(
                    s.level, nl.ergobuddy.ui.app.bingoHistoryOf(s.settled?.list ?: vm.sessions.value, s.level), host.speaker, sourcesProvider = { scope -> provider.create(scope, s.demo) },
                    usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
                    explain = !vm.hasPlayedBingo(),
                )
            }
            nl.ergobuddy.ui.bingo.BingoRoute(bvm, host, onExit = vm::leaveBingo, onAgain = { save -> vm.againBingo(s.demo, s.level, save) })
        }
        Screen.Slingshot -> if (!host.raceEnabled) LaunchedEffect(Unit) { vm.open(NavItem.WORKOUTS) } else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
            val history by vm.slingshotHistory.collectAsState()
            nl.ergobuddy.ui.components.BarPage {
                nl.ergobuddy.ui.slingshot.SlingshotPage(
                    history.best, landscape, onStart = vm::startSlingshot, onBack = { vm.open(NavItem.WORKOUTS) },
                    onGroup = if (host.groups != null) ({ vm.openGroupMake("slingshot", Screen.Slingshot) }) else null,
                    groupLinked = nl.ergobuddy.ui.group.hostLinked(host),
                )
            }
        }
        Screen.SlingshotPair -> nl.ergobuddy.ui.pairing.PairingScreen(
            host, stringResource(Res.string.slingshot_title), nl.ergobuddy.core.group.Game.Slingshot.minutes, onBack = vm::leavePairSlingshot, onStart = vm::startSlingshotPaired, onDemo = vm::startSlingshotWithDemo, onForget = vm::forgetDevice,
        )
        is Screen.SlingshotRun -> if (!host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) } else {
            val svm: nl.ergobuddy.ui.slingshot.SlingshotViewModel = viewModel(key = "slingshot-${s.run}") {
                val provider = WorkoutSourceProvider(host.devices)
                nl.ergobuddy.ui.slingshot.SlingshotViewModel(
                    nl.ergobuddy.ui.app.slingshotHistoryOf(s.settled?.list ?: vm.sessions.value), host.speaker, sourcesProvider = { scope -> provider.create(scope, s.demo) },
                    usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions, zones = profile.heartRateZones(vm.currentYear),
                )
            }
            nl.ergobuddy.ui.slingshot.SlingshotRoute(svm, host, onExit = vm::leaveSlingshot, onAgain = { save -> vm.againSlingshot(s.demo, save) })
        }
        is Screen.NewGame -> {
            val def = nl.ergobuddy.ui.game.frame.SoloGames.byId(s.id)
            val build = def?.build
            if (!host.raceEnabled || def == null || build == null) LaunchedEffect(s.id) { vm.open(NavItem.WORKOUTS) } else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
                val stored by vm.sessions.collectAsState()
                val history = remember(stored) { vm.newGameHistory(def) }
                nl.ergobuddy.ui.components.BarPage {
                    nl.ergobuddy.ui.game.frame.SoloGamePage(
                        def, build, history.best, landscape, onStart = { option -> vm.startNewGame(def.id, option) }, onBack = { vm.open(NavItem.WORKOUTS) },
                        bestFor = { option -> vm.newGameHistory(def, option).best },
                        onGroup = if (host.groups != null) ({ vm.openGroupMake(def.groupChoice, Screen.NewGame(def.id)) }) else null,
                        groupLinked = nl.ergobuddy.ui.group.hostLinked(host),
                    )
                }
            }
        }
        is Screen.NewGamePair -> {
            val def = nl.ergobuddy.ui.game.frame.SoloGames.byId(s.id)
            if (def == null) LaunchedEffect(s.id) { vm.open(NavItem.WORKOUTS) } else nl.ergobuddy.ui.pairing.PairingScreen(
                host, stringResource(def.title), def.minutes, onBack = { vm.leaveNewGame(def.id) }, onStart = { vm.startNewGamePaired(def.id, s.option) },
                onDemo = { vm.startNewGameWithDemo(def.id, s.option) }, onForget = vm::forgetDevice,
            )
        }
        is Screen.NewGameRun -> {
            val def = nl.ergobuddy.ui.game.frame.SoloGames.byId(s.id)
            // the Afvalrace measures its app rowers against this rower's FTP
            val build = if (s.id != "knockout") def?.build else remember(s.run) {
                nl.ergobuddy.ui.knockout.soloKnockoutBuild(nl.ergobuddy.core.game.FtpBasis.of(profile, vm.sessions.value.map { it.record }).watts)
            }
            if (!host.raceEnabled || def == null || build == null) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) } else {
                val gvm: nl.ergobuddy.ui.game.frame.SoloGameViewModel = viewModel(key = "game-${s.id}-${s.run}") {
                    val provider = WorkoutSourceProvider(host.devices)
                    val records = (s.settled?.list ?: vm.sessions.value).map { it.record }
                    nl.ergobuddy.ui.game.frame.SoloGameViewModel(
                        def, build, nl.ergobuddy.core.game.GameHistory.of(records, def.spec, s.option), nl.ergobuddy.core.game.FtpBasis.of(profile, records), host.speaker,
                        sourcesProvider = { scope -> provider.create(scope, s.demo) }, usage = host.usage ?: nl.ergobuddy.usage.UsageRecorder.None, sessionSink = host.account?.syncingSink(host.data.sessions) ?: host.data.sessions,
                        zones = profile.heartRateZones(vm.currentYear), option = s.option,
                    )
                }
                nl.ergobuddy.ui.game.frame.SoloGameRoute(gvm, build, host, onExit = { vm.leaveNewGame(def.id) }, onAgain = { save -> vm.againNewGame(def.id, s.demo, save, s.option) })
            }
        }
        is Screen.GroupWorkout -> {
            val controller = host.groups
            if (controller == null) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupWorkoutRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupRace -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupRaceRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupSlingshot -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupSlingshotRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupClimb -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.climb.GroupClimbRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupDive -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupDiveRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupCommand -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupCommandRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupKnockout -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupKnockoutRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupTug -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupTugRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupBingo -> {
            val controller = host.groups
            if (controller == null || !host.raceEnabled) LaunchedEffect(s.run) { vm.open(NavItem.WORKOUTS) }
            else nl.ergobuddy.ui.group.GroupBingoRoute(vm, host, controller, profile, s.run)
        }
        is Screen.GroupMake -> {
            val controller = host.groups
            if (controller == null) LaunchedEffect(Unit) { vm.navigateTo(s.back) }
            else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
                Box(Modifier.fillMaxSize().padding(nl.ergobuddy.ui.components.appInsets().safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    nl.ergobuddy.ui.group.GroupRoute(vm, host, controller, profile, landscape, nl.ergobuddy.ui.group.GroupEntry.Make(s.choiceId), s.back)
                }
            }
        }
        Screen.Group -> {
            val controller = host.groups
            if (controller == null) LaunchedEffect(Unit) { vm.open(NavItem.WORKOUTS) }
            else AdaptiveBox(Modifier.fillMaxSize()) { landscape ->
                Box(Modifier.fillMaxSize().padding(nl.ergobuddy.ui.components.appInsets().safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    nl.ergobuddy.ui.group.GroupRoute(vm, host, controller, profile, landscape)
                }
            }
        }
    }
}

/** Where the planned test can be found, which depends on the training plan. */
@Composable
private fun testPlannedText(plan: PlanController): StringResource {
    val content by plan.content.collectAsState()
    val active = (content as? PlanContent.Active)?.plan
    return when {
        active == null -> Res.string.fit_notice
        offersTest(active) -> Res.string.fit_notice_plan
        else -> Res.string.fit_notice_later
    }
}

@Composable
private fun Tabs(vm: AppViewModel, plan: PlanController, host: AppHost, profile: UserProfile, tab: Screen.Tab) {
    // the link code kept for a turn of the phone is dropped when the account page is left (another page or tab) or the tabs are left altogether
    // (a workout, the wizard, a wipe); a turn changes neither the tab nor the page, so it keeps the code
    val held = nl.ergobuddy.ui.components.LocalHeldState.current
    androidx.compose.runtime.LaunchedEffect(tab.item, tab.page) {
        if (!(tab.item == NavItem.SETTINGS && tab.page == SettingsPage.ACCOUNT)) held?.values?.remove(nl.ergobuddy.ui.account.ACCOUNT_CODE_KEY)
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { held?.values?.remove(nl.ergobuddy.ui.account.ACCOUNT_CODE_KEY) } }
    // a workout page has its own bar at the bottom with the two start buttons: no menu bar under it
    val onWorkoutPage = tab.item == NavItem.WORKOUTS && tab.detail != null
    NavShell(tab.item, vm::open, showBar = !onWorkoutPage) { landscape ->
        // the start bar of a workout page reaches over the padding of the page to the edges of the screen
        val ins = nl.ergobuddy.ui.components.appInsets().safeDrawing.asPaddingValues()
        val dir = androidx.compose.ui.unit.LayoutDirection.Ltr
        val bleed = when {
            !onWorkoutPage -> nl.ergobuddy.ui.components.BarBleed()
            landscape -> nl.ergobuddy.ui.components.BarBleed(0.dp, 16.dp + ins.calculateRightPadding(dir), 16.dp + ins.calculateBottomPadding())
            else -> nl.ergobuddy.ui.components.BarBleed(16.dp + ins.calculateLeftPadding(dir), 16.dp + ins.calculateRightPadding(dir), 14.dp + ins.calculateBottomPadding())
        }
        androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.components.LocalBarBleed provides bleed) {
        Box(Modifier.fillMaxSize().pagePadding(landscape)) {
            when (tab.item) {
                NavItem.SETTINGS -> if (landscape) {
                    val page = tab.page ?: SettingsPage.PROFILE
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingsChips(page, vm::openSettings)
                        Box(Modifier.weight(1f).fillMaxWidth()) { SettingsRoute(vm, host, profile, true, page, tab.detail) }
                    }
                } else SettingsRoute(vm, host, profile, false, tab.page, tab.detail)
                NavItem.DASHBOARD -> {
                    val fitness by vm.fitness.state.collectAsState()
                    DashboardRoute(vm, plan, profile, landscape, fitness.plannedTest, messageShown = fitness.suggestion != null)
                }
                NavItem.WORKOUTS -> WorkoutsRoute(vm, host, profile, landscape, tab.detail)
                NavItem.HISTORY -> if (tab.detail != null) HistoryRoute(vm, host, profile, landscape, tab.detail) else {
                    val historyTab by vm.fitness.historyTab.collectAsState()
                    val fitness by vm.fitness.state.collectAsState()
                    nl.ergobuddy.ui.fitness.HistoryTabs(
                        historyTab, vm.fitness::selectHistoryTab, landscape,
                        workouts = { HistoryRoute(vm, host, profile, landscape, null, header = !landscape) },
                        fitness = { nl.ergobuddy.ui.fitness.FitnessScreen(fitness, vm.utcOffsetMinutes(vm.nowMs), landscape, vm.fitness::cancelTest) },
                    )
                }
                NavItem.SCHEMA -> PlanTabRoute(vm, plan, profile, landscape)
            }
        }
        }
    }
}

private fun Modifier.pagePadding(landscape: Boolean): Modifier = if (landscape) this else this.padding(horizontal = 16.dp, vertical = 14.dp)

@Composable
private fun SettingsRoute(vm: AppViewModel, host: AppHost, profile: UserProfile, landscape: Boolean, page: SettingsPage?, detail: String? = null) {
    val back = { vm.openSettings(null) }
    when (page) {
        null -> SettingsList(profile.name, vm::openSettings)
        SettingsPage.PROFILE -> ProfilePage(profile, vm.currentYear, landscape, vm::updateProfile, vm::chooseFtpTest, back, vm::utcOffsetMinutes)
        SettingsPage.ZONES -> ZonesPage(profile, vm.currentYear, landscape, vm::updateProfile, back)
        SettingsPage.POWER -> nl.ergobuddy.ui.settings.PowerDisplayPage(landscape, back)
        SettingsPage.LANGUAGE -> nl.ergobuddy.ui.settings.LanguagePage(landscape, back)
        SettingsPage.DEVICES -> {
            val (ds, da) = rememberDevices(host, onForget = vm::forgetDevice)
            DevicesPage(ds, da, landscape, back, onShareLogs = if (host.canShareRawLogs) ({ host.shareRawLogs() }) else null, explorer = host.deviceExplorer)
        }
        SettingsPage.ACCOUNT -> AccountRoute(
            host.account, landscape, vm::utcOffsetMinutes, back,
            onStatement = { host.openUrl(PRIVACY_URL) }, onDeleteAccount = { host.openUrl(ACCOUNT_DELETE_URL) },
        )
        SettingsPage.PRIVACY -> if (detail == IMPORT_DETAIL) {
            val importer: ImportViewModel = viewModel { ImportViewModel(host.data) { host.account?.requestSync() } }
            val state by importer.state.collectAsState()
            val choose = { host.pickImportFile(importer::fileChosen) }
            ImportPage(state, ImportActions(choose, importer::setReplaceProfile, importer::confirm, importer::reset), landscape, onBack = { vm.openSettings(SettingsPage.PRIVACY) })
        } else {
            val ask by vm.wipeAsked.collectAsState()
            val exportFirst by vm.exportFirst.collectAsState()
            val usage = host.usage
            val consent = usage?.consent?.collectAsState()
            PrivacyPage(
                landscape, ask, exportFirst, vm::setExportFirst, { vm.exportData(host) }, { vm.askWipe(true) }, { vm.askWipe(false) }, { vm.wipeAll(exportFirst, host) }, back,
                onImport = vm::openImport, onStatement = { host.openUrl(PRIVACY_URL) },
                counting = consent?.value?.let { it == nl.ergobuddy.usage.UsageConsent.YES },
                onCounting = { on -> usage?.setConsent(if (on) nl.ergobuddy.usage.UsageConsent.YES else nl.ergobuddy.usage.UsageConsent.NO) },
            )
        }
        SettingsPage.SHARE -> nl.ergobuddy.ui.share.ShareAppPage(landscape, host::shareText, back)
        SettingsPage.ABOUT -> if (detail == LICENCES_DETAIL) {
            LicencesPage(landscape, { vm.openSettings(SettingsPage.ABOUT) }, librariesFile = host.librariesFile, loadText = { Res.readBytes(it).decodeToString() })
        } else {
            AboutPage(
                vm.appVersion, landscape, { vm.startWorkout(null) }, { vm.openSettings(SettingsPage.PRIVACY) }, { host.openUrl(SITE_URL) }, back,
                onStatement = { host.openUrl(PRIVACY_URL) }, onLicences = vm::openLicences, onFeedback = { host.openUrl(FEEDBACK_URL) },
            )
        }
    }
}

/** The maker's website, opened in the external browser from Settings > About. */
const val SITE_URL = "https://jospape.nl"

/** Public contact address for feedback; opens the mail app (no permission, nothing is sent by the app itself). */
const val FEEDBACK_URL = "mailto:jospape@hotmail.com?subject=Ergo-Buddy"

/** The privacy statement of the website, opened in the external browser. */
const val PRIVACY_URL = "https://ergo-buddy.nl/privacy"

/** Where the website explains and offers deleting the account. */
const val ACCOUNT_DELETE_URL = "https://ergo-buddy.nl/account-verwijderen"
