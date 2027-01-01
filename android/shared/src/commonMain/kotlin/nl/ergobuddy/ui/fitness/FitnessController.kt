package nl.ergobuddy.ui.fitness

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.ergobuddy.core.fitness.FitnessComparer
import nl.ergobuddy.core.fitness.FitnessComparison
import nl.ergobuddy.core.fitness.FitnessConfig
import nl.ergobuddy.core.fitness.FitnessMeasurer
import nl.ergobuddy.core.fitness.FitnessTrend
import nl.ergobuddy.core.fitness.FitnessTrends
import nl.ergobuddy.core.fitness.FitnessVerdict
import nl.ergobuddy.core.fitness.TestAdvisor
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.StoredSession

/** The last FTP test with a result. */
data class LastTest(val atMs: Long, val ftpW: Int)

/** The training the message is about, when it has only just ended. */
data class JustRowed(val workoutName: String, val durationSec: Int, val avgPowerW: Int?, val workoutId: String? = null)

/**
 * @property suggestion the direction of the change when an FTP test should be suggested now; the app never changes the FTP itself
 * @property notCounted why the latest training gave no measurement
 * @property plannedTest the workout id of the FTP test that is planned
 */
data class FitnessUiState(
    val loaded: Boolean = false,
    val trend: FitnessTrend? = null,
    val comparison: FitnessComparison? = null,
    val suggestion: FitnessVerdict? = null,
    val plannedTest: String? = null,
    val restarted: Boolean = false,
    val notCounted: NotCounted? = null,
    val lastTest: LastTest? = null,
    val justRowed: JustRowed? = null,
    val nowMs: Long = 0,
) {
    val testPlanned: Boolean get() = plannedTest != null
}

/**
 * Connects the fitness rules of `:core` to the stored data: derives a measurement from every new session (the first time from all sessions already on
 * the phone), starts a new baseline after an FTP test or a changed FTP, and keeps what the screens show. It follows the database, so nothing in the
 * workout itself has to call it.
 */
