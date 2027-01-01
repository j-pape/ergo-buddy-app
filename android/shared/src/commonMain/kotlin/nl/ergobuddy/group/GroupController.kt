package nl.ergobuddy.group

import kotlinx.coroutines.CoroutineScope
import nl.ergobuddy.core.group.GroupProgress
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Clock
import kotlin.concurrent.Volatile
import nl.ergobuddy.core.group.RowingStatus
import nl.ergobuddy.core.group.PelotonPresenter
import nl.ergobuddy.core.group.PelotonFrame
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import nl.ergobuddy.core.group.Connection
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.GroupRace
import nl.ergobuddy.core.group.BingoDraw
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.group.GroupLive
import nl.ergobuddy.core.group.LiveVerdict
import nl.ergobuddy.core.group.GroupRounds
import nl.ergobuddy.core.race.RaceGap
import nl.ergobuddy.core.race.RaceRanking
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.group.GroupClient
import nl.ergobuddy.core.group.GroupCode
import nl.ergobuddy.core.group.GroupCodec
import nl.ergobuddy.core.group.GroupPhase
import nl.ergobuddy.core.group.GroupSession
import nl.ergobuddy.core.group.GroupTransport
import nl.ergobuddy.core.group.GroupWorkout
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.group.groupVersion
import nl.ergobuddy.core.group.MemberId
import nl.ergobuddy.core.group.ReadyChecks
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve

/** What went wrong, in the terms of the screens. */
enum class GroupTrouble {
    OFF, UNKNOWN_CODE, CLOSED, NOT_LINKED, FORBIDDEN, BAD_NAME, REFUSED, TOO_MANY, APP_TOO_OLD, OFFLINE, SERVER,
}

/** Why somebody is no longer in a group. */
enum class GroupOver { FULL, REMOVED, EXPIRED, REPLACED, LOST }

data class LobbyMember(
    val id: String,
    val name: String,
    val self: Boolean,
    val starter: Boolean,
    val rowerConnected: Boolean,
    val left: Boolean,
    /** Nothing heard for a while. */
    val away: Boolean,
    /** The two letters and the colour the starter's phone gave; null until they arrived. */
    val letters: String? = null,
    val colour: Int? = null,
)

/** The workout of a group as this phone will row it: without warm-up and cool-down, with its own targets. */
data class GroupPreview(
    val name: String,
    val description: String,
    val blocks: List<Block>,
    /** For the zones of the block chart. */
    val ftpW: Int,
    /** The own targets rest on an estimated FTP. */
    val ftpEstimated: Boolean,
    /** Set when it is one of the library. */
    val libraryId: String? = null,
    /** The whole workout as it came, to keep it; null when the server named one of the library only. */
    val document: String? = null,
    /** Set when the group plays a game; then there are no blocks. */
    val game: Game? = null,
)

/** One rower of a group race as the screen shows them: [metres] along the course now (drawn a little past the last report). */
data class RaceRower(
    val id: String,
    val name: String,
    val letters: String?,
    val colour: Int?,
    val you: Boolean,
    val metres: Double,
    /** Seconds behind the fastest over the same hard metres; 0 for the fastest. */
    val behindS: Double = 0.0,
    /** The durations of the finished parts of the course. */
    val legsMs: List<Long> = emptyList(),
)

/** A row of a standing of a game in rounds; [points] null = no score in that round. */
data class RoundsRow(
    val id: String,
    val name: String,
    val place: Int,
    val you: Boolean,
    val points: Int?,
    val letters: String? = null,
    val colour: Int? = null,
)

/** A game in rounds while it is rowed and after it: the round that is rowed or just was ([round], from 1), and everybody's totals. */
data class GroupRoundsUi(
    val round: Int,
    val ofRound: List<RoundsRow>,
    val totals: List<RoundsRow>,
    /** Everybody's best single round so far. */
    val best: List<RoundsRow>,
    val final: Boolean,
)

/** One player of a live game: [value] and [score] mean what the game says (`GroupMessage.Live`). */
data class BoardRower(
    val id: String,
    val name: String,
    val letters: String?,
    val colour: Int?,
    val you: Boolean,
    val value: Int,
    val score: Int,
    val out: Boolean,
    val final: Boolean,
    /** Left, or not heard from for so long that nothing is expected of them for now. */
    val gone: Boolean,
    val team: Int?,
)

/**
 * A live game as a group, from the lobby until the group is left: everybody, and the decisions all phones share. [run] changes when the game is
 * played once more; [seed] is the same text on every phone once there is a start, to derive what the game draws (null before).
 */
