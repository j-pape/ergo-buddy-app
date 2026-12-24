package nl.ergobuddy.core.history

import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/**
 * The "voorgesteld voor vandaag" workout. A deliberately simple rule, no schedule involved:
 * 1. nothing rowed yet: an easy first workout (Rustig duur 30 min);
 * 2. the last FTP test (or, without one, the first session) is at least [FTP_TEST_INTERVAL_DAYS] days ago (about two months): the FTP test (the ramp test);
 * 3. the last session was hard (Drempel, Interval, HIIT, Sprint, Afstand or Test): rowed less than a day ago a recovery workout, otherwise an endurance workout;
 * 4. otherwise (the last one was easy): a threshold workout, or an interval workout when a threshold workout was already done in the last 7 days.
 */
object WorkoutSuggestion {
    private val HARD = setOf(WorkoutCategory.DREMPEL, WorkoutCategory.INTERVAL, WorkoutCategory.HIIT, WorkoutCategory.SPRINT, WorkoutCategory.AFSTAND, WorkoutCategory.TEST)

    /** An FTP test is suggested once per two months (decision G4); later this becomes smarter. */
    const val FTP_TEST_INTERVAL_DAYS = 61

    /** [allSessions] may contain demo sessions: they are ignored. */
    fun suggest(allSessions: List<SessionBrief>, hasFtp: Boolean, nowMs: Long, utcOffsetMinutes: Int): String {
        val sessions = allSessions.filter { !it.demo }
        if (sessions.isEmpty()) return "rustig-duur-30"
        val lastTest = sessions.filter { FtpTest.isTest(it.workoutId) }.maxOfOrNull { it.startedAtMs }
        val since = lastTest ?: sessions.minOf { it.startedAtMs }
        if (nowMs - since >= FTP_TEST_INTERVAL_DAYS * 86_400_000L) return FtpTest.WORKOUT_ID
        val last = sessions.maxBy { it.startedAtMs }
        val lastCategory = last.workoutId?.let { WorkoutLibrary.byId(it)?.category } ?: WorkoutCategory.DUUR
        if (lastCategory in HARD) {
            val today = civilDateOf(nowMs, utcOffsetMinutes).epochDay
            val lastDay = civilDateOf(last.startedAtMs, utcOffsetMinutes).epochDay
            return if (today - lastDay < 1) "herstelroeien-20" else "duurtraining-3x10"
        }
        val weekAgo = nowMs - 7 * 86_400_000L
        val thresholdRecently = sessions.any { s ->
            s.startedAtMs >= weekAgo && s.workoutId?.let { WorkoutLibrary.byId(it)?.category } == WorkoutCategory.DREMPEL
        }
        return if (thresholdRecently) "interval-6x3" else "drempel-3x8"
    }
}
