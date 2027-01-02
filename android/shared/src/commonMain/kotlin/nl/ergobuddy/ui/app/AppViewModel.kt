package nl.ergobuddy.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.LanguageChoice
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.core.race.RaceBest
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceRecordItem
import nl.ergobuddy.core.race.RaceRecords
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.session.isDemo
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.ergobuddy.AppHost
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.profile.FtpEstimator
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.ramp.RampTestRunner
import nl.ergobuddy.core.ramp.StoredStep
import nl.ergobuddy.device.DeviceManager
import nl.ergobuddy.device.NoDeviceManager
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.core.workout.library.resolveContext
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.workouts.LibrarySource
import nl.ergobuddy.ui.workouts.OwnWorkout
import nl.ergobuddy.ui.workouts.toOwnWorkout
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.plan.PlanContent
import nl.ergobuddy.ui.plan.PlanController

/** The five items of the menu; Samen roeien and Race are cards under Workouts, not menu items. */
enum class NavItem { DASHBOARD, WORKOUTS, SCHEMA, HISTORY, SETTINGS }

/** The two sides of the Workouts tab. */
enum class WorkoutsSide { WORKOUTS, GAMES }

enum class SettingsPage { PROFILE, ZONES, POWER, LANGUAGE, DEVICES, ACCOUNT, PRIVACY, SHARE, ABOUT }

/** The detail page "Gegevens importeren" under [SettingsPage.PRIVACY]. */
const val IMPORT_DETAIL = "import"

/** The detail page "Licenties" under [SettingsPage.ABOUT]. */
const val LICENCES_DETAIL = "licences"

/** [COUNTING] is the question for the anonymous usage counts: only in a build that can send them. */
enum class OnboardingStep { WELCOME, ABOUT, HEART, POWER, DEVICES, COUNTING, DONE }

/** Where the user is in the main part of the app. */
sealed interface Screen {
    /** A tab of the shell; [page] is only used on [NavItem.SETTINGS] (null = the settings list, shown on portrait only). */
    data class Tab(val item: NavItem, val page: SettingsPage? = null, val detail: String? = null) : Screen

    /** Making or joining a group workout and its lobby; only where group workouts are built in. */
    data object Group : Screen

    /**
     * Making a group for one workout or game that was chosen on its own page ("Start groep"): the group page in make mode, the lobby after it.
     * [choiceId] is a group choice id (a library workout id, `race-<course>`, `slingshot`, `bingo-<level>`); [back] is where the user came from.
     */
    data class GroupMake(val choiceId: String, val back: Screen) : Screen

    /** A group workout being rowed: the workout screen on the group's clock. [run] makes every start a fresh view model. */
    data class GroupWorkout(val run: Int) : Screen

    /** A race of a group, from its countdown to the standing. */
    data class GroupRace(val run: Int) : Screen

    /** Bergop of a group, from its countdown to the standing. A new [run] is a new game (the starter played once more). */
    data class GroupClimb(val run: Int) : Screen

    /** Slingshot of a group, from its countdown to the standing. */
    data class GroupSlingshot(val run: Int) : Screen
    data class GroupBingo(val run: Int) : Screen
    data class GroupTug(val run: Int) : Screen
    data class GroupKnockout(val run: Int) : Screen

    /** A live game of a group on the shared frame: Schatduiken and Commando (Touwtrekken, Bergop and the Afvalrace have their own). */
    data class GroupDive(val run: Int) : Screen
    data class GroupCommand(val run: Int) : Screen

    /** The Race game: choose a distance and an opponent. Only where the game is built in. */
    data object Race : Screen

    /** The pairing screen before a race that starts without a connected rower. */
    data object RacePair : Screen

    /** A race being rowed, from the countdown to the result. [run] makes every start a fresh view model; [demo] forces the simulated rower. */
    data class RaceRun(val run: Int, val demo: Boolean, val settled: SettledSessions? = null) : Screen

    /** The Bingo game: its start page, with the level. */
    data object Bingo : Screen

    data object BingoPair : Screen

    data class BingoRun(val run: Int, val demo: Boolean, val level: nl.ergobuddy.core.group.BingoLevel, val settled: SettledSessions? = null) : Screen

    /** The Slingshot game: its start page. Only where the games are built in. */
    data object Slingshot : Screen

    /** The pairing screen before a game of Slingshot that starts without a connected rower. */
    data object SlingshotPair : Screen

    /** A game of Slingshot being rowed, from the countdown to the result. [run] makes every start a fresh view model; [demo] forces the simulated rower. */
    data class SlingshotRun(val run: Int, val demo: Boolean, val settled: SettledSessions? = null) : Screen

    /** A game of the shared frame (Bergop, Schatduiken, Touwtrekken, Commando): its start page. [id] is the id of its `SoloGameDef`. */
    data class NewGame(val id: String) : Screen

