package nl.ergobuddy.core.bingo

/** What the coach says in Bingo. */
enum class BingoCue { NEW_DRAW, BINGO, DOUBLE_BINGO, THIRTY_SECONDS, ROUND_DONE, DONE }

/**
 * When the coach speaks in Bingo: pure timing, the words are in `VoiceTemplates`.
 *
 * - [onState] gives the lines of the clock: "Ronde klaar" at the start of a rest (not after the last round), "Nieuwe trekking!" when the draw starts
 *   ([DRAW_AT_MS] into the rest, after the 8 s of the standing: they do not overlap), "Nog dertig seconden" in a round, and the closing line.
 * - [onHit] gives "Bingo!" for the first hit of a streak and "Dubbele bingo!" for the second; from the third on nothing, until the streak breaks and a new one
 *   starts again with "Bingo!". It has to come promptly after the hit (within [HIT_FRESH_MS]) or not at all, and a clock line that is due or was said a
 *   moment ago goes first (the hit's line is dropped); a hit's line said just before a clock line does not hold the clock line back.
 * - Every cue fires once; one at a time; a cue that is more than a few seconds late is skipped silently.
 */
class BingoCoach(private val rounds: Int = nl.ergobuddy.core.group.BingoDraw.ROUNDS) {
    private val thirty = HashSet<Int>()
    private val roundDone = HashSet<Int>()
    private val draw = HashSet<Int>()
    private var doneSaid = false
    private var lastCueAt: Long? = null
    private var lastWasHit = false
    private var lastClockAt: Long? = null

    /** Cue for the clock at [state]; [nowMs] is any clock that runs on. */
    fun onState(state: BingoState, nowMs: Long): List<BingoCue> {
        var best: Pair<Int, BingoCue>? = null
        fun candidate(priority: Int, cue: BingoCue) { val b = best; if (b == null || priority > b.first) best = priority to cue }
        when (state.phase) {
            BingoPhase.ROUND -> {
                val r = state.round
                if (r >= 1 && state.msLeftInPhase <= THIRTY_MS && thirty.add(r) && state.msLeftInPhase >= THIRTY_MS - STALE_MS) candidate(P_THIRTY, BingoCue.THIRTY_SECONDS)
            }
            BingoPhase.REST -> {
                val r = state.round
                if (r in 1 until rounds) {
                    if (roundDone.add(r) && state.msInPhase <= STALE_MS) candidate(P_ROUND_DONE, BingoCue.ROUND_DONE)
                    if (state.msInPhase >= DRAW_AT_MS && draw.add(r) && state.msInPhase - DRAW_AT_MS <= STALE_MS) candidate(P_DRAW, BingoCue.NEW_DRAW)
                }
            }
            BingoPhase.FINISHED -> if (!doneSaid) { doneSaid = true; if (state.msInPhase <= DONE_STALE_MS) candidate(P_DONE, BingoCue.DONE) }
            BingoPhase.WAITING -> Unit
        }
        val chosen = best?.second ?: return emptyList()
        // a clock line only waits for another clock line: it always goes before a "Bingo!" said a moment ago (that one is short)
        if (lastClockAt?.let { nowMs - it < MIN_GAP_MS } == true) return emptyList()
        lastClockAt = nowMs
        lastCueAt = nowMs
        lastWasHit = false
        return listOf(chosen)
    }

    /** "Bingo!" or "Dubbele bingo!" for a hit that made the streak [streak] long; [ageMs] is how long ago the hit was. */
    fun onHit(streak: Int, ageMs: Long, nowMs: Long): List<BingoCue> {
        val cue = when (streak) { 1 -> BingoCue.BINGO; 2 -> BingoCue.DOUBLE_BINGO; else -> return emptyList() }
        if (ageMs > HIT_FRESH_MS) return emptyList()
        // a clock line said just now goes first: the hit's line is dropped, not delayed
        if (lastCueAt?.let { nowMs - it < MIN_GAP_MS } == true) return emptyList()
        lastCueAt = nowMs
        lastWasHit = true
        return listOf(cue)
    }

    companion object {
        const val THIRTY_MS = 30_000L
        const val STALE_MS = 3_000L
        const val DONE_STALE_MS = 10_000L
        const val MIN_GAP_MS = 1_200L
        const val HIT_FRESH_MS = 1_500L

        /** The standing takes the first 8 s of the rest (designs/bingo/definitief); the draw starts after that. */
        const val DRAW_AT_MS = 8_000L

        private const val P_DONE = 90
        private const val P_ROUND_DONE = 80
        private const val P_DRAW = 80
        private const val P_THIRTY = 70
    }
}
