package nl.ergobuddy.ui.race

import nl.ergobuddy.usage.recordStart
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.ergobuddy.core.race.GapTrend
import nl.ergobuddy.core.race.RaceBest
import nl.ergobuddy.core.race.RaceCoach
import nl.ergobuddy.core.race.RaceCue
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceEngine
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceMachine
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceRecorder
import nl.ergobuddy.core.race.RaceRecords
import nl.ergobuddy.core.race.RaceState
import nl.ergobuddy.core.race.RaceStatus
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.race.RaceWire
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.session.displayAvgSplitSec
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.StrokeFreshness
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.ui.game.GameCountdown
import nl.ergobuddy.ui.game.GameDevices
import nl.ergobuddy.ui.workout.ErgLabel
import kotlin.time.TimeSource

/** Where a race is. */
enum class RacePhase { WAITING, COUNTDOWN, RACING, RESULT }

/** What the result screen shows. */
data class RaceResultUi(
    val game: RaceGame,
    val startedAtMs: Long,
    /** The time that counts (the hard legs added up); null for a race that was stopped. */
    val scoredMs: Long?,
    val newRecord: Boolean,
    /** The first time on this course: it is the best there is. */
    val firstTime: Boolean,
    val best: RaceBest?,
    /** Positive = slower than the best before this race, negative = faster. */
    val againstBestMs: Long?,
    /** The time of each stretch (a split per 500 m, the legs of a broken 2k); null for a stopped race. */
    val splitsMs: List<Long>?,
    val avgSplitSec: Int?,
    val avgSpm: Int?,
    val avgHeartRate: Int?,
    val stoppedAtMetres: Int?,
    val saved: Boolean,
    val saveFailed: Boolean,
)

/** Everything the race screens need. */
data class RaceUiState(
    val course: RaceCourse,
    val phase: RacePhase,
    val countdownSec: Int?,
    val race: RaceState,
    val opponent: RaceOpponent,
    val ghostPresent: Boolean,
    /** Metres gained per 10 s on the ghost (negative = lost); null when there is nothing to say. */
    val trendMetresPer10s: Double?,
    val heartRate: Int?,
    val heartRateZone: Int?,
    /** A heart rate source is in use (a strap, or the machine reports one). */
    val hasHeartRate: Boolean,
    val ergLabel: ErgLabel,
    val ergDot: ConnectionDot,
    val hrDot: ConnectionDot?,
    val voiceOn: Boolean,
    val notFound: Boolean,
    val result: RaceResultUi?,
)

/**
 * One race, solo: wires the sources to a [RaceEngine], runs the countdown (10 s, the numbers 3, 2, 1 spoken) and the clock, records the session and
 * shows the result. The race clock is the clock of the samples (the simulated time for the demo rower).
 *
 * A completed race is saved when the user says so, or when the screen is closed (what was rowed is not thrown away by closing the app); a stopped
 * race only when the user says so. Nothing in here is specific to a solo race except the ghost: a group race brings the other rowers' tracks.
 */