    /** The pairing screen before such a game that starts without a connected rower. */
    data class NewGamePair(val id: String, val option: String? = null) : Screen

    /** Such a game being rowed, from the countdown to the result. */
    data class NewGameRun(val id: String, val run: Int, val demo: Boolean, val settled: SettledSessions? = null, val option: String? = null) : Screen

    /** The training plan wizard, also used to change a plan; its answers and steps live in the plan view model. */
    data class Wizard(val changing: Boolean = false) : Screen

    /**
     * The pairing screen before a workout that starts without a connected rower: search and connect, or continue with the demo.
     * [workoutId] is a library id (the fixed demo workout always rows on the demo ergometer and never comes here).
     */
    data class Pair(val workoutId: String) : Screen

    /**
     * A running workout. [run] makes every start a fresh view model; [workoutId] is a library id, or null for the fixed demo workout;
     * [demo] forces the simulated ergometer (the demo workout, or "Doorgaan met demo" on the pairing screen).
     */
    data class Workout(val run: Int, val workoutId: String?, val demo: Boolean = workoutId == null) : Screen
}

sealed interface ProfileLoad {
    data object Loading : ProfileLoad
    data object None : ProfileLoad
    data class Loaded(val profile: UserProfile) : ProfileLoad
}

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME, val draft: ProfileDraft = ProfileDraft(), val showErrors: Boolean = false,
    /** The import is open instead of the introduction; it stays until closed, also when the file has brought a profile by then. */
    val importing: Boolean = false,
    /** The answer to the question about counting, kept here until the first start is finished: whoever leaves halfway has nothing switched on. */
    val usage: nl.ergobuddy.usage.UsageConsent = nl.ergobuddy.usage.UsageConsent.NOT_ASKED,
)

/** The environment the view model needs from the host (so tests can pass a fixed clock). */
class AppEnv(
    val nowMs: () -> Long, val utcOffsetMinutes: (Long) -> Int, val appVersion: String,
    val phoneLanguage: () -> String? = { nl.ergobuddy.language.phoneLanguageTag() },
    val englishEnabled: Boolean = true,
) {
    constructor(host: AppHost) : this(host::nowMs, host::utcOffsetMinutes, host.appVersion, { host.phoneLanguageTag }, host.englishEnabled)
}

/**
 * State and actions of the app shell: navigation, onboarding and the profile. Survives rotation (it is a ViewModel); the profile itself lives in Room.
 */
