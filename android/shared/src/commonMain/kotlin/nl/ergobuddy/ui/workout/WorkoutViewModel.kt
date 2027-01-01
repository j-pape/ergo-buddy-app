package nl.ergobuddy.ui.workout

import nl.ergobuddy.usage.recordStart
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.erg.ErgometerSource
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.celebration.CelebrationKind
import nl.ergobuddy.core.celebration.CelebrationPicker
import nl.ergobuddy.core.workout.StrokeFreshness
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.ergobuddy.core.motivation.MotivationConfig
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.ramp.RampPhase
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.ramp.RampCue
import nl.ergobuddy.core.ramp.RampDemo
import nl.ergobuddy.core.ramp.RampEndReason
import nl.ergobuddy.core.ramp.RampResult
import nl.ergobuddy.core.ramp.RampTestRunner
import nl.ergobuddy.core.workout.EngineRunner
import nl.ergobuddy.core.workout.WorkoutRunner
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionRecorder
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.sim.EffortPreset
import nl.ergobuddy.core.sim.effortPowerFor
import nl.ergobuddy.core.sim.effortSpmFor
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.BlockResult
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.toWorkoutSample
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.erg.toDot
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.core.ble.HeartRateMerger
import nl.ergobuddy.core.erg.ErgDeviceKind
import nl.ergobuddy.erg.ErgEvent
import nl.ergobuddy.speech.Speaker
import kotlin.time.Clock
import kotlin.time.TimeSource

/** What is stored with a session besides the measurements: the library workout it came from and the FTP its targets were resolved with. */
data class SessionInfo(val workoutId: String? = null, val ftp: EffectiveFtp? = null)

/** Result of a workout (or the part done before stopping). */
data class WorkoutSummary(
    val workout: Workout,
    val completed: Boolean,
    val totalMs: Long,
    val avgPowerW: Double?,
    val avgHeartRate: Double?,
    val blockResults: List<BlockResult>,
    /** FTP from a valid FTP test in this workout (average of the test block x 0.95); null otherwise. The summary offers it for the profile. */
    val ftpCandidateW: Int? = null,
    /** The ramp test's result with its reasons; null for other workouts. */
    val rampResult: RampResult? = null,
    val rampEndReason: RampEndReason? = null,
    /** Metres of the whole session, computed from watts; null without power. */
    val distanceM: Int? = null,
    /** The session as stored (with its samples): what the images to share are made of; null when nothing was rowed. */
    val record: nl.ergobuddy.core.session.SessionRecord? = null,
    /** Which workout this was; tells whether its names are built-in content. */
    val workoutId: String? = null,
)

/** One picker for the whole app run, so a celebration never repeats back to back across workouts. */
val SharedCelebrationPicker = CelebrationPicker()

/**
 * Wires the demo ergometer to the engines and the UI: samples feed the [WorkoutEngine], a ticker keeps the countdown smooth between samples,
 * the [MotivationEngine] turns states into spoken messages. In automatic mode the demo rower follows the target of the current block;
 * the debug panel takes manual control. Engine time is the source's clock (simulated time for the demo, so time acceleration just works).
 */
