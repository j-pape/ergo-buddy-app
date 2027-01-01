package nl.ergobuddy.ui.game.frame

import nl.ergobuddy.usage.recordStart
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.EffortMeter
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRecorder
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.voice.Utterance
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

/** Where a game of the frame is. */
enum class FramePhase { WAITING, COUNTDOWN, PLAYING, RESULT }

/** What the result screen shows. */
data class FrameResult(
    val outcome: GameOutcome,
    val startedAtMs: Long,
    val newRecord: Boolean,
    val previous: GameOutcome?,
    val best: GameOutcome?,
    val saved: Boolean,
    val saveFailed: Boolean,
)

/** Everything the screen of a game of the frame needs that is not drawn per frame by the scene itself. Updated about ten times a second. */
data class FrameUi(
    val phase: FramePhase = FramePhase.WAITING,
    val countdownSec: Int? = null,
    /** Milliseconds since the start of the game; 0 before it. */
    val elapsedMs: Long = 0,
    val leftMs: Long = 0,
    val effort: Effort = Effort(null, null, null, 0, false),
    val spm: Int? = null,
    val heartRate: Int? = null,
    val heartRateZone: Int? = null,
    /** Where the heart rate lies on the five zones, 0..1 over the whole bar; null without heart rate. */
    val heartRateBar: Float? = null,
    /** Split per 500 m of the smoothed effort, in seconds, and that effort in watts; null without data. */
    val splitSec: Int? = null,
    val watts: Int? = null,
    val ergLabel: ErgLabel = ErgLabel.DEMO,
    val ergDot: ConnectionDot = ConnectionDot.SEARCHING,
    val hrDot: ConnectionDot? = null,
    val notFound: Boolean = false,
    val voiceOn: Boolean = true,
    val result: FrameResult? = null,
)

/**
 * One game of the shared frame, solo or as the screen of a group: wires the sources to the effort meter and the [GameRun], runs the countdown (10 s, 3, 2, 1
 * spoken) and the clock, records the session and shows the result. The clock is the clock of the samples (the simulated time for the demo rower). A complete
 * game is saved when the user says so or when the screen is closed; a stopped one only when the user says so.
 *
 * In a group, [startsInMs] gives the shared start, [onTick] the figures of the moment (about ten times a second) and [onEnd] the outcome once.
 */
