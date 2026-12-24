package nl.ergobuddy.ui.plan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.ergobuddy.core.plan.CompletedSession
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanAdvisor
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.plan.Turns
import nl.ergobuddy.core.plan.PlanRules
import nl.ergobuddy.core.plan.PlanSummary
import nl.ergobuddy.core.plan.PlanToday
import nl.ergobuddy.core.plan.PlanWorkout
import nl.ergobuddy.core.plan.Race
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.core.plan.WeekView
import nl.ergobuddy.core.plan.mondayOf
import nl.ergobuddy.core.plan.schedule.ScheduleDocument
import nl.ergobuddy.core.plan.schedule.ScheduleLimits
import nl.ergobuddy.core.plan.schedule.UploadedSchedule
import nl.ergobuddy.core.plan.schedule.UploadedStart
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.PlanState
import nl.ergobuddy.storage.StoredPlan
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.storage.toRunningPlan
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.storage.toStoredUpload
import nl.ergobuddy.ui.app.AppEnv

/** The screens of the wizard, in order. [COUNT] and [DAYS] are both "step 3 of 5". */
enum class WizardStep(val number: Int) { GOAL(1), LENGTH(2), TURNS(2), COUNT(3), DAYS(3), LONG_DAY(3), TIME(4), LEVEL(5), PREVIEW(5) }

private const val DEFAULT_MINUTES = 45
private const val DEFAULT_LONG_MINUTES = 60

/** The answers so far. [changing]: days, number and time of the running plan are being changed; only those steps are shown. */
data class WizardState(
    val step: WizardStep = WizardStep.GOAL,
    val changing: Boolean = false,
    val goal: PlanGoal = PlanGoal.FASTER_2K,
    val weeks: Int = 8,
    val raceDay: Long = 0,
    val distanceM: Int = 2000,
    val perWeek: Int = 3,
    val fixedDays: Set<Int> = emptySet(),
    val maxMinutes: Int = DEFAULT_MINUTES,
    val level: Level = Level.ONCE_OR_TWICE,
    val startDay: Long = 0,
    // ---- only for a long race
    val inTurns: Boolean = false,
    val onMinutes: Int = 60,
    val offMinutes: Int = 60,
    val longDay: Int? = null,
    val longMinutes: Int = 60,
) {
    /** A race so long that the plan gets a long day. */
    val long: Boolean get() = goal == PlanGoal.RACE && distanceM > PlanRules.LONG_PLAN_OVER_M

    /** The chosen long day, or the last of the days while none is chosen. */
    val effectiveLongDay: Int? get() = longDay?.takeIf { it in fixedDays } ?: fixedDays.maxOrNull()

    /** Whether [step] is asked for these answers. */
    fun asks(step: WizardStep): Boolean = when (step) {
        WizardStep.TURNS, WizardStep.LONG_DAY -> long && (!changing || step == WizardStep.LONG_DAY)
        WizardStep.GOAL, WizardStep.LENGTH, WizardStep.LEVEL, WizardStep.PREVIEW -> !changing
        WizardStep.COUNT, WizardStep.DAYS, WizardStep.TIME -> true
    }

    /** The request of these answers, or null while they do not make one (a race before the start). */
    fun request(): PlanRequest? = runCatching {
        val race = goal == PlanGoal.RACE
        PlanRequest(
            goal = goal, weeks = if (race) null else weeks, perWeek = perWeek, maxMinutes = maxMinutes, level = level, startEpochDay = startDay,
            fixedDays = fixedDays.sorted(), race = if (race) Race(raceDay, distanceM, if (long && inTurns) Turns(onMinutes, offMinutes) else null) else null,
            longDay = if (long) effectiveLongDay else null, longDayMinutes = longMinutes,
        )
    }.getOrNull()
}