class WorkoutViewModel(
    private val workout: Workout,
    private val speaker: Speaker,
    private val sourcesProvider: suspend (CoroutineScope) -> WorkoutSources = { scope -> DemoErgometerSource.live(scope).let { WorkoutSources(it, null, it) } },
    private val tickMs: Long = 250,
    /** Where the finished (or stopped) session is stored; null (demo, tests) = not stored. */
    private val sessionSink: SessionSink? = null,
    /** Library id and FTP the workout was resolved with, stored with the session. */
    private val sessionInfo: SessionInfo = SessionInfo(),
    private val wallClockMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** Heart rate zones of the user for the thermometer. */
    zones: HeartRateZones = HeartRateZones(),
    /** How long a real device may stay unconnected before the "niet gevonden" banner shows. */
    private val notFoundAfterMs: Long = 10_000,
    private val demoFactory: (CoroutineScope) -> DemoErgometerSource = { DemoErgometerSource.live(it) },
    /** What runs the workout: the engine for a fixed workout (default) or the ramp test. */
    private val runner: WorkoutRunner = EngineRunner(workout, sessionInfo.workoutId, sessionInfo.ftp),
    /** Picks the celebration of a completed workout; the default is shared, so the same one never plays twice in a row within a run of the app. */
    private val celebrationPicker: CelebrationPicker = SharedCelebrationPicker,
    /** How power targets are named by the coach (watts or split); it can change in the middle of a workout. Display only, see [PowerDisplay]. */
    private val powerDisplay: StateFlow<PowerDisplay> = MutableStateFlow(PowerDisplay.DEFAULT),
    /** Counts the start and the end of a workout (anonymously, only when the rower said yes). The simulated rower counts nothing. */
    private val usage: nl.ergobuddy.usage.UsageRecorder = nl.ergobuddy.usage.UsageRecorder.None,
    /** Alone or in a group (host or guest); null when a group does not know, then no role is counted. */
    private val usageRole: nl.ergobuddy.usage.UsageRole? = nl.ergobuddy.usage.UsageRole.SOLO,
    /** Where the comparison of the energy is kept, so that the history shows what the end screen showed; null = not kept (the demo and tests). */
    private val energyStore: nl.ergobuddy.core.energy.EnergyStore? = null,
    /** `random(n)` is in 0 until n; injectable so that a test can choose. */
    private val random: (Int) -> Int = { kotlin.random.Random.nextInt(it) },
) : ViewModel() {
    private val voice get() = VoiceTemplates.of(speaker.language)

    private var startCounted = false
    private val usageItem: String get() = sessionInfo.workoutId ?: nl.ergobuddy.usage.OWN_WORKOUT
    private fun count(event: nl.ergobuddy.usage.UsageEvent) { if (demo == null) { if (event == nl.ergobuddy.usage.UsageEvent.WORKOUT_STARTED) usage.recordStart(event, usageItem, usageRole) else usage.record(event, usageItem) } }
    private var demo: DemoErgometerSource? = null
    private var inForeground = true
    /** The app is out of sight and the rower is the simulated one: it waits, and nothing is said. */
    private val demoAway: Boolean get() = !inForeground && demo != null
    private val hrMerger = HeartRateMerger()
    private val ramp = runner as? RampTestRunner
    private val motivation = MotivationEngine(MotivationConfig(together = runner.speaksTogether))
    private var startedAtMs = 0L

    private val _ui = MutableStateFlow(WorkoutUiState(runner.workout, runner.start(0), zones = zones, ergDot = ConnectionDot.SEARCHING, hrDot = null, ramp = ramp?.info, workoutId = sessionInfo.workoutId))
    val ui: StateFlow<WorkoutUiState> = _ui.asStateFlow()
    private val _debug = MutableStateFlow(DebugUiState())
    val debug: StateFlow<DebugUiState> = _debug.asStateFlow()
    private val _confirmStop = MutableStateFlow(false)
    val confirmStop: StateFlow<Boolean> = _confirmStop.asStateFlow()
    private val _notFound = MutableStateFlow(false)
    /** A real device was not found within [notFoundAfterMs] and the workout has not started: the screen offers "Opnieuw zoeken" and "Demo gebruiken". */
    val notFound: StateFlow<Boolean> = _notFound.asStateFlow()
    private val _saveFailed = MutableStateFlow(false)
    /** Storing the finished session failed (shown as a message on the summary). */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()
    private val _celebration = MutableStateFlow<CelebrationKind?>(null)
    /** The celebration playing over the summary of a completed workout (null = none). Set when the workout completes, cleared when it ends or is skipped. */
    val celebration: StateFlow<CelebrationKind?> = _celebration.asStateFlow()
    private val _discarded = MutableStateFlow(false)
    /** The user stopped and chose "Weggooien": nothing is saved and there is no summary; the screen leaves. */
    val discarded: StateFlow<Boolean> = _discarded.asStateFlow()
    private val freshness = StrokeFreshness()
    private var attachJob: Job? = null
    private var watchJob: Job? = null
    private var realErg: ErgometerSource? = null
    private val _summary = MutableStateFlow<WorkoutSummary?>(null)
    val summary: StateFlow<WorkoutSummary?> = _summary.asStateFlow()

    private var voiceOn = true
    private var manualSpm: Int? = null
    private var lastSourceMs = 0L
    private var lastRealMark = TimeSource.Monotonic.markNow()
    private var started = false
    private var autoBlock = -1
    private var powerSum = 0.0
    private var hrSum = 0.0
    private var powerN = 0
    private var hrN = 0
    private var strapUsed = false
    private var ergKind: ErgDeviceKind? = null

    init {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { attach(sourcesProvider(viewModelScope)) }
    }

    /** Starts using [sources]; can be called again to switch to the demo (the old collectors are cancelled with the old job). */
    private fun attach(sources: WorkoutSources) {
        attachJob?.cancel()
        attachJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            demo = sources.demo
            realErg = if (sources.demo == null) sources.ergometer else null
            _debug.update { it.copy(demoControls = sources.demo != null) }
            val erg = sources.ergometer
            ergKind = erg.kind
            val label = when (erg.kind) {
                ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> ErgLabel.PM5
                ErgDeviceKind.FTMS_ROWER -> ErgLabel.FTMS
                ErgDeviceKind.DEMO_WATERROWER -> if (sources.demo != null) ErgLabel.DEMO else ErgLabel.FTMS
            }
            _ui.update { it.copy(ergLabel = label, hrDot = if (sources.heartRate != null) ConnectionDot.SEARCHING else if (sources.demo != null) ConnectionDot.CONNECTED else null) }
            // start collecting before connecting: the sources have no replay
            launch(start = CoroutineStart.UNDISPATCHED) {
                erg.events.collect {
                    when (it) {
                        is ErgEvent.Sample -> onSample(it.sample.toWorkoutSample(hrFor(it.sample.phoneNanos / 1_000_000)))
                        is ErgEvent.Stroke -> onSample(it.stroke.toWorkoutSample(hrFor(it.stroke.phoneNanos / 1_000_000)))
                    }
                }
            }
            launch { erg.state.collect { st -> _ui.update { it.copy(ergDot = st.toDot()) }; ramp?.setLinkConnected(st is ErgConnState.Connected); if (st is ErgConnState.Connected) _notFound.value = false } }
            sources.heartRate?.let { hr ->
                launch(start = CoroutineStart.UNDISPATCHED) { hr.readings.collect { hrMerger.onStrapReading(it.timeMs, it.bpm) } }
                launch { hr.state.collect { st -> _ui.update { it.copy(hrDot = st.toDot()) } } }
                hr.connect()
            }
            erg.connect()
            if (sources.demo == null) watchForNotFound(erg)
            launch {
                while (isActive) {
                    delay(runner.untilNextLookMs(tickMs))
                    // a demo workout stands still while it waits; a group's clock goes on whoever is looking
                    if (demoAway && !runner.ticksAlone) continue
                    if ((started || runner.ticksAlone) && _summary.value == null) {
                        // a group workout has begun whether or not the machine has said anything yet
                        if (!started && startedAtMs == 0L) startedAtMs = wallClockMs()
                        // between samples the countdown keeps moving: extrapolate the source clock, at most one second ahead
                        // (the ramp test needs the real silence to notice a lost connection, so its clock is not capped)
                        val ahead = (lastRealMark.elapsedNow().inWholeMilliseconds * (demo?.timeScale ?: 1.0)).toLong().let { if (ramp != null) it else it.coerceAtMost(1000) }
                        publish(runner.tick(lastSourceMs + ahead), lastSourceMs + ahead)
                    }
                }
            }
        }
    }

    /**
     * The app went out of sight or came back. With a real rowing machine nothing changes: the workout goes on. The demo rower stops, so that nothing
     * is rowed or said unseen, and goes on where it was; in a group the clock does not wait, so it comes back where the others are by then.
     */
    fun setInForeground(shown: Boolean) {
        if (shown == inForeground) return
        inForeground = shown
        demo?.paused = !shown
        if (demoAway) speaker.stop()
        // the time away is not silence from the machine
        if (shown && demo != null) lastRealMark = TimeSource.Monotonic.markNow()
    }

    private fun watchForNotFound(erg: ErgometerSource) {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            delay(notFoundAfterMs)
            if (!started && erg.state.value !is ErgConnState.Connected) _notFound.value = true
        }
    }

    /** "Opnieuw zoeken": try the real device again for another while. */
    fun retrySearch() {
        val erg = realErg ?: return
        _notFound.value = false
        erg.disconnect()
        erg.connect()
        watchForNotFound(erg)
    }

    /** "Demo gebruiken": give up on the real device and row on the simulated ergometer. */
    fun useDemo() {
        realErg?.disconnect()
        watchJob?.cancel()
        _notFound.value = false
        val d = demoFactory(viewModelScope)
        attach(WorkoutSources(d, null, d))
    }

    /** The strap's heart rate (if fresh) wins over the one of the ergometer. */
    private fun hrFor(timeMs: Long): Int? = hrMerger.strapAt(timeMs).also { if (it != null) strapUsed = true }

    private fun onSample(ws: nl.ergobuddy.core.workout.WorkoutSample) {
        if (_summary.value != null) return
        if (!started && startedAtMs == 0L) startedAtMs = wallClockMs()
        started = true
        lastSourceMs = maxOf(lastSourceMs, ws.timeMs)
        lastRealMark = TimeSource.Monotonic.markNow()
        val st = runner.onSample(ws)
        val clean = freshness.clean(ws) // power the machine only repeats after the last stroke stays out of the average
        if (st.status == RunStatus.RUNNING) {
            clean.powerW?.let { powerSum += it; powerN++ }
            clean.heartRate?.let { hrSum += it; hrN++ }
        }
        publish(st, ws.timeMs)
    }

    private fun publish(st: WorkoutState, nowMs: Long) {
        if (_summary.value != null) return
        // started: the clock really ran
        if (st.status == RunStatus.RUNNING && !startCounted) { startCounted = true; count(nl.ergobuddy.usage.UsageEvent.WORKOUT_STARTED) }
        _ui.update { it.copy(engine = st, voiceOn = voiceOn, workout = runner.workout, ramp = ramp?.info) }
        if (ramp != null) {
            ramp.drainCues().forEach { cue -> voice.composeRamp(cue)?.let { if (voiceOn && !demoAway) speaker.speak(it, interrupt = cue is RampCue.Warning) } }
            if (_debug.value.auto && st.blockIndex != autoBlock) { autoBlock = st.blockIndex; applyRampDemo(st) }
            // warm-up and cool-down use the normal block announcements (block start, halfway, countdown, ...); the ramp has its own cues above, so the
            // two never overlap. The cool-down start is said by the ramp cue, so its "block start" is left out.
            val phase = ramp.info.phase
            if (phase == RampPhase.WARMUP || phase == RampPhase.COOLDOWN) {
                for (ev in motivation.onState(st, nowMs)) {
                    if (phase == RampPhase.COOLDOWN && ev.type == MotivationType.BLOCK_START) continue
                    val utterance = voice.compose(ev, st, runner.workout.blocks, display = powerDisplay.value, workoutId = sessionInfo.workoutId) ?: continue
                    if (voiceOn && !demoAway) speaker.speak(utterance, interrupt = ev.priority == MotivationPriority.CRITICAL)
                }
            }
            if (ramp.isFinished) finish(completed = !ramp.aborted)
            return
        }
        if (_debug.value.auto && st.blockIndex != autoBlock && st.status != RunStatus.FINISHED) {
            autoBlock = st.blockIndex
            applyPreset(EffortPreset.IN_RANGE, st)
        }
        prepareNextLines(st)
        for (ev in motivation.onState(st, nowMs)) {
            val utterance = voice.compose(ev, st, runner.workout.blocks, runner.speaksTogether, powerDisplay.value, sessionInfo.workoutId) ?: continue
            say(utterance, ev.priority == MotivationPriority.CRITICAL, runner.lineDelayMs(ev.type, st))
        }
        if (st.status == RunStatus.FINISHED) finish(completed = true)
    }

    private fun say(utterance: nl.ergobuddy.core.voice.Utterance, interrupt: Boolean, delayMs: Long) {
        if (delayMs <= 0) {
            if (voiceOn && !demoAway) speaker.speak(utterance, interrupt)
        } else {
            viewModelScope.launch {
                delay(delayMs)
                // the voice may have been switched off, or the workout thrown away, in the meantime
                if (voiceOn && !demoAway && !_discarded.value) speaker.speak(utterance, interrupt)
            }
        }
    }

    private var preparedFor = -1
    private var preparedDisplay: PowerDisplay? = null

    /** In a group the lines of the coming block are made ready while this one is rowed. */
    private fun prepareNextLines(st: WorkoutState) {
        // also when the unit was changed halfway: the lines that were made ready in the old unit are made again in the new one
        val display = powerDisplay.value
        if (!runner.speaksTogether || (st.blockIndex == preparedFor && display == preparedDisplay)) return
        preparedFor = st.blockIndex
        preparedDisplay = display
        // the rest of this block (half way, the last seconds) and the one that comes
        (voice.blockLines(runner.workout.blocks, st.blockIndex, display, sessionInfo.workoutId) +
            voice.blockLines(runner.workout.blocks, st.blockIndex + 1, display, sessionInfo.workoutId))
            .distinct().forEach(speaker::prepare)
    }

    /** The simulated rower follows the ramp until it can no longer (see [RampDemo]), so the whole test can be tried without a rowing machine. */
    private fun applyRampDemo(st: WorkoutState) {
        val r = ramp ?: return
        val info = r.info
        val w = RampDemo.powerW(info.phase, st.block.name, info.stepTargetW)
        demo?.setEffort(w, manualSpm?.toDouble())
        _debug.update { it.copy(powerW = w.toInt()) }
    }

    private fun applyPreset(p: EffortPreset, st: WorkoutState = _ui.value.engine) {
        val w = effortPowerFor(st.block, p)
        // the stroke rate follows the block (a range next to the target wanders a little, a main stroke rate target stays exact)
        val wander = if (manualSpm == null && st.block.target !is Target.StrokeRate && st.block.spmRange != null) nl.ergobuddy.core.sim.DEMO_SPM_VARIATION else 0.0
        demo?.setEffort(w, manualSpm?.toDouble() ?: effortSpmFor(st.block, p), wander)
        _debug.update { it.copy(powerW = w.toInt()) }
    }

    /** The finished session as stored, with what recorded it (the simulated rower makes it a demo session). Null when nothing was rowed. */
    private fun buildRecord(completed: Boolean, st: WorkoutState): SessionRecord? =
        if (started && st.totalElapsedMs > 0) runner.buildRecord(completed, startedAtMs, st).copy(source = RecordingSource.of(demo != null, ergKind, strapUsed, hasHeartRate = hrN > 0)) else null

    private fun finish(completed: Boolean) {
        if (_summary.value != null || _discarded.value) return
        val st = _ui.value.engine
        val record = buildRecord(completed, st)
        demo?.disconnect()
        speaker.stop()
        stopRunning()
        _summary.value = WorkoutSummary(
            runner.workout, completed, st.totalElapsedMs - st.blockResults.sumOf { it.missedMs },
            if (powerN > 0) powerSum / powerN else null,
            if (hrN > 0) hrSum / hrN else null,
            st.blockResults,
            record?.ftpCandidateW,
            ramp?.result,
            ramp?.info?.endReason,
            record?.distanceM,
            record,
            workoutId = sessionInfo.workoutId,
        )
        if (completed && startCounted) count(nl.ergobuddy.usage.UsageEvent.WORKOUT_FINISHED)
        // only a completed workout is celebrated (never a stopped one); saving below does not wait for it
        if (completed) _celebration.value = celebrationPicker.next()
        // a failure to store is shown as a message on the summary; it never breaks the summary itself
        val sink = sessionSink
        if (record != null) viewModelScope.launch {
            withContext(NonCancellable) {
                val id = if (sink == null) null else runCatching { sink.save(record) }.onFailure { _saveFailed.value = true }.getOrNull()
                showEnergy(record, id)
            }
        }
    }

    // ---- energy generated (end screen)
    private val _energy = MutableStateFlow<nl.ergobuddy.ui.energy.EnergyUi?>(null)
    /** The energy of the finished workout with its comparison; null until known and for a workout without power. Shown also when saving failed. */
    val energy: StateFlow<nl.ergobuddy.ui.energy.EnergyUi?> = _energy.asStateFlow()
    private var energySessionId: Long? = null
    private var energyShown = emptyList<String>() // comparisons already shown for this workout, newest first
    private var energyRecent = emptyList<String>() // comparisons of the other sessions, newest first

    /** Reads what the save stored (the comparison was chosen there, beside the neighbours); computes it here when nothing was saved. Never throws. */
    private suspend fun showEnergy(record: SessionRecord, sessionId: Long?) {
        runCatching {
            val store = energyStore
            var wh = nl.ergobuddy.core.energy.Energy.of(record)
            var comparison: String? = null
            var fromStore = false
            if (store != null && sessionId != null) {
                val stamp = store.stamp(sessionId)
                if (stamp?.wh != null) { wh = stamp.wh; comparison = stamp.comparisonId; fromStore = true; energySessionId = sessionId }
                energyRecent = store.recentComparisonIds()
            }
            if (wh == null || nl.ergobuddy.core.energy.EnergyFormat.text(wh) == null) return
            // a stored comparison that is no longer in the table (or none was chosen): pick again, and keep it when the session is stored
            if (nl.ergobuddy.core.energy.EnergyComparisons.byId(comparison) == null) {
                comparison = nl.ergobuddy.core.energy.EnergyComparisons.choose(wh, energyRecent, random)?.id
                if (fromStore && comparison != null && sessionId != null) store?.setComparison(sessionId, comparison)
            }
            _energy.value = nl.ergobuddy.ui.energy.EnergyUi(wh, comparison, nl.ergobuddy.core.energy.EnergyComparisons.suitable(wh).size > 1)
        }
    }

    /** "Nog een": another suitable comparison, kept with the session so that the history shows the same one. */
    fun anotherEnergy() {
        val now = _energy.value ?: return
        val next = nl.ergobuddy.core.energy.EnergyComparisons.another(now.wh, now.comparisonId, energyShown, energyRecent, random) ?: return
        energyShown = listOfNotNull(now.comparisonId) + energyShown
        _energy.value = now.copy(comparisonId = next.id)
        val id = energySessionId
        val store = energyStore
        if (id != null && store != null) viewModelScope.launch { withContext(NonCancellable) { runCatching { store.setComparison(id, next.id) } } }
    }

    // ---- user actions
    fun toggleVoice() {
        voiceOn = !voiceOn
        if (!voiceOn) speaker.stop()
        _ui.update { it.copy(voiceOn = voiceOn) }
    }

    /** "Ik kan niet meer" (ramp test): ends the ramp now and goes on with the cool-down. */
    fun endRamp() { ramp?.let { publish(it.endRamp(), lastSourceMs) } }

    /** Ends the cool-down early (possible after 5 minutes); the result still counts. */
    fun endCooldown() { ramp?.let { publish(it.endCooldown(), lastSourceMs) } }

    fun requestStop() { _confirmStop.value = true }
    fun cancelStop() { _confirmStop.value = false }
    /** Stop and keep what was rowed (shown on the summary and saved). */
    fun confirmStop() { _confirmStop.value = false; finish(completed = false) }

    /** Stop and throw the session away: nothing is saved, no summary. */
    fun stopAndDiscard() {
        _confirmStop.value = false
        if (_summary.value != null) return
        demo?.disconnect()
        speaker.stop()
        stopRunning()
        _discarded.value = true
    }

    /** The workout is over: the collectors of the sources, the tick loop and the search for the device end, although the view model itself stays in the store of the activity. */
    private fun stopRunning() {
        attachJob?.cancel()
        watchJob?.cancel()
    }
    /** The celebration ended or the user tapped. */
    fun endCelebration() { _celebration.value = null }

    /** Debug panel: plays [kind] right now (over whatever is on screen). */
    fun debugCelebrate(kind: CelebrationKind) { _celebration.value = kind }

    fun toggleDebug() { _debug.update { it.copy(visible = !it.visible) } }

    fun debugAuto() {
        manualSpm = null
        _debug.update { it.copy(auto = true) }
        autoBlock = -1
        publish(runner.tick(lastSourceMs), lastSourceMs)
    }

    fun debugPreset(p: EffortPreset) {
        _debug.update { it.copy(auto = false) }
        applyPreset(p)
    }

    fun debugPower(w: Int) {
        _debug.update { it.copy(auto = false, powerW = w) }
        demo?.setEffort(w.toDouble(), manualSpm?.toDouble())
    }

    fun debugSpm(spm: Int) {
        manualSpm = spm
        _debug.update { it.copy(auto = false, spm = spm) }
        demo?.setEffort(_debug.value.powerW.toDouble(), spm.toDouble())
    }

    fun debugTimeScale(scale: Int) {
        _debug.update { it.copy(timeScale = scale) }
        demo?.setTimeScale(scale.toDouble())
    }

    override fun onCleared() {
        // closing the app (or the screen) in the middle of a workout is not a decision to throw it away: what was rowed is saved
        if (_summary.value == null && !_discarded.value) {
            val record = buildRecord(completed = false, _ui.value.engine)
            val sink = sessionSink
            if (record != null && sink != null) {
                @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                kotlinx.coroutines.GlobalScope.launch(NonCancellable) { runCatching { sink.save(record) } }
            }
        }
        demo?.disconnect()
        speaker.stop()
    }
}
