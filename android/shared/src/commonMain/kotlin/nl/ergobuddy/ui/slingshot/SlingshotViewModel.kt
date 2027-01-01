package nl.ergobuddy.ui.slingshot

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
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.slingshot.SlingshotAttempt
import nl.ergobuddy.core.slingshot.SlingshotCoach
import nl.ergobuddy.core.slingshot.SlingshotConfig
import nl.ergobuddy.core.slingshot.SlingshotCue
import nl.ergobuddy.core.slingshot.SlingshotEngine
import nl.ergobuddy.core.slingshot.SlingshotHistory
import nl.ergobuddy.core.slingshot.SlingshotModel
import nl.ergobuddy.core.slingshot.SlingshotPhase
import nl.ergobuddy.core.slingshot.SlingshotPull
import nl.ergobuddy.core.slingshot.SlingshotRecords
import nl.ergobuddy.core.slingshot.SlingshotRecorder
import nl.ergobuddy.core.slingshot.SlingshotState
import nl.ergobuddy.core.slingshot.RoundScore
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

/** Where the game is. */
enum class SlingshotUiPhase { WAITING, COUNTDOWN, PLAYING, RESULT }

/** What the result screen shows. */
data class SlingshotResultUi(
    val attempt: SlingshotAttempt,
    val startedAtMs: Long,
    val newRecord: Boolean,
    val previous: SlingshotAttempt?,
    val best: SlingshotAttempt?,
    val saved: Boolean,
    val saveFailed: Boolean,
)

/** Everything the Slingshot screens need that does not change every frame. */
data class SlingshotUi(
    val phase: SlingshotUiPhase,
    val countdownSec: Int?,
    val state: SlingshotState,
    val heartRate: Int?,
    val heartRateZone: Int?,
    val hasGhost: Boolean,
    /** The distance of the previous attempt in the round that just ended (for "+13 m"); null without. */
    val previousRoundMetres: Int?,
    val ergLabel: ErgLabel,
    val ergDot: ConnectionDot,
    val hrDot: ConnectionDot?,
    val notFound: Boolean,
    val result: SlingshotResultUi?,
    /** Where the heart rate lies on the five zones, 0..1 over the whole bar, for the marker of the tile; null without heart rate. */
    val heartRateBar: Float? = null,
    /** The coach and the countdown are spoken; the round speaker button switches it for this game. */
    val voiceOn: Boolean = true,
)

/**
 * What the screen draws per frame and the view model updates per sample: the pouch, and the shot of the round that just ended. Everything here is touched on
 * the main thread only.
 */
class SlingshotVisual(reduced: Boolean = false) {
    val pull = SlingshotPull(reduced)

    /** The previous attempt, drawn as a ring in the pulling view (words only on the screen: the ring is a hint, not a measurement). */
    var ghost: SlingshotAttempt? = null

    /** The shot of the round that ended last; null before the first. */
    var flight: SlingshotModel.Flight? = null
        private set

    /** The round that ended last (1-based), the source time of its release, and the metres of its shot. */
    var shotRound = 0
        private set
    var releaseMs = 0L
        private set
    var shotMetres = 0
        private set
    /** A group: the others' stones of the shot, as far as they are known. */
    var others: List<GroupStone> = emptyList()

    /** Who left together with the own stone. */
    var inFlight: Set<String> = emptySet()
        private set

    /** A group holds the release until the others' distances are in (or its time is up): now they are. */
    fun launch(nowMs: Long) {
        releaseMs = minOf(releaseMs, nowMs)
        inFlight = others.map { it.id }.toSet()
    }

    var reduced: Boolean = reduced
        set(v) { field = v; pull.reduced = v }

    fun release(round: Int, releaseAtMs: Long, metres: Int) {
        val d = maxOf(1.0, metres.toDouble())
        flight = SlingshotModel.Flight(SlingshotModel.Shot(pull.targetPx, d), reduced)
        shotRound = round; releaseMs = releaseAtMs; shotMetres = metres
        others = emptyList(); inFlight = emptySet()
        pull.reset()
    }
}

/**
 * One game of Slingshot, solo: wires the sources to a [SlingshotEngine], runs the countdown (10 s, the numbers 3, 2, 1 spoken) and the clock, records the
 * session and shows the result. The clock is the clock of the samples (the simulated time for the demo rower). A complete game is saved when the user says
 * so or when the screen is closed; a stopped one only when the user says so. The demo rower rows a steady 150 to 250 W with a stroke every two seconds.
 */