/** The running plan as the screens show it. [weeks] is every week as it looks today. */
data class ActivePlan(
    val id: Long,
    val createdAt: Long,
    val running: RunningPlan,
    val today: PlanToday,
    val todayDay: Long,
    val weeks: List<WeekView>,
    val summary: PlanSummary,
    /** When the latest block of a long day ended today, for "so long ago". */
    val blockEndedMs: Long? = null,
) {
    val current: WeekView get() = weeks.lastOrNull { it.week.monday <= todayDay } ?: weeks.first()
    val request: PlanRequest get() = running.plan.request
    val paused: Boolean get() = running.pausedSince != null
    val uploaded: Boolean get() = request.uploaded
}

sealed interface PlanContent {
    data object Loading : PlanContent
    data object None : PlanContent
    data class Active(val plan: ActivePlan) : PlanContent
}

/**
 * The training plan: the wizard, the running plan and what can be done with it. Everything is stored through [AppData.plans]; what is done, moved or
 * missed follows from the stored sessions (demo sessions do not count). Nothing here navigates on its own, so a running workout is never disturbed.
 * It lives as long as the app view model, in whose [scope] it works.
 *
 * When the FTP changes the plan keeps its workouts: their targets are percentages of the FTP and follow by themselves. The new FTP is used for the
 * estimates of distance workouts when the plan is changed or lightened.
 */
class PlanController(private val data: AppData, private val env: AppEnv, private val scope: CoroutineScope) {
    private val day = MutableStateFlow(today())

    private var profile: UserProfile? = null
    private var sessions: List<CompletedSession> = emptyList()
    private var stored: List<StoredSession> = emptyList()

    val content: StateFlow<PlanContent> = combine(data.plans.observeActive(), data.sessions.observeAll(), data.profile.observe(), day) { stored, rowed, user, now ->
        profile = user
        sessions = rowed.completed()
        this.stored = rowed
        active(stored, now)
    }.stateIn(scope, SharingStarted.Eagerly, PlanContent.Loading)

    private val _wizard = MutableStateFlow(WizardState())
    val wizard: StateFlow<WizardState> = _wizard.asStateFlow()

    /** One change of the stored plan at a time: each reads the plan the previous one wrote. */
    private val writing = Mutex()

    init {
        startWizard()
    }

    fun today(): Long = civilDateOf(env.nowMs(), env.utcOffsetMinutes(env.nowMs())).epochDay

    /** Call when a screen with the plan appears: the day may have changed. */
    fun refresh() {
        day.value = today()
    }

    private fun List<StoredSession>.completed() = filterNot { it.record.isDemo }.map {
        val at = it.record.startedAtMs
        CompletedSession(it.record.workoutId, civilDateOf(at, env.utcOffsetMinutes(at)).epochDay, it.record.durationSec, it.record.completed)
    }

    private fun catalog(): List<PlanWorkout> = profile?.let { PlanCatalog.forFtp(it.effectiveFtp().value) } ?: PlanCatalog.standard

    private fun progress() = PlanProgress(catalog())

    private fun active(stored: StoredPlan?, now: Long): PlanContent {
        val running = stored?.toRunningPlan() ?: return PlanContent.None
        val progress = progress()
        val ftp = profile?.ftpW
        return PlanContent.Active(
            ActivePlan(
                id = stored.plan.id, createdAt = stored.plan.createdAt, running = running,
                today = progress.today(running, sessions, now, ftp), todayDay = now,
                weeks = running.plan.weeks.map { progress.weekView(running, it, sessions, now) },
                summary = progress.summary(running, sessions, ftp),
                blockEndedMs = this.stored.filter { !it.record.isDemo && it.record.completed && WorkoutLibrary.longSpellMinutesOf(it.record.workoutId.orEmpty()) != null }
                    .filter { civilDateOf(it.record.startedAtMs, env.utcOffsetMinutes(it.record.startedAtMs)).epochDay == now }
                    .maxOfOrNull { it.record.startedAtMs + it.record.durationSec * 1000L },
            ),
        )
    }

    // ---- wizard
    fun startWizard() {
        val now = today()
        // a plan starts on a Monday unless the user picks another day; a race defaults to the Saturday of the eighth week
        val start = if (mondayOf(now) == now) now else mondayOf(now) + 7
        _wizard.value = WizardState(startDay = start, raceDay = start + 7 * 7 + 5)
    }

