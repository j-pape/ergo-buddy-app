package nl.ergobuddy.ui.bingo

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
import nl.ergobuddy.core.bingo.BingoAttempt
import nl.ergobuddy.core.bingo.BingoEngine
import nl.ergobuddy.core.bingo.BingoHistory
import nl.ergobuddy.core.bingo.BingoPhase
import nl.ergobuddy.core.bingo.BingoRecorder
import nl.ergobuddy.core.bingo.BingoRecords
import nl.ergobuddy.core.bingo.BingoState
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.BingoTarget
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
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
import kotlin.math.pow
import kotlin.time.TimeSource

enum class BingoUiPhase { WAITING, COUNTDOWN, PLAYING, RESULT }

data class BingoResultUi(
    val attempt: BingoAttempt,
    val startedAtMs: Long,
    val newRecord: Boolean,
    val previous: BingoAttempt?,
    val best: BingoAttempt?,
    val saved: Boolean,
    val saveFailed: Boolean,
)

/** The last bingo and the row that was broken, for the flash on the round screen. [seq] counts them so that the screen can tell a new one from an old one. */
data class BingoFlash(val seq: Int, val bingo: Boolean, val points: Int, val streak: Int, val brokenFrom: Int, val atMs: Long = 0)

data class BingoUi(
    val phase: BingoUiPhase,
    val countdownSec: Int?,
    val state: BingoState,
    val level: BingoLevel,
    val heartRate: Int?,
    val heartRateZone: Int?,
    val heartRateBar: Float?,
    val ergLabel: ErgLabel,
    val ergDot: ConnectionDot,
    val hrDot: ConnectionDot?,
    val notFound: Boolean,
    val flash: BingoFlash?,
    /** The points of the round that just ended and the total, for the first seconds of the rest. */
    val lastRoundPoints: Int,
    val totalPoints: Int,
    val result: BingoResultUi?,
    /** The three pictures "Zo werkt Bingo" in the first countdown: for who has not played Bingo before. */
    val explain: Boolean = false,
    /** The coach and the countdown are spoken; the round speaker button switches it for this game. */
    val voiceOn: Boolean = true,
)

/**
 * One game of Bingo, solo: like the Slingshot view model, with the targets of [BingoEngine.soloTargets] (a seed of the rower's own), the spoken countdown 3, 2, 1
 * (the existing lines), the clock of the samples and the result. The demo rower rows exactly the target, so that the screens can be seen with hits.
 */
