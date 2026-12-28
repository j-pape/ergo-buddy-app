package nl.ergobuddy.core.bingo

/** What the coach says in Bingo. */
enum class BingoCue { NEW_DRAW, BINGO, DOUBLE_BINGO, TRIPLE_BINGO, THIRTY_SECONDS, ROUND_DONE, DONE }

/**
 * When the coach speaks in Bingo: pure timing, the words are in `VoiceTemplates`.
 *
 * - [onState] gives the lines of the clock: "Ronde klaar" at the start of a rest (not after the last round), "Nieuwe trekking!" when the draw starts
 *   ([DRAW_AT_MS] into the rest, after the 8 s of the standing: they do not overlap), "Nog dertig seconden" in a round, and the closing line.
 * - [onHit] gives "Bingo!" for the first hit of a streak, "Dubbele bingo!" for the second, "Triple bingo!" for the third and from the fourth on "Bingo!" for
 *   every hit, until the streak breaks and a new one starts again with "Bingo!". It has to come promptly after the hit (within [HIT_FRESH_MS]) or not at all.
 *   Nothing is ever queued: a hit's line is only given when the speaker is free, that is when the line said before it (its clip, [clipMs], and a little more) is
 *   over; otherwise it is dropped. At the highest rate (30 strokes a minute, a hit every 2 s) the clips of a hit (at most 1.0 s) always fit, so every hit gets
 *   its line; a clock line that is due goes first (the hit's line is dropped), and a hit's line said just before a clock line does not hold the clock line back.
 * - Every cue fires once; one at a time; a cue that is more than a few seconds late is skipped silently.
 */
class BingoCoach(private val rounds: Int = nl.ergobuddy.core.group.BingoDraw.ROUNDS) {
    private val thirty = HashSet<Int>()
    private val roundDone = HashSet<Int>()
    private val draw = HashSet<Int>()
    private var doneSaid = false
    private var lastCueAt: Long? = null
    private var busyUntil = Long.MIN_VALUE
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
        busyUntil = nowMs + clipMs(chosen) + SPEAKER_MARGIN_MS
        lastWasHit = false
        return listOf(chosen)
    }

    /** "Bingo!", "Dubbele bingo!" or "Triple bingo!" for a hit that made the streak [streak] long ("Bingo!" again from the fourth); [ageMs] is how long ago the hit was. */
    fun onHit(streak: Int, ageMs: Long, nowMs: Long): List<BingoCue> {
        val cue = when {
            streak <= 0 -> return emptyList()
            streak == 1 -> BingoCue.BINGO
            streak == 2 -> BingoCue.DOUBLE_BINGO
            streak == 3 -> BingoCue.TRIPLE_BINGO
            else -> BingoCue.BINGO
        }
        if (ageMs > HIT_FRESH_MS) return emptyList()
        // the speaker is still busy with the line before: this one is dropped, not queued (a queue would make the lines run behind the strokes and keep the music down)
        if (nowMs < busyUntil) return emptyList()
        lastCueAt = nowMs
        busyUntil = nowMs + clipMs(cue) + SPEAKER_MARGIN_MS
        lastWasHit = true
        return listOf(cue)
    }

    companion object {
        /** How long the clip of a cue is (the recorded clips measure 0.7 s "Bingo!", 1.0 s "Dubbele bingo!", 1.3 s "Nog dertig seconden.", 2.5 s the line of the end of a round). */
        fun clipMs(cue: BingoCue): Long = when (cue) {
            BingoCue.BINGO -> 700L
            BingoCue.DOUBLE_BINGO -> 1_000L
            BingoCue.TRIPLE_BINGO -> 950L
            BingoCue.THIRTY_SECONDS -> 1_300L
            BingoCue.NEW_DRAW -> 900L
            BingoCue.ROUND_DONE -> 2_500L
            BingoCue.DONE -> 1_500L
        }

        const val SPEAKER_MARGIN_MS = 100L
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