    /** Days, number and time of the running plan (T9), with the current answers filled in. */
    fun startChange() {
        val plan = (content.value as? PlanContent.Active)?.plan ?: return
        val r = plan.request
        _wizard.value = WizardState(
            step = WizardStep.COUNT, changing = true, goal = r.goal, weeks = r.weeks ?: 8, raceDay = r.race?.epochDay ?: 0,
            distanceM = r.race?.distanceM ?: 2000, perWeek = r.perWeek, fixedDays = r.fixedDays.toSet(), maxMinutes = r.maxMinutes, level = r.level,
            startDay = r.startEpochDay, inTurns = r.race?.turns != null, onMinutes = r.race?.turns?.onMinutes ?: 60,
            offMinutes = r.race?.turns?.offMinutes ?: 60, longDay = r.longDay, longMinutes = r.longDayMinutes,
        )
    }

    fun chooseGoal(goal: PlanGoal) = _wizard.update {
        val advice = PlanAdvisor.adviceFor(goal)
        it.copy(goal = goal, weeks = advice.weeks ?: it.weeks, perWeek = advice.perWeek, fixedDays = emptySet())
    }

    fun chooseWeeks(weeks: Int) = _wizard.update { it.copy(weeks = weeks) }

    fun chooseRaceDay(day: Long) = _wizard.update { it.copy(raceDay = day) }

    fun chooseDistance(meters: Int) = _wizard.update {
        val next = it.copy(distanceM = meters)
        // a long race asks for longer sessions on the other days too: an hour unless the user chose something else
        when {
            next.long && it.maxMinutes == DEFAULT_MINUTES -> next.copy(maxMinutes = DEFAULT_LONG_MINUTES)
            !next.long && it.long && it.maxMinutes == DEFAULT_LONG_MINUTES -> next.copy(maxMinutes = DEFAULT_MINUTES)
            else -> next
        }
    }

    fun chooseCount(perWeek: Int) = _wizard.update {
        it.copy(perWeek = perWeek, fixedDays = if (it.fixedDays.size > perWeek) emptySet() else it.fixedDays)
    }

    fun toggleDay(weekday: Int) = _wizard.update {
        val days = if (weekday in it.fixedDays) it.fixedDays - weekday else it.fixedDays + weekday
        if (days.size > it.perWeek) it else it.copy(fixedDays = days)
    }

    fun chooseMinutes(minutes: Int) = _wizard.update { it.copy(maxMinutes = minutes) }

    fun chooseLevel(level: Level) = _wizard.update { it.copy(level = level) }

    fun chooseStart(day: Long) = _wizard.update { it.copy(startDay = day) }

    fun chooseTurns(inTurns: Boolean) = _wizard.update { it.copy(inTurns = inTurns) }

    fun chooseOnMinutes(minutes: Int) = _wizard.update { it.copy(onMinutes = minutes) }

    fun chooseOffMinutes(minutes: Int) = _wizard.update { it.copy(offMinutes = minutes) }

    fun chooseLongDay(weekday: Int) = _wizard.update { it.copy(longDay = weekday) }

    fun chooseLongMinutes(minutes: Int) = _wizard.update { it.copy(longMinutes = minutes) }

    /** Whether the button of the current step may be pressed. */
    fun canContinue(state: WizardState): Boolean = when (state.step) {
        WizardStep.LENGTH -> state.goal != PlanGoal.RACE || state.raceDay > state.startDay && state.raceDay - state.startDay <= PlanRequest.MAX_RACE_DAYS
        // a long day is one of the chosen days, so a long race needs them
        WizardStep.DAYS -> state.fixedDays.size == state.perWeek || state.fixedDays.isEmpty() && !state.long
        else -> true
    }

    fun next() = _wizard.update {
        if (!canContinue(it)) return@update it
        // while changing, the last question saves instead
        val following = WizardStep.entries.drop(it.step.ordinal + 1).firstOrNull(it::asks) ?: it.step
        it.copy(step = following)
    }