class BingoViewModel(
    private val level: BingoLevel,
    private val history: BingoHistory,
    private val speaker: Speaker,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources,
    private val sessionSink: SessionSink? = null,
    private val zones: HeartRateZones = HeartRateZones(),
    private val tickMs: Long = 100,
    private val countdownMs: Long = 10_000,
    private val notFoundAfterMs: Long = 10_000,
    private val wallClockMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    private val explain: Boolean = false,
    /** A group: its targets (the same on every phone), the own figures to the others, and the time to the common start. */
    private val groupTargets: (() -> List<BingoTarget>?)? = null,
    private val report: ((round: Int, points: Int, streak: Int, over: Boolean) -> Unit)? = null,
    private val startsInMs: (() -> Long?)? = null,
    /** Counts the start and the end of a game (anonymously, only when the rower said yes). The simulated rower counts nothing. */
    private val usage: nl.ergobuddy.usage.UsageRecorder = nl.ergobuddy.usage.UsageRecorder.None,
    /** Alone or in a group (host or guest); null when a group does not know, then no role is counted. */
    private val usageRole: nl.ergobuddy.usage.UsageRole? = nl.ergobuddy.usage.UsageRole.SOLO,
    /** Times how long a silent machine has been silent; a test gives its virtual time. */
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val voice get() = VoiceTemplates.of(speaker.language)

    private fun count(event: nl.ergobuddy.usage.UsageEvent) { if (devices.demo == null) { if (event == nl.ergobuddy.usage.UsageEvent.GAME_STARTED) usage.recordStart(event, "bingo", usageRole) else usage.record(event, "bingo") } }
    var targets = groupTargets?.invoke() ?: BingoEngine.soloTargets(level, wallClockMs())
        private set
    private var engine = newEngine()
    private val coach = nl.ergobuddy.core.bingo.BingoCoach()
    private fun newEngine() = BingoEngine(level, targets, if (groupTargets == null) history.previous else null, report)
    private val recorder = BingoRecorder()
    private val freshness = StrokeFreshness()

    private val devices = GameDevices(viewModelScope, sourcesProvider, demoFactory, notFoundAfterMs, notStartedYet = { goMs == null }, timeSource = timeSource, onSample = ::onSample)
    private val countdown = GameCountdown(startsInMs, countdownMs)
    /** The go on the clock of the source; null until it has passed. */
    private val goMs: Long? get() = countdown.goMs
    private var engineStarted = false
    private var startedAtMs = 0L
    private var record: SessionRecord? = null
    private var attempt: BingoAttempt? = null
    private var done = false
    private var flashSeq = 0
    private var flash: BingoFlash? = null
    private var lastStreak = 0

    private val _ui = MutableStateFlow(
        BingoUi(BingoUiPhase.WAITING, null, engine.state(0), level, null, null, null, ErgLabel.DEMO, ConnectionDot.SEARCHING, null, false, null, 0, 0, null, explain),
    )
    val ui: StateFlow<BingoUi> = _ui.asStateFlow()
    private val _discarded = MutableStateFlow(false)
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

    fun sourceNow(): Long? = devices.sourceNow()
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
            val update = engine.onSample(ws)
            recorder.onSample(ws, ws.timeMs - go, update.state.phase == BingoPhase.ROUND)
            // a line of the clock that is due goes before "Bingo!"
            for (cue in coach.onState(update.state, ws.timeMs)) say(voice.bingo(cue), interrupt = false)
            for (j in update.judged) {
                if (j.hit) for (cue in coach.onHit(update.state.streak, 0, ws.timeMs)) say(voice.bingo(cue), interrupt = false)
                if (j.hit) { flashSeq++; flash = BingoFlash(flashSeq, true, update.state.streak, update.state.streak, 0, ws.timeMs) }
                else if (lastStreak >= 2) { flashSeq++; flash = BingoFlash(flashSeq, false, 0, 0, lastStreak, ws.timeMs) }
                lastStreak = update.state.streak
            }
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
        if (!engineStarted && groupTargets != null) {
            // until the group has a start there is nothing to aim for; a cancelled and new start draws again
            val drawn = groupTargets.invoke() ?: return null
            if (drawn != targets) { targets = drawn; engine = newEngine(); countdown.reset() }
        }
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
            if (_ui.value.phase == BingoUiPhase.COUNTDOWN) _ui.update { it.copy(phase = BingoUiPhase.WAITING, countdownSec = null) }
            return
        }
        // a silent machine's clock can be behind the go: the game's clock does not go back to before it
        val now = if (go == null) source else maxOf(source, go)
        var phase = BingoUiPhase.PLAYING
        if (go == null) phase = BingoUiPhase.COUNTDOWN else startEngine(go)
        val update = if (engineStarted) engine.tick(now) else null
        val state = update?.state ?: engine.state(0)
        // the coach's clock lines: one at a time, late ones skipped; the countdown above is not touched
        if (update != null) for (cue in coach.onState(state, now)) say(voice.bingo(cue), interrupt = false)
        // the demo rower rows the target of the moment, so that the screens show hits
        val aim = state.target ?: targets.last()
        // the demo rower hits for eight seconds and misses for four, so that the arrow and the words can be seen as well
        val missing = go != null && ((now - go) / 4000) % 3 == 2L
        devices.demo?.setEffort(wattsFor(aim.splitSec + if (missing) 5 else 0), (aim.spm - if (missing) 3 else 0).toDouble())
        if (state.phase == BingoPhase.FINISHED && engineStarted) { finish(completed = true); return }
        val hrNow = devices.strapHeartRate() ?: state.heartRate
        val rounds = state.finished
        _ui.update {
            it.copy(
                phase = phase, countdownSec = left, state = state, heartRate = hrNow, heartRateZone = hrNow?.let { bpm -> zones.zoneOf(bpm.toDouble()) },
                heartRateBar = hrNow?.let(::barPosition), flash = flash, lastRoundPoints = rounds.lastOrNull()?.points ?: 0, totalPoints = rounds.sumOf { r -> r.points },
            )
        }
    }

    private fun wattsFor(split: Int): Double = 2.80 / (split / 500.0).pow(3.0)

    private fun barPosition(bpm: Int): Float {
        val zone = zones.zoneOf(bpm)
        val upper = zones.upperBound(zone) ?: zones.maxHr
        val lower = if (zone == 1) maxOf(0, upper - 40) else zones.lowerBound(zone)
        val within = ((bpm - lower).toFloat() / (upper - lower).coerceAtLeast(1)).coerceIn(0f, 1f)
        return ((zone - 1) + within) / 5f
    }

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
        val a = engine.attempt(demo)
        attempt = a
        val source = RecordingSource.of(demo, devices.ergKind, devices.strapUsed, hasHeartRate = a.rounds.isNotEmpty())
        val duration = ((now - (goMs ?: now)) / 1000).toInt().coerceAtLeast(0)
        record = recorder.build(a, startedAtMs, duration, source)
        val newRecord = completed && BingoRecords.countsAsRecord(a) && a.points > (history.best?.points ?: -1)
        _ui.update {
            it.copy(
                phase = BingoUiPhase.RESULT, countdownSec = null,
                result = BingoResultUi(a, startedAtMs, newRecord, history.previous, history.best, saved = false, saveFailed = false),
            )
        }
    }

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

    fun discard() {
        done = true
        speaker.stop()
        devices.stop()
        record = null
        _discarded.value = true
    }

    override fun onCleared() {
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
}