data class GameBoard(
    val game: Game.Live,
    val run: Long,
    val seed: String?,
    val starter: Boolean,
    val rowers: List<BoardRower>,
    val verdicts: List<LiveVerdict>,
)

/** A group race while it is rowed and after it. */
data class GroupRaceUi(val rowers: List<RaceRower>, val ranking: RaceRanking)

data class Lobby(
    val code: String,
    val workoutName: String,
    /** The length as a group, without warm-up and cool-down. */
    val seconds: Int,
    val plannedAtMs: Long?,
    val starter: Boolean,
    val members: List<LobbyMember> = emptyList(),
    val connection: ConnectionState = ConnectionState.Connecting,
    /** Whole seconds until the common start, counting down; 0 = it has begun; null = not started by the starter. */
    val startsInSec: Int? = null,
    /** The starter's phone has another version of this workout, so this one cannot follow it. */
    val otherVersion: Boolean = false,
    val preview: GroupPreview? = null,
) {
    val joinUrl: String get() = "https://ergo-buddy.nl/groep#$code"
}

sealed interface GroupStep {
    /** Not in a group: make one or join one. */
    data object Start : GroupStep

    /** What a code leads to, before joining. */
    data class Invited(val code: String, val invitation: GroupInvitation, val preview: GroupPreview? = null) : GroupStep

    data class InLobby(val lobby: Lobby) : GroupStep

    data class Over(val why: GroupOver) : GroupStep
}

data class GroupUiState(
    val step: GroupStep = GroupStep.Start,
    val busy: Boolean = false,
    val trouble: GroupTrouble? = null,
    /** A join link was opened, or there is a group to go back to, and the group screen has to be shown. */
    val linkOpened: Boolean = false,
    /** The workout of the group this phone was in when the app was closed; null when there is nothing to go back to. */
    val resume: String? = null,
    /** Of [resume], to name it in the language of the app. */
    val resumeLibraryId: String? = null,
    val resumeGame: Game? = null,
)

/** What the controller needs of the phone's own data. */
interface GroupProfile {
    suspend fun profile(): UserProfile?

    /** Of the linked app; null when not linked. */
    suspend fun deviceToken(): String?

    val currentYear: Int
}

/**
 * The app's side of a group workout: making, joining and the lobby. One per process, so that it outlives the screens. Nothing goes over the network
 * until the user looks a code up or makes a group, and nothing any more after leaving.
 *
 * [scope] must use one thread at a time; every action runs on it.
 *
 * @param monotonicMs a clock that never jumps
 */
