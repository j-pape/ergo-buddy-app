package nl.ergobuddy.core.race

/** What the coach can say in a race. [metres] is for the lines that name a distance. */
data class RaceCue(val kind: Kind, val metres: Int = 0) {
    enum class Kind {
        /** 15 s after the start. */
        RHYTHM,
        QUARTER,
        HALFWAY,

        /** Halfway and the distance to go in one sentence ([metres] to go). */
        HALFWAY_TO_GO,
        TO_GO,
        OVERTAKE,
        FALLBACK,
        FINISH,
        RECORD,
        FIRST_HARD_DONE,
        HUNDRED_EASY,
        HARD_AGAIN,
    }
}

/**
 * When the coach speaks in a race: pure timing, no words (those are in `VoiceTemplates`). One per race; give it every state of the race in order.
 *
 * - Every moment fires at most once. [onState] returns at most one cue: when two come due together the more important wins and the other is dropped
 *   (nothing is cut off, nothing waits to be said late); a cue that comes within [MIN_GAP_MS] after the last is dropped too.
 * - A point the race jumped over (a Bluetooth gap) is only said when it is at most [STALE_METRES] behind; an older one is skipped silently, so a gap
 *   never ends in a burst of missed lines.
 * - The finish and the record are not given by [onState] but by [finish] and [record], and only for a race that was rowed to the end.
 * - Ghost lines (you pass your own best time, it comes back) only when [ghostLines]; with hysteresis of [GHOST_BAND_M] on both sides and at least
 *   [GHOST_MIN_INTERVAL_MS] between two of them.
 */
class RaceCoach(private val course: RaceCourse, private val ghostLines: Boolean = false) {
    private class Point(val atMetres: Double, val cue: RaceCue, val priority: Int)

    private val total = course.totalMetres
    private val points: List<Point> = buildPoints()
    private val fired = HashSet<Int>()
    private var rhythmDone = false
    private var lastCueAtMs: Long? = null
    private var finishSaid = false
    private var ghostSide = 0 // 1 ahead of the ghost, -1 behind, 0 not decided yet
    private var lastGhostCueAtMs: Long? = null

    private fun buildPoints(): List<Point> {
        val out = ArrayList<Point>()
        fun add(at: Int, cue: RaceCue, priority: Int) { out += Point(at.toDouble(), cue, priority) }
        add(total / 4, RaceCue(RaceCue.Kind.QUARTER), P_QUARTER)
        if (course.isBroken) {
            // the first hard part ends, the easy part has 100 m to go, the second hard part starts
            add(course.legStart(1), RaceCue(RaceCue.Kind.FIRST_HARD_DONE), P_FIRST_HARD_DONE)
            add(course.legStart(2) - 100, RaceCue(RaceCue.Kind.HUNDRED_EASY), P_HUNDRED_EASY)
            add(course.legStart(2), RaceCue(RaceCue.Kind.HARD_AGAIN), P_HARD_AGAIN)
        } else {
            val half = total / 2
            val toGoAtHalf = total - half
            if (toGoAtHalf in HALFWAY_WITH_DISTANCE) add(half, RaceCue(RaceCue.Kind.HALFWAY_TO_GO, toGoAtHalf), P_HALFWAY)
            else add(half, RaceCue(RaceCue.Kind.HALFWAY), P_HALFWAY)
            for (toGo in toGoLines(total)) {
                if (toGo == toGoAtHalf) continue // said in the halfway sentence
                add(total - toGo, RaceCue(RaceCue.Kind.TO_GO, toGo), P_TO_GO)
            }
        }
        return out.sortedBy { it.atMetres }
    }

    /** At most one cue for [state]; empty before the race runs and after it ended. */
    fun onState(state: RaceState): List<RaceCue> {
        if (state.status != RaceStatus.RUNNING) return emptyList()
        val now = state.elapsedMs
        var best: Pair<Int, RaceCue>? = null
        fun candidate(priority: Int, cue: RaceCue) { val b = best; if (b == null || priority > b.first) best = priority to cue }

        for ((i, p) in points.withIndex()) {
            if (i in fired || state.courseMetres < p.atMetres) continue
            fired += i
            if (state.courseMetres - p.atMetres <= STALE_METRES) candidate(p.priority, p.cue)
        }
        if (!rhythmDone && now >= RHYTHM_AT_MS) {
            rhythmDone = true
            if (now - RHYTHM_AT_MS <= STALE_MS) candidate(P_RHYTHM, RaceCue(RaceCue.Kind.RHYTHM))
        }
        // the side of the ghost is followed all the time, also when its line is dropped
        val ghostCue = if (ghostLines) followGhost(state) else null
        if (ghostCue != null && best == null && lastGhostCueAtMs.let { it == null || now - it >= GHOST_MIN_INTERVAL_MS }) {
            candidate(P_GHOST, ghostCue)
            lastGhostCueAtMs = now
        }
        val chosen = best?.second ?: return emptyList()
        if (lastCueAtMs?.let { now - it < MIN_GAP_MS } == true) return emptyList()
        lastCueAtMs = now
        return listOf(chosen)
    }

    private fun followGhost(state: RaceState): RaceCue? {
        val gap = state.ghostGap?.metres ?: return null
        val side = when {
            gap >= GHOST_BAND_M -> 1
            gap <= -GHOST_BAND_M -> -1
            else -> ghostSide // in between: no change
        }
        val before = ghostSide
        ghostSide = side
        if (side == before || before == 0) return null
        // not in the easy part of a broken 2k, nor in the last stretch, nor in the first seconds
        if (state.inEasyLeg || state.remainingMetres < GHOST_QUIET_END_M || state.elapsedMs < GHOST_QUIET_START_MS) return null
        return RaceCue(if (side == 1) RaceCue.Kind.OVERTAKE else RaceCue.Kind.FALLBACK)
    }

    /** The finish line, once, for a race that was rowed to the end. */
    fun finish(): RaceCue? = if (finishSaid) null else RaceCue(RaceCue.Kind.FINISH).also { finishSaid = true }

    companion object {
        const val RHYTHM_AT_MS = 15_000L
        const val STALE_METRES = 25.0
        const val STALE_MS = 6_000L
        const val MIN_GAP_MS = 4_000L
        const val GHOST_BAND_M = 3.0
        const val GHOST_MIN_INTERVAL_MS = 20_000L
        const val GHOST_QUIET_START_MS = 20_000L
        const val GHOST_QUIET_END_M = 100.0

        private const val P_HARD_AGAIN = 90
        private const val P_HUNDRED_EASY = 85
        private const val P_FIRST_HARD_DONE = 80
        private const val P_HALFWAY = 60
        private const val P_TO_GO = 55
        private const val P_QUARTER = 50
        private const val P_RHYTHM = 40
        private const val P_GHOST = 30

        /** Distances to go that come with a halfway sentence, where halfway falls on one. */
        val HALFWAY_WITH_DISTANCE = setOf(500, 1000, 3000)

        /** The distances to go that are called: every kilometre of a 6 km, and 500 m on 2 km and 6 km. The 1 km has it inside the halfway sentence. */
        fun toGoLines(totalMetres: Int): List<Int> = when (totalMetres) {
            6000 -> listOf(5000, 4000, 3000, 2000, 1000, 500)
            2000 -> listOf(1000, 500)
            1000 -> listOf(500)
            else -> emptyList()
        }

        /** The record line: only for a race that is a new best under the record rules, which the caller has already applied. */
        fun record(newBest: Boolean): RaceCue? = if (newBest) RaceCue(RaceCue.Kind.RECORD) else null
    }
}