class SoloGameViewModel(
    val def: SoloGameDef,
    build: GameBuild,
    history: GameHistory,
    ftp: FtpBasis,
    private val speaker: Speaker,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources,
    private val sessionSink: SessionSink? = null,
    private val zones: HeartRateZones = HeartRateZones(),
    private val tickMs: Long = 100,
    private val countdownMs: Long = 10_000,
    private val notFoundAfterMs: Long = 10_000,
    private val wallClockMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    private val startsInMs: (() -> Long?)? = null,
    private val onTick: ((elapsedMs: Long, run: GameRun, effort: Effort) -> Unit)? = null,
    private val onEnd: ((GameOutcome) -> Unit)? = null,
    option: String? = null,
    seed: Long? = null,
    /** Counts the start and the end of a game (anonymously, only when the rower said yes). The simulated rower counts nothing. */
    private val usage: nl.ergobuddy.usage.UsageRecorder = nl.ergobuddy.usage.UsageRecorder.None,
    /** Alone or in a group (host or guest); null when a group does not know, then no role is counted. */
    private val usageRole: nl.ergobuddy.usage.UsageRole? = nl.ergobuddy.usage.UsageRole.SOLO,
    /** Times how long a silent machine has been silent; a test gives its virtual time. */
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val voice get() = VoiceTemplates.of(speaker.language)

    private fun count(event: nl.ergobuddy.usage.UsageEvent) { if (devices.demo == null) { if (event == nl.ergobuddy.usage.UsageEvent.GAME_STARTED) usage.recordStart(event, def.id, usageRole) else usage.record(event, def.id) } }
    private val spec = def.spec
    private val historyNow = history

    /** The engine of this run; the scene reads it. */
    val run: GameRun = build.create(GameStart(ftp, history, option, seed))
    private val meter = EffortMeter(ftp, def.smoothing)
    private val recorder = GameRecorder()
    private val freshness = StrokeFreshness()
    private val devices = GameDevices(viewModelScope, sourcesProvider, demoFactory, notFoundAfterMs, notStartedYet = { goMs == null }, timeSource = timeSource, onSample = ::onSample)

    private val countdown = GameCountdown(startsInMs, countdownMs)
    /** The go on the clock of the source; null until it has passed. */
    private val goMs: Long? get() = countdown.goMs
    private var started = false
    private var startedAtMs = 0L
    private var endedAt: Long? = null
    private var spm: Int? = null
    private var hr: Int? = null
    private var sawHeartRate = false
    private var record: SessionRecord? = null
    private var outcome: GameOutcome? = null
    private var done = false
    private var voiceOn = true

    private val _ui = MutableStateFlow(FrameUi(effort = meter.effort(0)))
    val ui: StateFlow<FrameUi> = _ui.asStateFlow()
    private val _discarded = MutableStateFlow(false)

    /** The user threw the result away (or left before the start): the screen leaves. */
    val discarded: StateFlow<Boolean> = _discarded.asStateFlow()

    init {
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

    /** The clock of the source now, for the frames of the scene. */
    fun sourceNow(): Long? = devices.sourceNow()

    /** The start of the game on the clock of the source; null before the countdown has started. */
    fun startMs(): Long? = goMs

    /** The effort now, for the frames of the scene. */
    fun effortNow(): Effort = meter.effort(devices.sourceNow() ?: devices.lastSampleMs)

    fun toggleVoice() {
        voiceOn = !voiceOn
        if (!voiceOn) speaker.stop()
        _ui.update { it.copy(voiceOn = voiceOn) }
    }

    private fun say(u: Utterance, interrupt: Boolean) { if (voiceOn) speaker.speak(u, interrupt) }

    fun retrySearch() = devices.retrySearch()
    fun useDemo() = devices.useDemo()
    fun setInForeground(shown: Boolean) = devices.setInForeground(shown)

    private fun onSample(raw: WorkoutSample) {
        if (done) return
        val ws = freshness.clean(raw)
        // a stroke rate that has gone stale comes back as null: the screen shows a dash
        spm = ws.spm?.let { kotlin.math.round(it).toInt() }
        ws.heartRate?.let { hr = kotlin.math.round(it).toInt(); sawHeartRate = true }
        meter.onSample(ws)
        lookAtCountdown()
        val go = goMs
        if (go != null && ws.timeMs >= go) {
            begin()
            recorder.onSample(ws, ws.timeMs - go)
        }
        step(ws.timeMs)
    }

    private fun begin() {
        if (started) return
        started = true
        startedAtMs = wallClockMs()
        count(nl.ergobuddy.usage.UsageEvent.GAME_STARTED)
    }

    /** The number of the countdown now (null once the go is fixed), saying 3, 2 and 1 once each. */
    private fun lookAtCountdown(): Int? {
        val look = countdown.look(devices.countdownClock())
        look.beginsGoInMs?.let { if (voiceOn) speaker.countdownStarts(it) }
        look.say?.let { say(voice.countdown(it), interrupt = true) }
        return look.left
    }

    private fun step(source: Long) {
        if (done) return
        val left = lookAtCountdown()
        val go = goMs
        if (go == null && left == null) {
            // the go has passed and the machine has not sent anything yet: wait for it
            if (_ui.value.phase == FramePhase.COUNTDOWN) _ui.update { it.copy(phase = FramePhase.WAITING, countdownSec = null) }
            return
        }
        // a silent machine's clock can be behind the go: the game's clock does not go back to before it
        val now = if (go == null) source else maxOf(source, go)
        var phase = FramePhase.PLAYING
        if (go == null) {
            phase = FramePhase.COUNTDOWN
            devices.demo?.setEffort(DEMO_REST_W)
        } else begin()
        val elapsed = if (go == null) 0L else now - go
        val effort = meter.effort(now)
        if (go != null) {
            run.update(elapsed, effort)
            for (u in run.spoken(voice)) say(u, interrupt = run.interruptsSpeech)
            devices.demo?.setEffort(demoWatts(elapsed), run.demoSpm(elapsed))
            onTick?.invoke(elapsed, run, effort)
            if (endedAt == null && (run.over || elapsed >= run.durationMs)) endedAt = now
            val end = endedAt
            if (end != null && now - end >= run.endHoldMs) { finish(completed = true); return }
        }
        val hrNow = devices.strapHeartRate()?.also { sawHeartRate = true } ?: hr
        _ui.update {
            it.copy(
                phase = phase, countdownSec = left, elapsedMs = elapsed, leftMs = (run.durationMs - elapsed).coerceAtLeast(0L), effort = effort, spm = spm,
                heartRate = hrNow, heartRateZone = hrNow?.let { bpm -> zones.zoneOf(bpm.toDouble()) }, heartRateBar = hrNow?.let(::barPosition),
                splitSec = effort.watts?.let { w -> Pace.splitSec(w) }, watts = effort.watts?.let { w -> kotlin.math.round(w).toInt() },
            )
        }
    }

    private fun demoWatts(elapsed: Long): Double = meterFtp() * run.demoEffortPercent(elapsed) / 100.0
    private fun meterFtp(): Int = meter.ftp.watts

    /** The place of [bpm] on a bar of the five zones of equal width: the zone plus the share of the heart rate within it. */
    private fun barPosition(bpm: Int): Float {
        val zone = zones.zoneOf(bpm)
        val upper = zones.upperBound(zone) ?: zones.maxHr
        val lower = if (zone == 1) maxOf(0, upper - 40) else zones.lowerBound(zone)
        val within = ((bpm - lower).toFloat() / (upper - lower).coerceAtLeast(1)).coerceIn(0f, 1f)
        return ((zone - 1) + within) / 5f
    }

    // ---- ending

    /** The rower stops before the end: what was rowed shows as a result that is only kept when they say so. */
    fun stop() {
        if (done) return
        if (goMs == null || !started) { discard(); return }
        finish(completed = false)
    }

    private fun finish(completed: Boolean) {
        if (done) return
        done = true
        if (completed && started) count(nl.ergobuddy.usage.UsageEvent.GAME_FINISHED)
        val now = devices.sourceNow() ?: devices.lastSampleMs
        if (!completed) speaker.stop()
        devices.stop()
        val demo = devices.demo != null
        val o = run.outcome(completed).copy(demo = demo)
        outcome = o
        val source = RecordingSource.of(demo, devices.ergKind, devices.strapUsed, hasHeartRate = sawHeartRate)
        val duration = ((now - (goMs ?: now)) / 1000).toInt().coerceAtLeast(0)
        record = recorder.build(spec, o, startedAtMs, duration, source)
        val newRecord = completed && GameHistory.isNewBest(o, historyNow.best, spec)
        onEnd?.invoke(o)
        _ui.update {
            it.copy(phase = FramePhase.RESULT, countdownSec = null, result = FrameResult(o, startedAtMs, newRecord, historyNow.previous, historyNow.best, saved = false, saveFailed = false))
        }
    }

    /** "Opslaan": the game is stored. */
    fun save() {
        val r = record
        val sink = sessionSink
        val res = _ui.value.result ?: return
        if (res.saved) return
        _ui.update { s -> s.copy(result = res.copy(saved = true)) }
        if (r == null || sink == null) return
        savingJob = viewModelScope.launch {
            withContext(NonCancellable) {
                storedId = runCatching { sink.save(r) }.getOrNull()
                if (storedId == null) _ui.update { s -> s.result?.let { x -> s.copy(result = x.copy(saved = false, saveFailed = true)) } ?: s }
            }
        }
    }

    private var storedId: Long? = null
    private var savingJob: Job? = null

    /** Saves and waits until it is stored (for "Nog een keer!", which starts the next game with this one in the history); the id of the stored game, null when nothing was stored. */
    suspend fun saveNow(): Long? {
        val r = record
        val sink = sessionSink
        val res = _ui.value.result ?: return null
        if (res.saved) { savingJob?.join(); return storedId }
        _ui.update { s -> s.copy(result = res.copy(saved = true)) }
        if (r == null || sink == null) return null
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
        if (r != null && sink != null && !saved && outcome?.complete == true && !_discarded.value) {
            @OptIn(DelicateCoroutinesApi::class)
            GlobalScope.launch(NonCancellable) { runCatching { sink.save(r) } }
        }
        devices.stop()
        speaker.stop()
    }

    private companion object {
        /** What the simulated rower paddles at before the start. */
        const val DEMO_REST_W = 60.0
    }
}