class FitnessController(
    private val data: AppData,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    private val utcOffsetMinutes: (Long) -> Int,
) {
    private val _state = MutableStateFlow(FitnessUiState())
    val state: StateFlow<FitnessUiState> = _state.asStateFlow()

    private val tab = MutableStateFlow(0)
    /** 0 = the workouts, 1 = fitness, in Historie. */
    val historyTab: StateFlow<Int> = tab.asStateFlow()

    private val planned = MutableStateFlow(false)
    /** A test was just planned: the screen says where to find it, until [noticeShown]. */
    val justPlanned: StateFlow<Boolean> = planned.asStateFlow()

    private val mutex = Mutex()

    init {
        scope.launch {
            combine(data.sessions.observeAll(), data.profile.observe()) { sessions, profile -> sessions to profile }
                .collect { (sessions, profile) -> if (profile != null) mutex.withLock { refresh(sessions, profile) } }
        }
        scope.launch {
            // another FTP (typed in, or saved after a test) starts a new baseline
            data.profile.observe().map { it?.ftpW }.distinctUntilChanged().drop(1).collect { ftp ->
                if (ftp != null) change { TestAdvisor.startOver(nowMs()) }
            }
        }
    }

    fun selectHistoryTab(index: Int) { tab.value = index }

    /** "Niet nu": no new suggestion for two months. */
    fun notNow() = answer { TestAdvisor.notNow(it, nowMs()) }

    /** "Test plannen" in the fitness message: the ramp test becomes the suggested workout. */
    fun planTest() = plan(FtpTest.WORKOUT_ID, SUGGESTED)

    /** The user plans a test on their own, from the plan menu or the page of the test. */
    fun planOwnTest(workoutId: String) = plan(workoutId, OWN)

    private fun plan(workoutId: String, origin: String) {
        planned.value = true
        answer {
            data.setPlannedTestMarker("$workoutId:$origin")
            TestAdvisor.planTest(it)
        }
    }

    /** "Niet meer plannen". Only a test the app had suggested starts the two quiet months. */
    fun cancelTest() {
        planned.value = false
        answer {
            if (data.plannedTestMarker()?.substringAfter(':') == OWN) TestAdvisor.unplan(it) else TestAdvisor.notNow(it, nowMs())
        }
    }

    fun noticeShown() { planned.value = false }

    private fun answer(change: (nl.ergobuddy.core.fitness.TestAdviceState) -> nl.ergobuddy.core.fitness.TestAdviceState) {
        // hide the message at once, the rest follows
        _state.value = _state.value.copy(suggestion = null)
        scope.launch { change(change) }
    }

    private suspend fun change(change: (nl.ergobuddy.core.fitness.TestAdviceState) -> nl.ergobuddy.core.fitness.TestAdviceState) = mutex.withLock {
        data.testAdvice.save(change(data.testAdvice.get().toState()).toEntity())
        data.profile.get()?.let { publish(data.sessions.all(), it) }
        Unit
    }

    private suspend fun refresh(sessions: List<StoredSession>, profile: UserProfile) {
        derive(sessions, profile)
        val state = data.testAdvice.get().toState()
        val lastTest = sessions.filter { it.isValidFtpTest }.maxOfOrNull { it.endedAtMs }
        if (lastTest != null && lastTest > (state.comparisonSinceMs ?: 0)) data.testAdvice.save(TestAdvisor.startOver(lastTest).toEntity())
        publish(sessions, profile)
    }

    private fun maxHr(profile: UserProfile): Int {
        val now = nowMs()
        return profile.heartRateZones(civilDateOf(now, utcOffsetMinutes(now)).year).maxHr
    }

    /** Measures the sessions that have not been looked at yet. Everything again when the maximum heart rate changed, because it decides what counts. */
    private suspend fun derive(sessions: List<StoredSession>, profile: UserProfile) {
        val maxHr = maxHr(profile)
        val stored = data.fitnessMarker()?.split(':')?.mapNotNull { it.toLongOrNull() }
        val marker = stored?.takeIf { it.size == 3 && it[2] == MARKER_VERSION }
        var done = marker?.get(1) ?: 0L
        // again from the start: the maximum heart rate changed, or the marker is from before version 2 (sessions were then sometimes judged before their samples were stored)
        if (stored != null && (marker == null || marker[0] != maxHr.toLong())) {
            data.fitness.clear()
            done = 0
        }
        for (session in sessions.filter { it.id > done }.sortedBy { it.id }) {
            if (!session.record.isDemo && !FtpTest.isTest(session.record.workoutId)) {
                val samples = data.sessions.loadSamples(session.id)
                // a session is stored together with its samples (see SessionRepository.save): no samples here means there are none, and it is judged as it is
                FitnessMeasurer.measure(session.toFitnessWorkout(samples, maxHr, profile.restHr)).measurement
                    ?.let { data.fitness.save(it.toEntity(session)) }
            }
            done = session.id
        }
        data.setFitnessMarker("$maxHr:$done:$MARKER_VERSION")
    }

    private suspend fun publish(sessions: List<StoredSession>, profile: UserProfile) {
        val now = nowMs()
        val advice = data.testAdvice.get().toState()
        val measurements = data.fitness.all().toMeasurements()
        val comparison = FitnessComparer.compare(measurements, profile.restHr, advice.comparisonSinceMs)
        val lastTest = sessions.filter { it.isValidFtpTest }.maxByOrNull { it.endedAtMs }
        // also not shortly after a test that was done anyway
        val testedRecently = lastTest != null && now - lastTest.endedAtMs < FitnessConfig.DAYS_QUIET_AFTER_NOT_NOW * FitnessConfig.DAY_MS
        val latest = sessions.filter { !it.record.isDemo }.maxByOrNull { it.record.startedAtMs }
        val notCounted = latest?.takeIf { s -> !FtpTest.isTest(s.record.workoutId) }?.let { s ->
            FitnessMeasurer.measure(s.toFitnessWorkout(data.sessions.loadSamples(s.id), maxHr(profile), profile.restHr)).notCounted()
        }
        _state.value = FitnessUiState(
            loaded = true,
            trend = FitnessTrends.build(measurements, profile.restHr, now, advice.comparisonSinceMs),
            comparison = comparison,
            suggestion = if (testedRecently) null else TestAdvisor.suggestion(advice, comparison, now),
            plannedTest = if (advice.testPlanned) data.plannedTestMarker()?.substringBefore(':')?.takeIf(FtpTest::isTest) ?: FtpTest.WORKOUT_ID else null,
            restarted = advice.comparisonSinceMs != null,
            notCounted = notCounted,
            lastTest = lastTest?.let { LastTest(it.record.startedAtMs, it.record.ftpCandidateW!!) },
            justRowed = latest?.takeIf { now - it.endedAtMs in 0..JUST_NOW_MS }
                ?.let { JustRowed(it.record.workoutName, it.record.durationSec, it.record.avgPowerW, it.record.workoutId) },
            nowMs = now,
        )
    }

    private companion object {
        /** Bump to measure every session again once. 2: the session is stored together with its samples. */
        const val MARKER_VERSION = 2L
        const val JUST_NOW_MS = 60L * 60 * 1000
        const val SUGGESTED = "suggested"
        const val OWN = "own"
    }
}