class SlingshotViewModel(
    private val history: SlingshotHistory,
    private val speaker: Speaker,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources,
    private val sessionSink: SessionSink? = null,
    private val zones: HeartRateZones = HeartRateZones(),
    private val tickMs: Long = 100,
    private val countdownMs: Long = 10_000,
    private val notFoundAfterMs: Long = 10_000,
    private val wallClockMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    /** In a group: the figures of each round go there. */
    report: ((round: Int, points: Int, streak: Int, over: Boolean) -> Unit)? = null,
    /** In a group: how long until the shared start (negative once it has passed), null while unknown. */
    private val startsInMs: (() -> Long?)? = null,
    /** In a group: how long the release waits at most for the others' distances. */
    private val releaseHoldMs: Long = 0,
    /** Counts the start and the end of a game (anonymously, only when the rower said yes). The simulated rower counts nothing. */
    private val usage: nl.ergobuddy.usage.UsageRecorder = nl.ergobuddy.usage.UsageRecorder.None,
    /** Alone or in a group (host or guest); null when a group does not know, then no role is counted. */
    private val usageRole: nl.ergobuddy.usage.UsageRole? = nl.ergobuddy.usage.UsageRole.SOLO,
    /** Times how long a silent machine has been silent; a test gives its virtual time. */
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val voice get() = VoiceTemplates.of(speaker.language)

    private fun count(event: nl.ergobuddy.usage.UsageEvent) { if (devices.demo == null) { if (event == nl.ergobuddy.usage.UsageEvent.GAME_STARTED) usage.recordStart(event, "slingshot", usageRole) else usage.record(event, "slingshot") } }
    private val engine = SlingshotEngine(history.previous, report = report)
    private val coach = SlingshotCoach(releaseHoldMs = releaseHoldMs)
    private val recorder = SlingshotRecorder()
    private val freshness = StrokeFreshness()
    val visual = SlingshotVisual()

    private val devices = GameDevices(viewModelScope, sourcesProvider, demoFactory, notFoundAfterMs, notStartedYet = { goMs == null }, timeSource = timeSource, onSample = ::onSample)
    private val countdown = GameCountdown(startsInMs, countdownMs)
    /** The go on the clock of the source; null until it has passed. */
    private val goMs: Long? get() = countdown.goMs
    private var engineStarted = false
    private var startedAtMs = 0L
    private var record: SessionRecord? = null
    private var attempt: SlingshotAttempt? = null
    private var done = false

    private val _ui = MutableStateFlow(
        SlingshotUi(
            SlingshotUiPhase.WAITING, null, engine.state(0), null, null, history.previous != null, null, ErgLabel.DEMO, ConnectionDot.SEARCHING, null, false, null,
        ),
    )
    val ui: StateFlow<SlingshotUi> = _ui.asStateFlow()
    private val _discarded = MutableStateFlow(false)

    /** The user threw the result away (or left before the start): the screen leaves. */
    val discarded: StateFlow<Boolean> = _discarded.asStateFlow()

    init {
        visual.ghost = history.previous
        devices.start()
        viewModelScope.launch { devices.state.collect { d -> _ui.update { it.copy(ergLabel = d.ergLabel, ergDot = d.ergDot, hrDot = d.hrDot, notFound = d.notFound) } } }
        viewModelScope.launch {
            while (isActive) {
                delay(tickMs)
                if (done) continue
                (devices.sourceNow() ?: 0L.takeIf { countdown.shared })?.let(::step)
            }
        }
    }

    /** The clock of the source now, for the frames of the screen. */
    fun sourceNow(): Long? = devices.sourceNow()

    /** The start of the first round on the clock of the source; null before the countdown has started. */
    fun startMs(): Long? = goMs

    private var voiceOn = true

    /** The round speaker button: the coach and the countdown are silenced (or spoken again) for this game, and what is being said stops at once. */
    fun toggleVoice() {
        voiceOn = !voiceOn
        if (!voiceOn) speaker.stop()
        _ui.update { it.copy(voiceOn = voiceOn) }
    }

    private fun say(utterance: nl.ergobuddy.core.voice.Utterance, interrupt: Boolean) { if (voiceOn) speaker.speak(utterance, interrupt) }

    fun retrySearch() = devices.retrySearch()
    fun useDemo() = devices.useDemo()
    fun setInForeground(shown: Boolean) = devices.setInForeground(shown)

    private fun onSample(ws: WorkoutSample) {
        if (done) return
        lookAtCountdown()
        val go = goMs
        if (go != null && ws.timeMs >= go) {
            startEngine(go)
            val before = engine.state(ws.timeMs).total
            val update = engine.onSample(ws)
            recorder.onSample(ws, ws.timeMs - go, update.state.phase == SlingshotPhase.PULLING)
            var k = before
            for (c in update.credits) { visual.pull.onStroke(c.timeMs, k, c.watts); if (c.counted) k += c.watts }
            roundsEnded(update.roundsEnded)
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

    private fun roundsEnded(ended: List<RoundScore>) {
        val go = goMs ?: return
        for (r in ended) {
            visual.release(r.round, go + (r.round - 1) * SlingshotConfig.CYCLE_MS + SlingshotConfig.ROUND_MS + releaseHoldMs, r.metres)
        }
    }

    /** The number of the countdown now (null once the go is fixed), saying 3, 2 and 1 once each. */
    private fun lookAtCountdown(): Int? {
        val look = countdown.look(devices.countdownClock())
        look.beginsGoInMs?.let { if (voiceOn) speaker.countdownStarts(it, listOf(voice.slingshot(SlingshotCue.ROUND_START))) }
        look.say?.let { say(voice.countdown(it), interrupt = true) }
        return look.left
    }

    private fun step(source: Long) {
        if (done) return
        val left = lookAtCountdown()
        val go = goMs
        if (go == null && left == null) {
            // the go has passed and the machine has not sent anything yet: wait for it
            if (_ui.value.phase == SlingshotUiPhase.COUNTDOWN) _ui.update { it.copy(phase = SlingshotUiPhase.WAITING, countdownSec = null) }
            return
        }
        // a silent machine's clock can be behind the go: the game's clock does not go back to before it
        val now = if (go == null) source else maxOf(source, go)
        var phase = SlingshotUiPhase.PLAYING
        if (go == null) {
            phase = SlingshotUiPhase.COUNTDOWN
            driveDemo(false)
        } else {
            startEngine(go)
        }
        val update = if (engineStarted) engine.tick(now) else null
        if (update != null) {
            roundsEnded(update.roundsEnded)
            driveDemo(update.state.phase == SlingshotPhase.PULLING)
            // the coach: one line at a time, late ones skipped; the countdown above is not touched
            for (cue in coach.onState(update.state, now)) say(voice.slingshot(cue), interrupt = false)
        }
        val state = update?.state ?: engine.state(0)
        // the result waits for the last shot to land and for the closing line to be spoken (a far shot lands later); the coach says it right after the landing
        val lastMetres = state.finished.lastOrNull()?.metres ?: 0
        val finishAfter = maxOf(FINISH_SHOWN_MS, SlingshotCoach.landingMs(lastMetres) + SlingshotCoach.AFTER_LANDING_MS + releaseHoldMs + DONE_SPEECH_MS)
        if (state.phase == SlingshotPhase.FINISHED && engineStarted && state.msInPhase >= finishAfter) { finish(completed = true); return }
        val hrNow = devices.strapHeartRate() ?: state.heartRate
        val previous = history.previous
        val prevRound = previous?.rounds?.getOrNull(visual.shotRound - 1)?.metres
        _ui.update {
            it.copy(
                phase = phase, countdownSec = left, state = state, heartRate = hrNow, heartRateZone = hrNow?.let { bpm -> zones.zoneOf(bpm.toDouble()) },
                previousRoundMetres = prevRound, heartRateBar = hrNow?.let(::barPosition),
            )
        }
    }

    /** The place of [bpm] on a bar of the five zones of equal width: the zone plus the share of the heart rate within it. */
    private fun barPosition(bpm: Int): Float {
        val zone = zones.zoneOf(bpm)
        val upper = zones.upperBound(zone) ?: zones.maxHr
        val lower = if (zone == 1) maxOf(0, upper - 40) else zones.lowerBound(zone)
        val within = ((bpm - lower).toFloat() / (upper - lower).coerceAtLeast(1)).coerceIn(0f, 1f)
        return ((zone - 1) + within) / 5f
    }

    /** The simulated rower rows hard in a round and paddles in the rest and the countdown. */
    private fun driveDemo(pulling: Boolean) {
        devices.demo?.setEffort(if (pulling) DEMO_PULL_W else 60.0)
    }

    // ---- ending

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
        val now = devices.sourceNow() ?: devices.lastSampleMs
        // the closing line of a complete game is not cut off; a stopped game is silent
        if (!completed) speaker.stop()
        devices.stop()
        val demo = devices.demo != null
        val a = engine.attempt(demo).copy(machine = nl.ergobuddy.core.race.RaceMachine.of(devices.ergKind, devices.ergName))
        attempt = a
        val source = RecordingSource.of(demo, devices.ergKind, devices.strapUsed, hasHeartRate = a.rounds.isNotEmpty())
        val duration = ((now - (goMs ?: now)) / 1000).toInt().coerceAtLeast(0)
        record = recorder.build(a, startedAtMs, duration, source)
        val newRecord = completed && SlingshotRecords.isNewBest(a, history.best)
        _ui.update {
            it.copy(
                phase = SlingshotUiPhase.RESULT, countdownSec = null,
                result = SlingshotResultUi(a, startedAtMs, newRecord, history.previous, history.best, saved = false, saveFailed = false),
            )
        }
    }

    /** "Opslaan": the game is stored. */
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
        // closing the screen is not a decision to throw a complete game away; a stopped one is only kept when the user said so
        val r = record
        val sink = sessionSink
        val saved = _ui.value.result?.saved == true
        if (r != null && sink != null && !saved && attempt?.complete == true && !_discarded.value) {
            @OptIn(DelicateCoroutinesApi::class)
            GlobalScope.launch(NonCancellable) { runCatching { sink.save(r) } }
        }
        devices.stop()
        speaker.stop()
    }

    private companion object {
        const val DEMO_PULL_W = 200.0

        /** The last shot flies and lands before the final result comes. */
        const val FINISH_SHOWN_MS = 6_000L

        /** About how long the closing line takes to say. */
        const val DONE_SPEECH_MS = 3_000L
    }
}