class AppViewModel(
    private val data: AppData,
    private val env: AppEnv,
    val devices: DeviceManager = NoDeviceManager(),
    /** Schedules of the account are shown and can be started. */
    schedulesEnabled: Boolean = false,
    requestSync: () -> Unit = {},
    /** What the account page shows, for the plan card that waits for a sync (null: no account in this build). */
    val accountState: kotlinx.coroutines.flow.StateFlow<nl.ergobuddy.account.AccountUiState>? = null,
    /** The anonymous usage counts; null where the build cannot send them (then the first start has no question about it). */
    private val usage: nl.ergobuddy.usage.UsageTracker? = null,
) : ViewModel() {
    val profile: StateFlow<ProfileLoad> = data.profile.observe()
        .map { if (it == null) ProfileLoad.None else ProfileLoad.Loaded(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ProfileLoad.Loading)

    init {
        // leftovers of a save that was interrupted (see SessionRepository.removeOrphans for what is, and what is never, deleted)
        viewModelScope.launch { runCatching { data.sessions.removeOrphans(nowMs = env.nowMs()) } }
        // the energy of sessions that have none yet (from before, or imported): in small steps in the background, and again at the next start if this one is cut short
        viewModelScope.launch { try { data.sessions.backfillEnergy() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } }
    }

    /** All stored sessions, newest first (without samples). */
    val sessions: StateFlow<List<StoredSession>> = data.sessions.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The training plan and its wizard. */
    val plan = PlanController(data, env, viewModelScope, schedulesEnabled, requestSync)

    private val _filter = MutableStateFlow<WorkoutCategory?>(null)
    /** The category filter of the workout library (null = all). */
    val workoutFilter: StateFlow<WorkoutCategory?> = _filter.asStateFlow()

    private val _screen = MutableStateFlow<Screen>(Screen.Tab(NavItem.DASHBOARD))
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _onboarding = MutableStateFlow(OnboardingState())
    val onboarding: StateFlow<OnboardingState> = _onboarding.asStateFlow()

    private val _wipeAsked = MutableStateFlow(false)
    /** The confirmation dialog of "Alle gegevens wissen" (17b) is open. */
    val wipeAsked: StateFlow<Boolean> = _wipeAsked.asStateFlow()

    private val _powerDisplay = MutableStateFlow(PowerDisplay.parse(runCatching { data.powerDisplayMarker() }.getOrNull()))
    /** How this device shows power targets (watts or split): display only, remembered on the device, one setting for every screen. */
    val powerDisplay: StateFlow<PowerDisplay> = _powerDisplay.asStateFlow()

    fun setPowerDisplay(display: PowerDisplay) {
        _powerDisplay.value = display
        viewModelScope.launch { runCatching { data.setPowerDisplayMarker(display.name) } }
    }

    /** False in a build without English: always Dutch, nothing chosen and nothing stored, so the first start of a build with it still decides. */
    val englishEnabled: Boolean = env.englishEnabled

    private val _languageChoice = MutableStateFlow(if (englishEnabled) LanguageChoice.parse(runCatching { data.languageMarker() }.getOrNull()) else null)
    /** What is chosen under Settings, Language; null for the moment of the very first start, and in a build without English. */
    val languageChoice: StateFlow<LanguageChoice?> = _languageChoice.asStateFlow()

    private val _language = MutableStateFlow(if (englishEnabled) _languageChoice.value?.let(::useLanguage) else Language.DUTCH.also(AppLanguage::use))
    /** The language the app runs in; null while that is not decided yet (the very first start, for a moment). */
    val language: StateFlow<Language?> = _language.asStateFlow()

    init {
        // the first start of a version with languages: who already has a profile stays Dutch, a new install follows the phone
        if (englishEnabled && _languageChoice.value == null) viewModelScope.launch {
            val hasProfile = profile.first { it != ProfileLoad.Loading } is ProfileLoad.Loaded
            if (_languageChoice.value == null) setLanguage(LanguageChoice.atFirstStart(hasProfile))
        }
    }

    private fun useLanguage(choice: LanguageChoice): Language = choice.language(env.phoneLanguage()).also(AppLanguage::use)

    /** Takes effect at once: every screen follows [language]. Only offered under Settings, so never during a workout. */
    fun setLanguage(choice: LanguageChoice) {
        if (!englishEnabled) return
        // stored first: whoever sees the new language can count on the file being written and closed (a wipe deletes it from another thread)
        runCatching { data.setLanguageMarker(choice.name) }
        // the language before the choice: whoever sees the new choice also sees its language
        _language.value = useLanguage(choice)
        _languageChoice.value = choice
    }

    /** The screens are built anew (Android recreates the activity when the language of the phone changes): the phone's language is asked again. */
    fun refreshLanguage() {
        _languageChoice.value?.let { _language.value = useLanguage(it) }
    }

    private val _exportFirst = MutableStateFlow(true)
    val exportFirst: StateFlow<Boolean> = _exportFirst.asStateFlow()

    fun askWipe(ask: Boolean) { _wipeAsked.value = ask }

    fun setExportFirst(on: Boolean) { _exportFirst.value = on }

    /** Fitness tracking; created when the app's main screens first ask for it. */
    val fitness by lazy { nl.ergobuddy.ui.fitness.FitnessController(data, viewModelScope, env.nowMs, env.utcOffsetMinutes) }

    private var runs = 0

    val currentYear: Int get() = civilDateOf(env.nowMs(), env.utcOffsetMinutes(env.nowMs())).year
    val appVersion: String get() = env.appVersion
    val nowMs: Long get() = env.nowMs()
    fun utcOffsetMinutes(epochMs: Long): Int = env.utcOffsetMinutes(epochMs)

    // ---- navigation
    /**
     * Opens the main screen of a tab: also when that tab is the one you are on, from any of its pages and detail screens (tapping the menu item again
     * goes back to the list). Turning the phone does not come through here, so it keeps the page. In landscape, where the list and the page are side
     * by side, no page means the first one.
     */
    fun open(item: NavItem) {
        _screen.value = Screen.Tab(item)
    }

    fun setWorkoutFilter(category: WorkoutCategory?) {
        _filter.value = category
        _source.value = null
    }

    private val _source = MutableStateFlow<LibrarySource?>(null)
    /** Favorieten, Eigen or Gedeeld; instead of a category, null = none of these. */
    val librarySource: StateFlow<LibrarySource?> = _source.asStateFlow()

    fun setLibrarySource(source: LibrarySource) {
        _source.value = source
        _filter.value = null
    }

    /** Workouts built on the website or received, in the order of their names. */
    val ownWorkouts: StateFlow<List<OwnWorkout>> = data.workouts.observeAll().map { list -> list.map { it.toOwnWorkout() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favorites: StateFlow<Set<String>> = data.favorites.observeIds().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleFavorite(workoutId: String) {
        viewModelScope.launch { data.favorites.set(workoutId, workoutId !in data.favorites.ids(), env.nowMs()) }
    }

    /** An own or shared workout that can be read; null for a library id or an unknown one. */
    private fun own(workoutId: String?): OwnWorkout? =
        ownWorkouts.value.firstOrNull { it.id == workoutId && it.workout != null } ?: planOwn(workoutId)

    /** An own workout of the schedule that runs now; null for any other id. */
    fun planOwn(workoutId: String?): OwnWorkout? = (plan.content.value as? PlanContent.Active)?.plan?.own?.get(workoutId)?.takeIf { it.workout != null }

    private val _duration = MutableStateFlow(DurationFilter.ALL)
    /** The duration filter of the workout library; like the category it is remembered while the app is open. */
    val durationFilter: StateFlow<DurationFilter> = _duration.asStateFlow()

    fun setDurationFilter(filter: DurationFilter) { _duration.value = filter }

    fun resetWorkoutFilters() {
        _filter.value = null
        _source.value = null
        _duration.value = DurationFilter.ALL
    }

    fun openWorkoutDetail(workoutId: String?) { _screen.value = Screen.Tab(NavItem.WORKOUTS, null, workoutId) }

    fun openSession(sessionId: Long?) { _screen.value = Screen.Tab(NavItem.HISTORY, null, sessionId?.toString()) }

    fun openWizard() { _screen.value = Screen.Wizard(changing = false) }

    fun openChange() { _screen.value = Screen.Wizard(changing = true) }

    /** Back out of the wizard's first step: to the plan when it was being changed, else to where a plan is started. */
    fun leaveWizard(changing: Boolean) { _screen.value = Screen.Tab(if (changing) NavItem.SCHEMA else NavItem.DASHBOARD) }

    fun openGroup() { _screen.value = Screen.Group }

    /** "Start groep" on the page of a workout or game: the group page with that choice made; Back returns to [back]. */
    fun openGroupMake(choiceId: String, back: Screen) { _screen.value = Screen.GroupMake(choiceId, back) }

    private val _workoutsSide = MutableStateFlow(WorkoutsSide.WORKOUTS)

    /** Which side of the Workouts tab is shown; kept when a detail or game page is left, so that Back returns to the same side. */
    val workoutsSide: StateFlow<WorkoutsSide> = _workoutsSide.asStateFlow()
    fun setWorkoutsSide(side: WorkoutsSide) { _workoutsSide.value = side }

    // ---- Race
    private val _raceSetup = MutableStateFlow(RaceSetup())
    val raceSetup: StateFlow<RaceSetup> = _raceSetup.asStateFlow()

    /** The best time per course (a record counts only when it was rowed to the end, without a gap and not on the demo rower). */
    val raceBests: StateFlow<Map<String, RaceBest>> = sessions.map { raceBestsOf(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun openRace() { _screen.value = Screen.Race }
    fun setRaceSetup(change: (RaceSetup) -> RaceSetup) { _raceSetup.update(change) }

    /** The ghost of the own best time on [course], or null when there is none (or it was stored without checkpoints). */
    fun bestTrack(course: RaceCourse): RaceTrack? = bestTrackOf(sessions.value, course)

    /** "Start race": a connected rower goes straight to the race, without one the pairing screen comes first. */
    fun startRace() {
        if (!rowerConnected()) { _screen.value = Screen.RacePair; return }
        runs += 1
        _screen.value = Screen.RaceRun(runs, demo = false)
    }

    fun startRacePaired() { runs += 1; _screen.value = Screen.RaceRun(runs, demo = false) }
    fun startRaceWithDemo() { runs += 1; _screen.value = Screen.RaceRun(runs, demo = true) }
    fun leavePairRace() { _screen.value = Screen.Race }

    /** After a race: back to the page where it was chosen (the best times are there). */
    fun leaveRace() { _screen.value = Screen.Race }

    /**
     * "Nog een keer!" after a game, alone: the finished game is stored first ([save] says whether something was stored), then a new one starts with the same
     * settings. The screen stays the same kind, so the phone is not turned in between, and the connected machine stays connected. The next game looks at the
     * stored games when it is made, so it waits (briefly) until the one that was just stored is among them: a new best is the opponent at once.
     */
    private fun again(save: suspend () -> Long?, next: (SettledSessions) -> Unit) {
        if (againBusy) return
        againBusy = true
        viewModelScope.launch {
            try {
                // the id of the stored game, then the list of stored games that holds it: the next game is made from that list, not from what is derived from it
                val id = save()
                next(SettledSessions(awaitStored(sessions, id)))
            } finally { againBusy = false }
        }
    }
    private var againBusy = false

    fun againRace(demo: Boolean, save: suspend () -> Long?) = again(save) { settled -> runs += 1; _screen.value = Screen.RaceRun(runs, demo, settled) }

    // ---- Bingo
    private val _bingoLevel = MutableStateFlow(nl.ergobuddy.core.group.BingoLevel.MEDIUM)
    val bingoLevel: StateFlow<nl.ergobuddy.core.group.BingoLevel> = _bingoLevel.asStateFlow()
    fun setBingoLevel(level: nl.ergobuddy.core.group.BingoLevel) { _bingoLevel.value = level }

    /** The previous attempt and the best on a level, from the stored games. */
    fun bingoHistory(level: nl.ergobuddy.core.group.BingoLevel): nl.ergobuddy.core.bingo.BingoHistory = bingoHistoryOf(sessions.value, level)

    val bingoSessions: StateFlow<Int> = sessions.map { it.size }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Whether a game of Bingo is stored: the explanation of the first countdown is for who has not played it. */
    fun hasPlayedBingo(): Boolean = sessions.value.any { nl.ergobuddy.core.bingo.BingoNames.isBingo(it.record.workoutId) }

    fun openBingo() { _screen.value = Screen.Bingo }
    fun startBingo() {
        if (!rowerConnected()) { _screen.value = Screen.BingoPair; return }
        runs += 1
        _screen.value = Screen.BingoRun(runs, demo = false, _bingoLevel.value)
    }
    fun startBingoPaired() { runs += 1; _screen.value = Screen.BingoRun(runs, demo = false, _bingoLevel.value) }
    fun startBingoWithDemo() { runs += 1; _screen.value = Screen.BingoRun(runs, demo = true, _bingoLevel.value) }
    fun leavePairBingo() { _screen.value = Screen.Bingo }
    fun leaveBingo() { _screen.value = Screen.Bingo }

    /** A new game of Bingo at the same level: the draw is new. */
    fun againBingo(demo: Boolean, level: nl.ergobuddy.core.group.BingoLevel, save: suspend () -> Long?) = again(save) { settled -> runs += 1; _screen.value = Screen.BingoRun(runs, demo, level, settled) }

    // ---- Slingshot
    /** The previous attempt and the best of the rower, from the stored games. */
    val slingshotHistory: StateFlow<nl.ergobuddy.core.slingshot.SlingshotHistory> =
        sessions.map { list -> nl.ergobuddy.core.slingshot.SlingshotHistory.of(list.map { it.record }) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, nl.ergobuddy.core.slingshot.SlingshotHistory(null, null))

    fun openSlingshot() { _screen.value = Screen.Slingshot }

    /** "Start Slingshot": a connected rower goes straight to the game, without one the pairing screen comes first. */
    fun startSlingshot() {
        if (!rowerConnected()) { _screen.value = Screen.SlingshotPair; return }
        runs += 1
        _screen.value = Screen.SlingshotRun(runs, demo = false)
    }

    fun startSlingshotPaired() { runs += 1; _screen.value = Screen.SlingshotRun(runs, demo = false) }
    fun startSlingshotWithDemo() { runs += 1; _screen.value = Screen.SlingshotRun(runs, demo = true) }
    fun leavePairSlingshot() { _screen.value = Screen.Slingshot }

    /** After a game: back to its start page. */
    fun leaveSlingshot() { _screen.value = Screen.Slingshot }

    fun againSlingshot(demo: Boolean, save: suspend () -> Long?) = again(save) { settled -> runs += 1; _screen.value = Screen.SlingshotRun(runs, demo, settled) }

    // ---- the games of the shared frame
    /** The previous game and the best of the rower in a game of the frame, from the stored games. */
    fun newGameHistory(def: nl.ergobuddy.ui.game.frame.SoloGameDef, option: String? = null): nl.ergobuddy.core.game.GameHistory =
        nl.ergobuddy.core.game.GameHistory.of(sessions.value.map { it.record }, def.spec, option)

    fun openNewGame(id: String) { _screen.value = Screen.NewGame(id) }

    /** "Start solo": a connected rower goes straight to the game, without one the pairing screen comes first. */
    fun startNewGame(id: String, option: String? = null) {
        if (!rowerConnected()) { _screen.value = Screen.NewGamePair(id, option); return }
        runs += 1
        _screen.value = Screen.NewGameRun(id, runs, demo = false, option = option)
    }

    fun startNewGamePaired(id: String, option: String? = null) { runs += 1; _screen.value = Screen.NewGameRun(id, runs, demo = false, option = option) }
    fun startNewGameWithDemo(id: String, option: String? = null) { runs += 1; _screen.value = Screen.NewGameRun(id, runs, demo = true, option = option) }
    fun leaveNewGame(id: String) { _screen.value = if (id == "knockout") Screen.Race else Screen.NewGame(id) }
    fun againNewGame(id: String, demo: Boolean, save: suspend () -> Long?, option: String? = null) = again(save) { settled -> runs += 1; _screen.value = Screen.NewGameRun(id, runs, demo, settled, option) }

    /** The common start has come: to the workout screen. */
    fun openGroupWorkout() { _screen.value = Screen.GroupWorkout(++runs) }

    /** The countdown of a group race has begun. */
    fun openGroupRace() { _screen.value = Screen.GroupRace(++runs) }

    fun openGroupSlingshot() { _screen.value = Screen.GroupSlingshot(++runs) }
    fun openGroupClimb() { _screen.value = Screen.GroupClimb(++runs) }
    fun openGroupBingo() { _screen.value = Screen.GroupBingo(++runs) }
    fun openGroupDive() { _screen.value = Screen.GroupDive(++runs) }
    fun openGroupCommand() { _screen.value = Screen.GroupCommand(++runs) }
    fun openGroupTug() { _screen.value = Screen.GroupTug(++runs) }
    fun openGroupKnockout() { _screen.value = Screen.GroupKnockout(++runs) }

    fun openSettings(page: SettingsPage?) { _screen.value = Screen.Tab(NavItem.SETTINGS, page) }

    fun openLicences() { _screen.value = Screen.Tab(NavItem.SETTINGS, SettingsPage.ABOUT, LICENCES_DETAIL) }
    fun openImport() { _screen.value = Screen.Tab(NavItem.SETTINGS, SettingsPage.PRIVACY, IMPORT_DETAIL) }

    private val _safety = MutableStateFlow<String?>(null)
    /** The maximal-effort tests (both FTP tests) first show a safety text; this is the workout waiting for the answer. */
    val safety: StateFlow<String?> = _safety.asStateFlow()

    /** Starts a library workout (resolved against the profile) on the connected or demo ergometer; the FTP tests ask for a confirmation of the safety text first. */
    fun startWorkout(workoutId: String?) {
        // an own workout with an all-out block gets the same warning as the tests
        if (FtpTest.isTest(workoutId) || own(workoutId)?.workout?.hasTestBlock == true) { _safety.value = workoutId; return }
        beginWorkout(workoutId)
    }

    /** Where the first start goes on after it is finished: "Naar de test" opens the choice of the FTP tests on the dashboard. */
    fun afterOnboarding(exit: nl.ergobuddy.ui.onboarding.OnboardingExit) {
        when (exit) {
            nl.ergobuddy.ui.onboarding.OnboardingExit.DASHBOARD -> open(NavItem.DASHBOARD)
            nl.ergobuddy.ui.onboarding.OnboardingExit.FIRST_WORKOUT -> startWorkout(nl.ergobuddy.ui.FIRST_WORKOUT_ID)
            nl.ergobuddy.ui.onboarding.OnboardingExit.FTP_TEST -> { open(NavItem.DASHBOARD); chooseFtpTest() }
        }
    }

    private val _ftpChoice = MutableStateFlow(false)

    /** The choice of the three FTP tests is open (from "FTP-test doen" in the profile and the first start). */
    val ftpChoice: StateFlow<Boolean> = _ftpChoice.asStateFlow()

    fun chooseFtpTest() { _ftpChoice.value = true }

    fun cancelFtpChoice() { _ftpChoice.value = false }

    /** The test that was picked in the choice: it starts like any workout (with the safety text first). */
    fun pickFtpTest(workoutId: String) { _ftpChoice.value = false; startWorkout(workoutId) }

    fun confirmSafety() { _safety.value?.let { _safety.value = null; beginWorkout(it) } }

    fun cancelSafety() { _safety.value = null }

    /** A real rower is connected right now (a heart rate strap alone does not count). */
    private fun rowerConnected(): Boolean = devices.connections.value.values.any {
        it.kind != nl.ergobuddy.core.ble.BleDeviceKind.HEART_RATE && it.state is nl.ergobuddy.erg.ErgConnState.Connected
    }

    /** A library workout without a connected rower first shows the pairing screen (V9); the demo workout and a connected rower go straight to the workout. */
    private fun beginWorkout(workoutId: String?) {
        if (workoutId != null && !rowerConnected()) { _screen.value = Screen.Pair(workoutId); return }
        runs += 1
        _screen.value = Screen.Workout(runs, workoutId)
    }

    /** "Start nu" on the pairing screen (the rower is connected, or the workout waits for a remembered one). */
    fun startPaired(workoutId: String) { runs += 1; _screen.value = Screen.Workout(runs, workoutId, demo = false) }

    /** "Doorgaan met demo" on the pairing screen: the workout rows on the simulated ergometer. */
    fun startWithDemo(workoutId: String) { runs += 1; _screen.value = Screen.Workout(runs, workoutId, demo = true) }

    /** Back from the pairing screen: to the workout's page in the library. */
    fun leavePair(workoutId: String) { _screen.value = Screen.Tab(NavItem.WORKOUTS, null, workoutId) }

    /** Deletes a stored session (after the confirmation in the history); its samples go with it. */
    fun deleteSession(id: Long) {
        viewModelScope.launch {
            data.sessions.delete(id)
            val current = _screen.value
            if (current is Screen.Tab && current.item == NavItem.HISTORY && current.detail == id.toString()) _screen.value = Screen.Tab(NavItem.HISTORY)
        }
    }

    /** The runner for a workout that is not a plain fixed one: the ramp test (known FTP, estimate and the step scheme of the last ramp test); null otherwise. */
    fun runnerFor(workoutId: String?): nl.ergobuddy.core.workout.WorkoutRunner? {
        if (workoutId != FtpTest.RAMP_ID) return null
        val p = (profile.value as? ProfileLoad.Loaded)?.profile ?: return null
        val previous = sessions.value.filter { it.record.workoutId == FtpTest.RAMP_ID }.maxByOrNull { it.record.startedAtMs }?.let { s ->
            RampProtocol.schemeFromBlocks(s.record.blocks.map { b -> StoredStep(b.index, b.name, b.durationSec, b.targetText.removeSuffix(" W").trim().toIntOrNull()) })
        }
        return RampTestRunner(p.ftpW, FtpEstimator.estimate(p.sex, p.weightKg), previous, p.heartRateZones(currentYear))
    }

    /** Moves to [screen] (used by the back button). */
    fun navigateTo(screen: Screen) { _screen.value = screen }

    fun leaveWorkout() { _screen.value = Screen.Tab(NavItem.DASHBOARD) }

    /**
     * The resolved workout, its id and the FTP it was resolved with; the fixed demo for a null id. Null for an id there is no (longer a) readable
     * workout for: an own workout that was deleted or changed on the website.
     */
    fun resolveWorkout(workoutId: String?): ResolvedWorkout? {
        val loaded = (profile.value as? ProfileLoad.Loaded)?.profile
        if (loaded == null || workoutId == null) {
            return ResolvedWorkout(nl.ergobuddy.core.workout.DemoWorkouts.pyramid, WorkoutLibrary.pyramide4x4.id, nl.ergobuddy.core.workout.DemoWorkouts.DEMO_FTP)
        }
        val ctx = loaded.resolveContext(currentYear)
        val template = WorkoutLibrary.byId(workoutId) ?: own(workoutId)?.template(ctx.ftp.value) ?: return null
        val workout = runCatching { template.resolve(ctx) }.getOrNull() ?: return null
        // long rests get a light target (30-50 percent of FTP) for the gauge only
        return ResolvedWorkout(nl.ergobuddy.core.workout.RestTargets.apply(workout, ctx.ftp.value), template.id, ctx.ftp)
    }

    private var rowing: kotlin.Pair<Int, ResolvedWorkout>? = null

    /**
     * The workout of run [run], taken once when it starts: what the website changes or removes while rowing does not reach a running workout, also
     * not when the screen is built again.
     */
    fun workoutOfRun(run: Int, workoutId: String?): ResolvedWorkout? =
        rowing?.takeIf { it.first == run }?.second ?: resolveWorkout(workoutId)?.also { rowing = run to it }

    // ---- onboarding
    fun onboardingDraft(change: (ProfileDraft) -> ProfileDraft) = _onboarding.update { it.copy(draft = change(it.draft)) }

    fun onboardingBack() = _onboarding.update { st ->
        var prev = OnboardingStep.entries.getOrNull(st.step.ordinal - 1) ?: st.step
        if (prev == OnboardingStep.COUNTING && usage == null) prev = OnboardingStep.DEVICES
        st.copy(step = prev, showErrors = false)
    }

    /** Next step; refuses (and shows the errors) when the current step has invalid fields. */
    fun onboardingNext() = _onboarding.update { st ->
        val errors = when (st.step) {
            OnboardingStep.ABOUT -> st.draft.aboutErrors(currentYear)
            OnboardingStep.HEART -> st.draft.heartErrors()
            OnboardingStep.POWER -> st.draft.powerErrors()
            else -> emptySet()
        }
        if (errors.isNotEmpty()) st.copy(showErrors = true)
        else {
            var next = OnboardingStep.entries.getOrNull(st.step.ordinal + 1) ?: st.step
            if (next == OnboardingStep.COUNTING && usage == null) next = OnboardingStep.DONE
            st.copy(step = next, showErrors = false)
        }
    }

    /** The answer to "Mogen we meetellen?": kept until the first start is finished, and on to the last page. Going back changes it. */
    fun onboardingUsage(answer: nl.ergobuddy.usage.UsageConsent) = _onboarding.update { it.copy(usage = answer, step = OnboardingStep.DONE, showErrors = false) }

    fun onboardingImport(open: Boolean) {
        _onboarding.update { if (open) it.copy(importing = true) else OnboardingState() }
    }

    /** Saves the profile (onboarding done) and continues with [then]. */
    fun finishOnboarding(then: () -> Unit) {
        val st = _onboarding.value
        val profile = st.draft.toProfile(currentYear, env.nowMs())
        viewModelScope.launch {
            // the answer first: the home screen that shows once the profile is saved must not ask again
            if (st.usage != nl.ergobuddy.usage.UsageConsent.NOT_ASKED) usage?.setConsent(st.usage)
            data.profile.save(profile)
            _onboarding.value = OnboardingState()
            then()
        }
    }

    // ---- profile edits
    fun updateProfile(change: (UserProfile) -> UserProfile) {
        val current = (profile.value as? ProfileLoad.Loaded)?.profile ?: return
        viewModelScope.launch { data.profile.save(change(current)) }
    }

    /** "Opslaan in profiel" after an FTP test: the new FTP and the moment of the test. */
    fun saveFtpFromTest(ftpW: Int) = updateProfile { it.copy(ftpW = ftpW, ftpTestedAt = env.nowMs()) }

    fun forgetDevice(address: String) { viewModelScope.launch { data.devices.forget(address) } }

    // ---- data
    /** Builds the export first (so it survives the wipe), hands it to the host and optionally wipes everything. */
    fun exportData(host: AppHost) {
        viewModelScope.launch { host.exportFile(exportFileName(), "application/json", data.exportJson(env.nowMs(), env.appVersion)) }
    }

    fun wipeAll(exportFirst: Boolean, host: AppHost) {
        _wipeAsked.value = false
        viewModelScope.launch {
            if (exportFirst) host.exportFile(exportFileName(), "application/json", data.exportJson(env.nowMs(), env.appVersion))
            data.wipeAll()
            _powerDisplay.value = PowerDisplay.DEFAULT
            // as a new install: the app follows the phone again
            setLanguage(LanguageChoice.PHONE)
            host.groups?.wipe()
            host.deleteAllRawLogs()
            _onboarding.value = OnboardingState()
            _screen.value = Screen.Tab(NavItem.DASHBOARD)
        }
    }

    private fun exportFileName(): String {
        val d = civilDateOf(env.nowMs(), env.utcOffsetMinutes(env.nowMs()))
        return "ergo-buddy-${d.year}-${d.month.toString().padStart(2, '0')}-${d.day.toString().padStart(2, '0')}.json"
    }
}

/** A workout ready to row, with what is stored in the session. */
data class ResolvedWorkout(val workout: Workout, val workoutId: String, val ftp: nl.ergobuddy.core.profile.EffectiveFtp)


/**
 * Where the Android back button goes from [screen]; null = nowhere (the system takes over: from the dashboard the app is left; the workout screen handles
 * back itself with the stop confirmation). Portrait shows a settings list that landscape does not have.
 */
fun backTarget(screen: Screen, landscape: Boolean): Screen? = when (screen) {
    is Screen.Workout -> null
    Screen.Bingo -> Screen.Tab(NavItem.WORKOUTS)
    Screen.BingoPair -> Screen.Bingo
    is Screen.BingoRun -> null
    Screen.Slingshot -> Screen.Tab(NavItem.WORKOUTS)
    Screen.SlingshotPair -> Screen.Slingshot
    is Screen.SlingshotRun -> null
    is Screen.NewGame -> Screen.Tab(NavItem.WORKOUTS)
    is Screen.NewGamePair -> Screen.NewGame(screen.id)
    is Screen.NewGameRun -> null
    Screen.Race -> Screen.Tab(NavItem.WORKOUTS)
    Screen.RacePair -> Screen.Race
    is Screen.RaceRun -> null
    is Screen.Pair -> Screen.Tab(NavItem.WORKOUTS, null, screen.workoutId)
    Screen.Group -> Screen.Tab(NavItem.WORKOUTS)
    is Screen.GroupMake -> screen.back
    is Screen.GroupWorkout -> null
    is Screen.GroupRace -> null
    is Screen.GroupSlingshot -> null
    is Screen.GroupClimb -> null
    is Screen.GroupBingo -> null
    is Screen.GroupDive -> null
    is Screen.GroupCommand -> null
    is Screen.GroupTug -> null
    is Screen.GroupKnockout -> null
    is Screen.Wizard -> Screen.Tab(if (screen.changing) NavItem.SCHEMA else NavItem.DASHBOARD)
    is Screen.Tab -> when {
        screen.item == NavItem.DASHBOARD -> null
        screen.item == NavItem.SETTINGS && screen.detail != null -> Screen.Tab(NavItem.SETTINGS, screen.page)
        screen.item == NavItem.SETTINGS && !landscape && screen.page != null -> Screen.Tab(NavItem.SETTINGS)
        screen.item != NavItem.SETTINGS && screen.detail != null -> Screen.Tab(screen.item)
        else -> Screen.Tab(NavItem.DASHBOARD)
    }
}