class GroupController(
    private val api: GroupApi,
    private val dialer: RelayDialer,
    private val own: GroupProfile,
    private val monotonicMs: () -> Long,
    private val scope: CoroutineScope,
    private val store: TextStore = NoTextStore,
    private val wallMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** The workouts of group trainings, to keep one afterwards. */
    val kept: KeptWorkouts? = null,
) {
    private val _state = MutableStateFlow(GroupUiState())
    val state: StateFlow<GroupUiState> = _state.asStateFlow()

    private val _games = MutableStateFlow<List<String>>(emptyList())
    /** The games a group can play now, as the server says and this app can; empty until [askGames]. */
    val games: StateFlow<List<String>> = _games.asStateFlow()

    private val _race = MutableStateFlow<GroupRaceUi?>(null)
    /** The group race, from its start; stays after leaving, for the result, until the next group. */
    val race: StateFlow<GroupRaceUi?> = _race.asStateFlow()

    /** Only for a linked app, which talks to the server already. */
    fun askGames() {
        scope.launch {
            if (own.deviceToken() == null) return@launch
            (api.games() as? GroupResult.Ok)?.let { answer -> _games.value = answer.value.filter { it in PLAYABLE } }
        }
    }

    /** The own track of the group race: the race engine's. */
    fun rowing(track: RaceTrack) {
        scope.launch { group?.race?.rowing(track) }
    }

    private val _rounds = MutableStateFlow<GroupRoundsUi?>(null)
    /** The standings of a game in rounds, from its start; stays after leaving, for the result. */
    val rounds: StateFlow<GroupRoundsUi?> = _rounds.asStateFlow()

    private val _draw = MutableStateFlow<List<BingoTarget>?>(null)
    /** The targets of a group Bingo, the same on every phone, from the moment the start is known; null before and after a cancelled start. */
    val draw: StateFlow<List<BingoTarget>?> = _draw.asStateFlow()

    /** The own figures of a round, from the round engine. */
    fun report(round: Int, points: Int, streak: Int, over: Boolean) {
        scope.launch { group?.played?.report(round, points, streak, over) }
    }

    private val _board = MutableStateFlow<GameBoard?>(null)
    /** A live game (Touwtrekken, Schatduiken, Bergop, Commando, Afvalrace); null for anything else. */
    val board: StateFlow<GameBoard?> = _board.asStateFlow()

    private val _run = MutableStateFlow(0L)
    /** Tells the plays of a game apart: it changes when the starter starts once more, and every game screen then begins afresh. 0 = not started. */
    val run: StateFlow<Long> = _run.asStateFlow()

    /** The own figures of a live game; call as often as they change, at most one a second goes out. */
    fun live(value: Int, score: Int = 0, out: Boolean = false, final: Boolean = false) {
        scope.launch { group?.live?.report(value, score, out, final) }
    }

    /**
     * A decision of a live game everybody has to share. Call it on every phone when it has worked it out: only the referee's counts (the starter, or
     * their stand-in once they are gone); what counts is in [board]'s verdicts.
     */
    fun decide(step: Int, value: Int, target: String? = null) {
        scope.launch {
            val running = group ?: return@launch
            // a phone that lost the group itself does not decide for it
            if (!running.lobby.starter && running.connection.state.value != ConnectionState.Online) return@launch
            running.live?.decide(step, value, running.client.sharedAt(monotonicMs()), target?.let(::MemberId))
        }
    }

    /** Starter only: [member] to [team] (0 or 1). */
    fun assign(member: String, team: Int) {
        scope.launch {
            val running = group ?: return@launch
            val live = running.live ?: return@launch
            live.assign(MemberId(member), team, running.client.sharedAt(monotonicMs())).forEach { running.client.send(listOf(it)) }
        }
    }

    /** Starter only: the teams drawn by lot, at most one rower apart. */
    fun drawTeams() {
        scope.launch { group?.let { teams(it, it.session.members(it.client.sharedAt(monotonicMs())).map { m -> m.id }.shuffled(), all = true) } }
    }

    /** Gives [members] without a team (all of them with [all]) the team that has fewest. */
    private fun teams(running: Running, members: List<MemberId>, all: Boolean) {
        val live = running.live?.takeIf { it.game == Game.Tug && running.lobby.starter } ?: return
        val now = running.client.sharedAt(monotonicMs())
        val count = IntArray(2)
        val open = members.filter { all || live.teamOf(it) == null }
        for (member in running.session.members(now)) if (member.id !in open) live.teamOf(member.id)?.let { count[it]++ }
        for (member in open) {
            val team = if (count[1] < count[0]) 1 else 0
            count[team]++
            running.client.send(live.assign(member, team, now))
        }
    }

    /** Starter only: the same game once more with the same group. */
    fun again() {
        scope.launch {
            val running = group ?: return@launch
            if (running.lobby.starter) running.client.send(running.session.again(running.client.sharedAt(monotonicMs())))
        }
    }

    private var group: Running? = null
    /** Writes and removals of the saved place happen one after another, in the order they were asked for. */
    private val storing = Mutex()
    private var rowerConnected = false
    private var rowing = RowingStatus.NO_DATA

    /** The common start on the own monotonic clock, once the group has started; read from the workout's thread. */
    @Volatile private var startLocalMs: Long? = null

    /** The common start on the own monotonic clock as soon as it is set, also before it has come. */
    @Volatile private var plannedStartLocalMs: Long? = null

    /** How long until the common start (negative once it has passed); null while there is none or the clock is not set. */
    fun startsInMs(): Long? = plannedStartLocalMs?.let { it - monotonicMs() }

    /** Milliseconds since the common start; negative before it, 0 when there is none. */
    fun elapsedMs(): Long = startLocalMs?.let { monotonicMs() - it } ?: 0

    private val _peloton = MutableStateFlow<PelotonFrame?>(null)
    /** Where everybody is, while the group rows; null before the start and when this phone lost the group (it then rows on alone). */
    val peloton: StateFlow<PelotonFrame?> = _peloton.asStateFlow()

    /** How this rower is doing right now, for the score the others see. */
    fun observe(status: RowingStatus) {
        scope.launch { rowing = status }
    }

    private val _countdown = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    /** "Three, two, one" before the common start, each at the moment it has to be said; the same moment on every phone. */
    val countdown: SharedFlow<Int> = _countdown.asSharedFlow()

    private class Running(
        val seat: GroupSeat,
        val name: String,
        val ticket: () -> String,
        val session: GroupSession,
        val connection: GroupConnection,
        val client: GroupClient,
        val job: Job,
        var lobby: Lobby,
    ) {
        val presenter = PelotonPresenter(session)
        /** Set for a group race. */
        var race: GroupRace? = null
        /** Set for a game in rounds. */
        var played: GroupRounds? = null
        /** Set for a live game. */
        var live: GroupLive? = null
        /** The workout has started and this phone is no longer connected to the others: it goes on alone. */
        var alone = false
        var keptAtMs: Long? = null
    }

    private suspend fun keepPlace(running: Running, now: Long, left: Boolean = false) {
        val start = running.session.startAtMs?.takeIf { running.client.clock.isSet }
        keep(
            SavedGroup(
                running.lobby.code, running.name, running.seat.memberId, running.lobby.starter, running.ticket(), running.lobby.workoutName,
                running.lobby.plannedAtMs, wallMs(), start?.let { wallMs() + (running.session.endAtMs - now) }, running.session.progress(now), left,
                running.lobby.preview?.libraryId, running.lobby.preview?.game,
            ).encode(),
        )
    }

    init {
        // only reads the phone's own file: nothing goes over the network until the user chooses to go back
        scope.launch {
            val saved = saved()?.takeIf { !it.left } ?: return@launch
            _state.update { if (group == null && it.step == GroupStep.Start) it.copy(resume = saved.workoutName, resumeLibraryId = saved.libraryId, resumeGame = saved.game, linkOpened = true) else it }
        }
    }

    private suspend fun keep(text: String?) = storing.withLock { store.save(text) }

    /** The saved place, as long as it can still be of use. */
    private suspend fun saved(): SavedGroup? {
        val text = storing.withLock { store.load() } ?: return null
        val saved = SavedGroup.decode(text)
        val now = wallMs()
        if (saved != null && now - saved.savedAtMs < KEEP_MS && (saved.endsAtMs == null || now < saved.endsAtMs)) return saved
        keep(null)
        return null
    }

    /** Back into the group this phone was in, in the same place. */
    fun resume() = act {
        val saved = saved()?.takeIf { !it.left } ?: return@act _state.update { it.copy(resume = null) }
        val joined = when (val answer = api.join(saved.code, saved.name, saved.ticket)) {
            is GroupResult.Ok -> answer.value
            is GroupResult.Failed -> {
                // gone for good: nothing to offer any more; otherwise (no network) it can be tried again
                if (answer.problem == GroupProblem.NOT_FOUND) {
                    keep(null)
                    _state.update { it.copy(resume = null) }
                }
                return@act trouble(of(answer.problem))
            }
        }
        val workout = shape(joined.workout) ?: return@act
        val same = joined.seat.memberId == saved.memberId
        enter(
            joined.seat, saved.name, workout.shape,
            Lobby(saved.code, saved.workoutName, seconds(workout.shape), saved.plannedAtMs, starter = same && saved.starter, preview = workout.preview),
            saved.progress.takeIf { same },
        )
    }

    /** "Not any more". */
    fun forget() = act {
        keep(null)
        _state.update { it.copy(resume = null) }
    }

    /**
     * "Alle gegevens wissen": the phone's own saved place (code, name, letters, scores) goes, and a group that is running is left without a trace. Local
     * only, like the rest of the wipe: nothing is sent to close the group.
     */
    suspend fun wipe() {
        val running = group
        group = null
        startLocalMs = null
        _peloton.value = null
        if (running != null) {
            running.connection.leave()
            running.job.cancel()
        }
        keep(null)
        _state.value = GroupUiState()
    }

    /** Whether the phone has a rowing machine connected, for the lobby. */
    fun setRowerConnected(connected: Boolean) {
        scope.launch { rowerConnected = connected }
    }

    /** A join link the user opened on the phone: shows the group screen with what it leads to. Somebody already in a group stays in it. */
    fun openLink(link: String) {
        scope.launch {
            _state.update { if (it.step is GroupStep.Over) GroupUiState(linkOpened = true) else it.copy(linkOpened = true) }
            if (group == null && GroupCode.parse(link) != null) lookup(link)
        }
    }

    fun linkShown() {
        _state.update { it.copy(linkOpened = false) }
    }

    /** [input] is a typed or pasted code, or a join link. */
    fun lookup(input: String) = act {
        val code = GroupCode.parse(input) ?: return@act trouble(GroupTrouble.UNKNOWN_CODE)
        when (val answer = api.lookup(code)) {
            is GroupResult.Ok -> {
                val preview = read(answer.value.workout)?.preview
                _state.update { it.copy(step = GroupStep.Invited(code, answer.value, preview)) }
            }
            is GroupResult.Failed -> trouble(of(answer.problem))
        }
    }

    fun join(name: String) = act {
        val invited = _state.value.step as? GroupStep.Invited ?: return@act
        val clean = GroupCodec.cleanName(name) ?: return@act trouble(GroupTrouble.BAD_NAME)
        // somebody who was in this group on this phone takes the same place again
        val before = saved()?.takeIf { it.code == invited.code && !it.starter }
        val joined = when (val answer = api.join(invited.code, clean, before?.ticket)) {
            is GroupResult.Ok -> answer.value
            is GroupResult.Failed -> return@act trouble(of(answer.problem, name = true))
        }
        val workout = shape(joined.workout) ?: return@act
        val invitation = invited.invitation
        enter(
            joined.seat, clean, workout.shape,
            Lobby(invited.code, invitation.workoutName, seconds(workout.shape), invitation.plannedAtMs, starter = false, preview = workout.preview),
            before?.progress?.takeIf { joined.seat.memberId == before.memberId },
        )
    }

    /** Only with a linked account. */
    fun create(name: String, workout: GroupWorkoutRef, workoutName: String, plannedAtMs: Long?) = act {
        val clean = GroupCodec.cleanName(name) ?: return@act trouble(GroupTrouble.BAD_NAME)
        // refused here before anything is sent
        shape(workout) ?: return@act
        val token = own.deviceToken() ?: return@act trouble(GroupTrouble.NOT_LINKED)
        when (val answer = api.create(token, clean, workout, plannedAtMs)) {
            is GroupResult.Ok -> {
                // the starter rows the server's document too, so that every phone has exactly the same blocks
                val made = shape(answer.value.workout) ?: return@act
                enter(
                    answer.value.seat, clean, made.shape,
                    Lobby(answer.value.code, workoutName, seconds(made.shape), plannedAtMs, starter = true, preview = made.preview),
                )
            }
            is GroupResult.Failed -> trouble(of(answer.problem, name = true))
        }
    }

    /** Leaves the group; the starter also closes it, so that nobody else can join. */
    fun leave() = act {
        val running = group ?: return@act _state.update { GroupUiState() }
        group = null
        startLocalMs = null
        _peloton.value = null
        running.client.send(running.session.leave(running.client.sharedAt(monotonicMs())))
        running.connection.leave()
        running.job.cancel()
        // a member who may come back keeps the way to the same place; the starter closes the group
        if (running.lobby.starter) keep(null) else keepPlace(running, running.client.sharedAt(monotonicMs()), left = true)
        _state.value = GroupUiState()
        if (running.lobby.starter) own.deviceToken()?.let { api.close(it, running.seat.groupId) }
    }

    /** The starter starts for everyone, also when not everybody is ready. */
    fun start() {
        scope.launch {
            val running = group ?: return@launch
            if (!running.lobby.starter) return@launch
            // Touwtrekken: nobody starts without a team
            teams(running, running.session.members(running.client.sharedAt(monotonicMs())).map { it.id }, all = false)
            running.client.send(running.session.start(running.client.sharedAt(monotonicMs())))
        }
    }

    /** The starter calls the countdown off. */
    fun cancelStart() {
        scope.launch {
            val running = group ?: return@launch
            if (running.lobby.starter) running.client.send(running.session.cancelStart(running.client.sharedAt(monotonicMs())))
        }
    }

    /** The starter takes somebody out. */
    fun remove(member: String) {
        scope.launch {
            val running = group ?: return@launch
            if (running.lobby.starter) running.client.send(running.session.remove(MemberId(member), running.client.sharedAt(monotonicMs())))
        }
    }

    /** Back to the start from an invitation or after a group is over. */
    fun dismiss() {
        scope.launch { if (group == null) _state.value = GroupUiState() }
    }

    /** One action at a time: a second tap while busy does nothing. */
    private fun act(action: suspend () -> Unit) {
        scope.launch {
            if (_state.value.busy) return@launch
            _state.update { it.copy(busy = true, trouble = null) }
            try {
                action()
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun trouble(what: GroupTrouble) = _state.update { it.copy(trouble = what) }

    private fun of(problem: GroupProblem, name: Boolean = false): GroupTrouble = when (problem) {
        GroupProblem.OFF -> GroupTrouble.OFF
        GroupProblem.NOT_FOUND -> GroupTrouble.CLOSED
        GroupProblem.NOT_LINKED -> GroupTrouble.NOT_LINKED
        GroupProblem.FORBIDDEN -> GroupTrouble.FORBIDDEN
        GroupProblem.INVALID -> if (name) GroupTrouble.REFUSED else GroupTrouble.UNKNOWN_CODE
        GroupProblem.TOO_MANY -> GroupTrouble.TOO_MANY
        GroupProblem.APP_TOO_OLD -> GroupTrouble.APP_TOO_OLD
        GroupProblem.OFFLINE -> GroupTrouble.OFFLINE
        GroupProblem.SERVER -> GroupTrouble.SERVER
    }

    private class Readable(val shape: GroupWorkout, val preview: GroupPreview)

    /** [read], with the trouble said when the workout cannot be rowed. */
    private suspend fun shape(ref: GroupWorkoutRef): Readable? {
        if (own.profile() == null) {
            trouble(GroupTrouble.REFUSED)
            return null
        }
        val result = read(ref)
        if (result == null || result.shape.refusal != null) {
            // unknown to this version: made with a newer app or website
            trouble(if (result == null) GroupTrouble.APP_TOO_OLD else GroupTrouble.REFUSED)
            return null
        }
        return result
    }

    /**
     * The group version of a workout with this phone's own targets; null when this version cannot read it. The document came over the network: it
     * goes through the same checks as an own workout, and its texts are made plain before they are shown.
     */
    private suspend fun read(ref: GroupWorkoutRef): Readable? {
        val profile = own.profile() ?: return null
        if (ref is GroupWorkoutRef.Game) {
            // a game this version cannot play is refused, as a workout it cannot read is
            val game = Game.of(ref.type, ref.course, ref.level, ref.route, ref.measure)?.takeIf { it.type in PLAYABLE } ?: return null
            return Readable(game.plan, GroupPreview("", "", emptyList(), 0, false, game = game))
        }
        val context = ResolveContext(profile.effectiveFtp(), profile.heartRateZones(own.currentYear))
        val ftp = context.ftp.value
        return try {
            val solo: Workout
            val openEnded: Boolean
            val description: String
            var libraryId: String? = null
            var document: String? = null
            when (ref) {
                is GroupWorkoutRef.Game -> return null
                is GroupWorkoutRef.Library -> {
                    val template = WorkoutLibrary.byId(ref.id) ?: return null
                    solo = template.resolve(context)
                    openEnded = template.openEnded
                    description = template.description
                    libraryId = ref.id
                }
                is GroupWorkoutRef.Document -> {
                    if (ref.json.length > MAX_DOCUMENT) return null
                    val parsed = ExchangeParser.parse(ref.json) as? ExchangeResult.Readable ?: return null
                    solo = Workout(parsed.workout.name, parsed.workout.templates(ftp).map { it.resolve(context) })
                    openEnded = parsed.workout.openEnded
                    description = parsed.workout.description
                    libraryId = ref.libraryId
                    document = ref.json
                }
            }
            val shown = solo.groupVersion()?.blocks.orEmpty().map { it.copy(name = plain(it.name)) }
            Readable(GroupWorkout.of(solo, openEnded), GroupPreview(plain(solo.name), plain(description), shown, ftp, context.ftp.estimated, libraryId, document))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** Without invisible characters that could turn a line around or hide part of it. */
    private fun plain(text: String) = text.filterNot { it.category == CharCategory.FORMAT || it.category == CharCategory.PRIVATE_USE }

    private fun seconds(workout: GroupWorkout) = (workout.totalMs / 1000).toInt()

    private fun enter(seat: GroupSeat, name: String, workout: GroupWorkout, lobby: Lobby, earlier: GroupProgress? = null) {
        val session = GroupSession(MemberId(seat.memberId), MemberId(seat.starterId), name, workout)
        earlier?.let(session::restore)
        var ticket = seat.ticket
        val job = Job(scope.coroutineContext.job)
        val own = CoroutineScope(scope.coroutineContext + job)
        lateinit var client: GroupClient
        val connection = GroupConnection(
            dialer, seat.relayUrl, seat.ticket,
            renew = { old ->
                when (val answer = api.join(lobby.code, name, old)) {
                    is GroupResult.Ok -> GroupResult.Ok(answer.value.seat.ticket.also { ticket = it })
                    is GroupResult.Failed -> answer
                }
            },
            scope = own,
            onFrame = { from, bytes -> client.receive(from, bytes, monotonicMs()) },
            onOpen = { client.send(session.reconnected(client.sharedAt(monotonicMs()))) },
        )
        client = GroupClient(
            session,
            object : GroupTransport {
                override fun send(bytes: ByteArray) = connection.send(bytes)
            },
        )
        val running = Running(seat, name, { ticket }, session, connection, client, job, lobby)
        group = running
        running.race = (lobby.preview?.game as? Game.Race)?.let { GroupRace(session, it) }
        running.played = (lobby.preview?.game as? Game.InRounds)?.let { GroupRounds(session, it) }
        running.live = (lobby.preview?.game as? Game.Live)?.let { GroupLive(session, it) }
        _board.value = null
        _run.value = 0
        _race.value = null
        _rounds.value = null
        _draw.value = null
        startLocalMs = null
        plannedStartLocalMs = null
        rowing = RowingStatus.NO_DATA
        _peloton.value = null
        _state.update { it.copy(step = GroupStep.InLobby(lobby)) }
        connection.start()
        own.launch { keepUp(running) }
    }

    /** Ticks the group and publishes what changed, until the connection is over. */
    private suspend fun keepUp(running: Running) {
        var joined = false
        while (true) {
            val session = running.session
            val now = running.client.sharedAt(monotonicMs())
            if (!joined && running.client.clock.isSet) {
                running.client.send(session.join(now))
                joined = true
            }
            // the block changes and the end are counted by the workout screen; here only the start
            val cues = running.client.tick(monotonicMs()).filter { it.boundaryIndex == 0 }
            for (cue in cues) CoroutineScope(scope.coroutineContext + running.job).launch {
                delay(cue.playAtLocalMs - monotonicMs())
                _countdown.emit(cue.word.beforeMs.toInt() / 1000)
            }
            running.client.send(
                session.setChecks(ReadyChecks(workoutReceived = true, clockOk = running.client.clockOk, rowerConnected = rowerConnected), now),
            )
            // before the clock is set "now" is this phone's own time: not to be held against the group's start
            val startAt = session.startAtMs?.takeIf { running.client.clock.isSet }
            plannedStartLocalMs = startAt?.let { running.client.clock.localAt(it) }
            val started = startAt?.takeIf { now >= it }
            val play = if (startAt != null) session.startSeq ?: 0 else 0
            if (play != _run.value) {
                // once more: nothing of the play before is shown while the new one counts down
                _race.value = null
                _rounds.value = null
                _run.value = play
            }
            // Touwtrekken: whoever comes into the lobby gets a team from the starter's phone
            if (joined && startAt == null && running.live?.game == Game.Tug) teams(running, session.members(now).map { it.id }, all = false)
            running.live?.let { _board.value = boardOf(running, it, now) }
            if (started != null) {
                startLocalMs = running.client.clock.localAt(started)
                session.observe(now, rowing)
                val race = running.race
            val bingo = running.played?.game as? Game.Bingo
            if (bingo != null) {
                val seq = running.session.startSeq
                val at = running.session.startAtMs
                _draw.value = if (seq != null && at != null) BingoDraw.targets(bingo.level, running.seat.groupId, seq, at) else null
            }
                val played = running.played
                when {
                    race != null -> _race.value = raceOf(running, race, now, started)
                    played != null -> _rounds.value = roundsOf(running, played, now)
                    !running.alone -> _peloton.value = running.presenter.frame(now)
                }
            }
            if (started != null && !running.alone && over(running, now) != null) {
                // nobody stops rowing because the group is lost: only the others disappear from the screen
                running.alone = true
                _peloton.value = null
                running.connection.leave()
                keep(null)
            }
            if (started == null) over(running, now)?.let { why ->
                group = null
                _state.value = GroupUiState(GroupStep.Over(why))
                running.connection.leave()
                // not the job first: this is that job, and the removal has to happen
                keep(null)
                running.job.cancel()
                return
            }
            val kept = running.keptAtMs
            if (joined && !running.alone && (kept == null || monotonicMs() - kept >= KEEP_EVERY_MS)) {
                running.keptAtMs = monotonicMs()
                keepPlace(running, now)
            }
            val lobby = running.lobby.copy(
                members = members(running, now),
                connection = running.connection.state.value,
                // rounded up, so that "3" shows until two seconds are left
                startsInSec = startAt?.let { maxOf(0L, (it - now + 999) / 1000).toInt() },
                otherVersion = session.workoutMismatch,
            )
            if (lobby != running.lobby) {
                running.lobby = lobby
                _state.update { it.copy(step = GroupStep.InLobby(lobby)) }
            }
            delay(TICK_MS)
        }
    }

    private fun raceOf(running: Running, race: GroupRace, now: Long, startAt: Long): GroupRaceUi {
        val ranking = race.ranking(now)
        val names = members(running, now).associateBy { it.id }
        val leader = ranking.rows.firstOrNull()?.let { race.track(MemberId(it.id)) }
        val behind = ranking.rows.associate { row ->
            val track = race.track(MemberId(row.id))
            val seconds = if (track == null || leader == null) null else RaceGap.between(track, track.lastElapsedMs, leader, RaceTrack.MAX_EXTRAPOLATE_MS).seconds
            row.id to -(seconds ?: 0.0)
        }
        val fastest = behind.values.minOrNull() ?: 0.0
        val rowers = ranking.rows.mapNotNull { row ->
            val member = names[row.id] ?: return@mapNotNull null
            val track = race.track(MemberId(row.id))
            val metres = track?.courseMetresAt(now - startAt, RaceTrack.MAX_EXTRAPOLATE_MS) ?: 0.0
            RaceRower(row.id, member.name, member.letters, member.colour, member.self, metres, (behind[row.id] ?: 0.0) - fastest, track?.legTimesMs().orEmpty())
        }
        return GroupRaceUi(rowers, ranking)
    }

    private fun roundsOf(running: Running, played: GroupRounds, now: Long): GroupRoundsUi {
        val names = members(running, now).associateBy { it.id }
        fun row(id: MemberId, place: Int, points: Int?) = names[id.value].let {
            RoundsRow(id.value, it?.name.orEmpty(), place, id == running.session.self, points, it?.letters, it?.colour)
        }
        val round = played.currentRound(now) ?: 0
        val rounds = (0..round).map { played.roundStanding(it, now) }
        val best = rounds.flatten().groupBy { it.id }.mapValues { (_, shots) -> shots.mapNotNull { it.points }.maxOrNull() }
            .entries.sortedByDescending { it.value ?: -1 }
        return GroupRoundsUi(
            round + 1,
            rounds.last().map { row(it.id, it.place, it.points) },
            played.totalStanding(now).map { row(it.id, it.place, it.points) },
            best.map { (id, points) -> row(id, 1 + best.count { (it.value ?: -1) > (points ?: -1) }, points) },
            played.isFinal(now),
        )
    }

    private fun boardOf(running: Running, live: GroupLive, now: Long): GameBoard {
        val names = members(running, now).associateBy { it.id }
        val seq = running.session.startSeq
        val at = running.session.startAtMs
        return GameBoard(
            live.game, _run.value, if (seq != null && at != null) "${running.seat.groupId}|$seq|$at" else null, running.lobby.starter,
            live.players(now).mapNotNull { player ->
                val member = names[player.id.value] ?: return@mapNotNull null
                BoardRower(
                    player.id.value, member.name, member.letters, member.colour, member.self, player.value, player.score, player.out, player.final,
                    player.gone, player.team,
                )
            },
            live.verdicts,
        )
    }

    private fun over(running: Running, now: Long): GroupOver? {
        when (running.session.phase(now)) {
            GroupPhase.REMOVED -> return GroupOver.REMOVED
            GroupPhase.FULL -> return GroupOver.FULL
            else -> Unit
        }
        val state = running.connection.state.value as? ConnectionState.Ended ?: return null
        return when (state.why) {
            GroupEnd.LEFT -> null
            GroupEnd.REPLACED -> GroupOver.REPLACED
            GroupEnd.FULL -> GroupOver.FULL
            GroupEnd.REMOVED -> GroupOver.REMOVED
            GroupEnd.EXPIRED -> GroupOver.EXPIRED
            GroupEnd.REFUSED -> GroupOver.LOST
        }
    }

    private fun members(running: Running, now: Long): List<LobbyMember> = running.session.members(now).map {
        val letters = running.session.lettersOf(it.id)
        LobbyMember(
            id = it.id.value,
            name = it.name,
            self = it.id == running.session.self,
            starter = it.id == running.session.starter,
            rowerConnected = it.checks.rowerConnected,
            left = it.leftAtMs != null,
            away = running.session.connection(it, now) != Connection.ONLINE,
            letters = letters?.letters,
            colour = letters?.slot,
        )
    }

    private companion object {
        const val TICK_MS = 100L
        /** The games this version of the app has screens for. */
        val PLAYABLE = setOf("race", "slingshot", "bingo", "tug", "dive", "climb", "command", "knockout")
        /** How often the place is written down during a group, and how long one is worth going back to. */
        const val KEEP_EVERY_MS = 3_000L
        const val KEEP_MS = 6 * 3_600_000L
        /** The website takes no larger workout. */
        const val MAX_DOCUMENT = 128 * 1024
    }
}