    /** "Liever geen vaste dagen". */
    fun noFixedDays() {
        _wizard.update { it.copy(fixedDays = emptySet()) }
        next()
    }

    /** One step back; false on the first step (then the screen is left). */
    fun back(): Boolean {
        val state = _wizard.value
        val previous = WizardStep.entries.take(state.step.ordinal).lastOrNull(state::asks) ?: return false
        _wizard.value = state.copy(step = previous)
        return true
    }

    /** The plan of the current answers, for the preview. */
    fun preview(): RunningPlan? = _wizard.value.request()?.let { progress().start(it, profile?.ftpW) }

    // ---- the running plan
    /** Stores the previewed plan; a plan that was running stops. [done] is called when it is saved. */
    fun startPlan(done: () -> Unit) {
        val plan = preview() ?: return
        write {
            data.plans.active()?.let { data.plans.save(it.copy(plan = it.plan.copy(status = PlanState.STOPPED.name))) }
            data.plans.save(plan.toStored(env.nowMs()))
            done()
        }
    }

    /**
     * Starts a schedule somebody else made on [startEpochDay]; a plan that was running stops. [scheduleKey] names the schedule in the ids of its own
     * workouts. Returns what [UploadedSchedule.start] says when nothing could be started (a race that is over, no week left).
     */
    fun startUploaded(document: ScheduleDocument, scheduleKey: String, startEpochDay: Long = today(), done: (UploadedStart) -> Unit = {}) {
        write {
            val result = UploadedSchedule.start(document, startEpochDay, scheduleKey, profile?.ftpW ?: ScheduleLimits.REFERENCE_FTP, profile?.ftpW)
            if (result is UploadedStart.Started) {
                data.plans.active()?.let { data.plans.save(it.copy(plan = it.plan.copy(status = PlanState.STOPPED.name))) }
                data.plans.save(result.plan.toStoredUpload(env.nowMs(), document.name, result.ownWorkouts))
            }
            done(result)
        }
    }

    fun applyChange(done: () -> Unit) {
        val state = _wizard.value
        if (!state.changing || !canContinue(state)) return
        change { progress, running ->
            progress.change(
                running, state.perWeek, state.fixedDays.sorted(), state.maxMinutes, sessions, today(),
                longDay = if (running.plan.request.longDay != null) state.effectiveLongDay else null, longDayMinutes = state.longMinutes,
            )
        }
        done()
    }

    /** The race moved, to the reserve date for example. */
    fun moveRace(day: Long) = change { progress, running ->
        if (day >= today() && !running.plan.request.uploaded) progress.moveRace(running, day, sessions, today()) else running
    }

    fun setRaceStart(minute: Int) = change { _, running -> running.copy(raceStartMinute = minute) }

    fun pause() = change { progress, running -> progress.pause(running, today()) }

    fun resume() = change { progress, running -> progress.resume(running, sessions, today()) }

    /** "Verder waar ik was" after a missed week. */
    fun continueWhereLeft() = change { progress, running -> progress.continueWhereLeft(running, sessions, today()) }

    /** "Schema laten doorlopen" after a missed week. */
    fun runOn() = change { progress, running -> progress.runOn(running, today()) }

    /** Stops the plan (after the question); what was rowed stays in the history. */
    fun stop() = close(PlanState.STOPPED)

    /** Closes a finished plan. */
    fun finish(done: () -> Unit = {}) = close(PlanState.FINISHED, done)

    private fun close(state: PlanState, done: () -> Unit = {}) {
        write {
            data.plans.active()?.let { data.plans.save(it.copy(plan = it.plan.copy(status = state.name))) }
            done()
        }
    }

    private fun change(block: (PlanProgress, RunningPlan) -> RunningPlan) = write {
        val stored = data.plans.active() ?: return@write
        val running = stored.toRunningPlan() ?: return@write
        data.plans.save(block(progress(), running).toStored(stored.plan.createdAt, id = stored.plan.id, previous = stored))
    }

    private fun write(block: suspend () -> Unit) {
        scope.launch { writing.withLock { block() } }
    }
}