class RaceViewModel(
    val course: RaceCourse,
    private val ghost: RaceTrack?,
    private val opponent: RaceOpponent,
    private val bests: Map<String, RaceBest>,
    private val speaker: Speaker,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources,
    private val sessionSink: SessionSink? = null,
    private val zones: HeartRateZones = HeartRateZones(),
    private val tickMs: Long = 100,
    private val countdownMs: Long = 10_000,
    private val notFoundAfterMs: Long = 10_000,
    private val wallClockMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    /** In a group: how long until the shared start (negative once it has passed), null while unknown. Null for a solo race. */
    private val startsInMs: (() -> Long?)? = null,
    /** Counts the start and the end of a game (anonymously, only when the rower said yes). The simulated rower counts nothing. */
    private val usage: nl.ergobuddy.usage.UsageRecorder = nl.ergobuddy.usage.UsageRecorder.None,
    /** Alone or in a group (host or guest); null when a group does not know, then no role is counted. */
    private val usageRole: nl.ergobuddy.usage.UsageRole? = nl.ergobuddy.usage.UsageRole.SOLO,
    /** Times how long a silent machine has been silent; a test gives its virtual time. */
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val voice get() = VoiceTemplates.of(speaker.language)

    private fun count(event: nl.ergobuddy.usage.UsageEvent) { if (devices.demo == null) { if (event == nl.ergobuddy.usage.UsageEvent.GAME_STARTED) usage.recordStart(event, "race", usageRole) else usage.record(event, "race") } }
    private val engine = RaceEngine(course, ghost)
    // the ghost lines are for racing your own best time; a target time and a group do not get them
    private val coach = RaceCoach(course, ghostLines = ghost != null && opponent.kind == RaceOpponent.GHOST)

    /** The own way along the course, for a group race. */
    val track: nl.ergobuddy.core.race.RaceTrack get() = engine.track
    private val recorder = RaceRecorder(course)
    private val trend = GapTrend()
    private val freshness = StrokeFreshness()

    private val devices = GameDevices(
        viewModelScope, sourcesProvider, demoFactory, notFoundAfterMs, notStartedYet = { goMs == null }, timeSource = timeSource, onSample = ::onSample,
    )
    private var hrSum = 0.0
    private var hrN = 0
    private var voiceOn = true
    private val countdown = GameCountdown(startsInMs, countdownMs)
    /** The go on the clock of the source; null until it has passed. */
    private val goMs: Long? get() = countdown.goMs
    private var engineStarted = false
    private var startedAtMs = 0L
    private var record: SessionRecord? = null
    private var game: RaceGame? = null
    private var done = false

    private val _ui = MutableStateFlow(
        RaceUiState(
            course, RacePhase.WAITING, null, engine.tick(0), opponent, ghost != null, null, null, null, false, ErgLabel.DEMO, ConnectionDot.SEARCHING, null, true, false, null,
        ),
    )
    val ui: StateFlow<RaceUiState> = _ui.asStateFlow()
    private val _discarded = MutableStateFlow(false)
    /** The user threw the result away (or left after a stopped race): the screen leaves. */
    val discarded: StateFlow<Boolean> = _discarded.asStateFlow()

    init {
        devices.start()
        viewModelScope.launch {
            devices.state.collect { d -> _ui.update { it.copy(ergLabel = d.ergLabel, ergDot = d.ergDot, hrDot = d.hrDot, notFound = d.notFound) } }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(tickMs)
                if (done) continue
                (devices.sourceNow() ?: 0L.takeIf { countdown.shared })?.let(::step)
            }
        }
    }

    fun retrySearch() = devices.retrySearch()

    fun useDemo() = devices.useDemo()

    /** The app went out of sight or came back: the simulated rower waits (the race does not go on unseen). */
    fun setInForeground(shown: Boolean) = devices.setInForeground(shown)

    /** The own strokes, for the little rower in the lane. */
    val strokeClock = nl.ergobuddy.core.race.StrokeClock()

    /** The clock of the machine now, for the frames of the screen. */
    fun sourceNow(): Long? = devices.sourceNow()

    private fun onSample(ws: WorkoutSample) {
        if (done) return
        strokeClock.onSample(ws.timeMs, ws.strokeCount, ws.spm)
        lookAtCountdown()
        val go = goMs
        if (go != null && ws.timeMs >= go) {
            startEngine(go)
            val state = engine.onSample(ws)
            recorder.onSample(ws, engine)
            val clean = freshness.clean(ws)
            clean.heartRate?.let { hrSum += it; hrN++ }
            if (state.status == RaceStatus.FINISHED) { finish(completed = true); return }
        }
        step(ws.timeMs)
    }

    private fun startEngine(go: Long) {
        if (engineStarted) return
        engineStarted = true
        count(nl.ergobuddy.usage.UsageEvent.GAME_STARTED)
        startedAtMs = wallClockMs()
        engine.start(go)
    }

    /** The number of the countdown now (null once the go is fixed), saying 3, 2 and 1 once each. */
    private fun lookAtCountdown(): Int? {
        val look = countdown.look(devices.countdownClock())
        look.beginsGoInMs?.let { if (voiceOn) speaker.countdownStarts(it) }
        look.say?.let { if (voiceOn) speaker.speak(voice.countdown(it), interrupt = true) }
        return look.left
    }

    /** One look at the clock: counts down (in a group also before the machine sends anything), then starts and ticks the race. */
    private fun step(source: Long) {
        if (done) return
        val left = lookAtCountdown()
        val go = goMs
        if (go == null && left == null) {
            // the go has passed and the machine has not sent anything yet: wait for it
            if (_ui.value.phase == RacePhase.COUNTDOWN) _ui.update { it.copy(phase = RacePhase.WAITING, countdownSec = null) }
            return
        }
        // a silent machine's clock can be behind the go: the game's clock does not go back to before it
        val now = if (go == null) source else maxOf(source, go)
        val phase: RacePhase
        if (go == null) {
            phase = RacePhase.COUNTDOWN
            driveDemo(null)
        } else {
            startEngine(go)
            phase = RacePhase.RACING
        }
        val state = if (engineStarted) engine.tick(now) else engine.tick(0)
        if (engineStarted && state.status == RaceStatus.FINISHED) { finish(completed = true); return }
        if (engineStarted) {
            driveDemo(state)
            trend.add(state.elapsedMs, state.ghostGap?.metres)
            // the coach: what falls due now, one line at most, and nothing while the voice is off
            for (cue in coach.onState(state)) say(cue, interrupt = false)
        }
        publish(state, phase, left)
    }

    /** The simulated rower rows the race at the pace of the ghost (a little faster), at 40 % of that in an easy leg; before the go it paddles. */
    private fun driveDemo(state: RaceState?) {
        val d = devices.demo ?: return
        val racePower = if (ghost != null && ghost.scoredMs != null) {
            val v = course.hardMetres / (ghost.scoredMs!! / 1000.0)
            2.80 * v * v * v * 1.03
        } else DEFAULT_DEMO_W
        d.setEffort(if (state == null) 60.0 else if (state.inEasyLeg) racePower * 0.4 else racePower)
    }

    private fun publish(state: RaceState, phase: RacePhase, countdown: Int?) {
        val hrNow = devices.strapHeartRate() ?: engine.engineState?.live?.heartRate?.toInt()
        _ui.update {
            it.copy(
                phase = phase, countdownSec = countdown, race = state, trendMetresPer10s = trend.metresPer10s(),
                heartRate = hrNow, heartRateZone = hrNow?.let { bpm -> zones.zoneOf(bpm.toDouble()) }, hasHeartRate = hrNow != null, voiceOn = voiceOn,
            )
        }
    }

    /** Says a race cue with the recorded voice (or the device voice for the whole sentence); not when the voice is off. */
    private fun say(cue: RaceCue?, interrupt: Boolean) {
        if (cue == null || !voiceOn) return
        voice.race(cue)?.let { speaker.speak(it, interrupt) }
    }

    // ---- ending

    fun toggleVoice() {
        voiceOn = !voiceOn
        if (!voiceOn) speaker.stop()
        _ui.update { it.copy(voiceOn = voiceOn) }
    }

    /** The rower stops before the end: what was rowed shows as a result that is only kept when they say so. */
    fun stop() {
        if (done) return
        val now = devices.sourceNow() ?: devices.lastSampleMs
        if (goMs == null || !engineStarted) { discard(); return }
        engine.stop(now)
        finish(completed = false)
    }

    private fun finish(completed: Boolean) {
        if (done) return
        done = true
        if (completed) count(nl.ergobuddy.usage.UsageEvent.GAME_FINISHED)
        val run = engine.run()
        val state = engine.tick(devices.sourceNow() ?: devices.lastSampleMs)
        // the finish line is not cut off: only a stopped race silences the coach
        if (!completed) speaker.stop()
        devices.stop()
        val g = RaceGame(
            course = course.id, complete = completed && run.finishMs != null, dataGap = run.dataGap, finishMs = run.finishMs, scoredMs = run.scoredMs,
            legMs = run.legTimesMs, checkpointsMs = run.checkpointsMs.orEmpty(), stoppedDm = if (completed) null else RaceWire.dm(run.courseMetres),
            machineMetres = run.machineMetres, machine = RaceMachine.of(devices.ergKind, devices.ergName), opponent = RaceOpponent(opponent.kind, opponent.timeMs),
        )
        game = g
        val source = RecordingSource.of(devices.demo != null, devices.ergKind, devices.strapUsed, hasHeartRate = hrN > 0)
        record = recorder.build(engine, startedAtMs, source, g)
        val isDemo = source.demo == true
        val newRecord = RaceRecords.isNewBest(bests, g, isDemo)
        val best = bests[course.id]
        val scored = g.scoredMs
        val r = record
        // after the finish line, in its turn: a stopped race says neither, a race with a gap or a demo race is no record
        if (completed && g.complete) {
            say(coach.finish(), interrupt = true)
            say(RaceCoach.record(newRecord), interrupt = false)
        }
        _ui.update {
            it.copy(
                phase = RacePhase.RESULT, race = state, countdownSec = null,
                result = RaceResultUi(
                    game = g, startedAtMs = startedAtMs, scoredMs = scored, newRecord = newRecord, firstTime = newRecord && best == null, best = best,
                    againstBestMs = if (scored != null && best != null) scored - best.scoredMs else null,
                    splitsMs = if (g.complete) (if (course.isBroken) g.legMs else engine.track.splitsMs()) else null,
                    avgSplitSec = r?.displayAvgSplitSec, avgSpm = r?.avgSpm, avgHeartRate = r?.avgHeartRate,
                    stoppedAtMetres = if (!g.complete) kotlin.math.floor(run.courseMetres).toInt() else null, saved = false, saveFailed = false,
                ),
            )
        }
    }

    /** "Opslaan": the race is stored. */
    fun save() {
        val r = record
        val sink = sessionSink
        val ui = _ui.value.result ?: return
        if (ui.saved) return
        if (r == null || sink == null) { _ui.update { s -> s.copy(result = ui.copy(saved = true)) }; return }
        _ui.update { s -> s.copy(result = ui.copy(saved = true)) }
        savingJob = viewModelScope.launch {
            withContext(NonCancellable) {
                storedId = runCatching { sink.save(r) }.getOrNull()
                if (storedId == null) _ui.update { s -> s.result?.let { x -> s.copy(result = x.copy(saved = false, saveFailed = true)) } ?: s }
            }
        }
    }

    private var storedId: Long? = null
    private var savingJob: kotlinx.coroutines.Job? = null

    /** Saves and waits until it is stored (for "Nog een keer!", which starts the next game with this one in the history); the id of the stored game, null when nothing was stored. */
    suspend fun saveNow(): Long? {
        val r = record
        val sink = sessionSink
        val ui = _ui.value.result ?: return null
        // saved already (the "Opslaan" button, or by an earlier press): wait for that save to finish and give its id
        if (ui.saved) { savingJob?.join(); return storedId }
        if (r == null || sink == null) { _ui.update { s -> s.copy(result = ui.copy(saved = true)) }; return null }
        _ui.update { s -> s.copy(result = ui.copy(saved = true)) }
        return withContext(NonCancellable) {
            val id = runCatching { sink.save(r) }.getOrNull()
            storedId = id
            if (id == null) _ui.update { s -> s.result?.let { x -> s.copy(result = x.copy(saved = false, saveFailed = true)) } ?: s }
            id
        }
    }

    /** "Weggooien": nothing is stored. */
    fun discard() {
        done = true
        speaker.stop()
        devices.stop()
        record = null
        _discarded.value = true
    }

    override fun onCleared() {
        // closing the screen is not a decision to throw a completed race away; a stopped race is only kept when the user said so
        val r = record
        val sink = sessionSink
        val saved = _ui.value.result?.saved == true
        if (r != null && sink != null && !saved && game?.complete == true && !_discarded.value) {
            @OptIn(DelicateCoroutinesApi::class)
            GlobalScope.launch(NonCancellable) { runCatching { sink.save(r) } }
        }
        devices.stop()
        speaker.stop()
    }

    private companion object {
        const val DEFAULT_DEMO_W = 200.0
    }
}
