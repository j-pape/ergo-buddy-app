package nl.ergobuddy.core.slingshot

import kotlin.math.sqrt

/** What the coach says in Slingshot. */
enum class SlingshotCue { ROUND_START, TEN_SECONDS, SHOT, REST, LAST_ROUND_NEXT, DONE }

/**
 * When the coach speaks in Slingshot: pure timing, the words are in `VoiceTemplates`. Give it every state of the game in order ([onState]).
 *
 * - Every moment fires once; at most one cue per look, the most important first (the shot, the round start, the ten seconds, the rest line).
 * - A cue that is more than a few seconds late (a Bluetooth gap, a looked-away screen) is skipped silently, never said late; nothing is said twice.
 * - Two cues closer than [MIN_GAP_MS] do not both play: the later, less important one is dropped.
 * - The rest line waits for the shot to land ([landingMs]); after the last round the closing line comes in its place, there is no rest line.
 * - Nothing after a stop: the owner stops calling [onState].
 *
 * @param releaseHoldMs in a group the release waits at most this long for the others' distances; the shot, and everything after it, is that much later
 */
class SlingshotCoach(private val rounds: Int = SlingshotConfig.ROUNDS, private val releaseHoldMs: Long = 0) {
    private val started = HashSet<Int>()
    private val ten = HashSet<Int>()
    private val shot = HashSet<Int>()
    private val rest = HashSet<Int>()
    private var doneSaid = false
    private var lastCueAt: Long? = null

    /** Cue for the state of the game at [state]; [nowMs] is any clock that runs on (the game's own is fine). */
    fun onState(state: SlingshotState, nowMs: Long): List<SlingshotCue> {
        var best: Pair<Int, SlingshotCue>? = null
        fun candidate(priority: Int, cue: SlingshotCue) { val b = best; if (b == null || priority > b.first) best = priority to cue }

        when (state.phase) {
            SlingshotPhase.PULLING -> {
                val r = state.round
                if (r >= 1 && started.add(r) && state.msInPhase <= STALE_MS) candidate(P_START, SlingshotCue.ROUND_START)
                if (r >= 1 && state.msLeftInPhase <= TEN_MS && ten.add(r) && state.msLeftInPhase >= TEN_MS - STALE_MS) candidate(P_TEN, SlingshotCue.TEN_SECONDS)
            }
            SlingshotPhase.REST, SlingshotPhase.FINISHED -> {
                val r = state.round.takeIf { it >= 1 } ?: state.finished.size
                val into = state.msInPhase - releaseHoldMs
                if (r >= 1 && into >= 0 && shot.add(r) && into <= STALE_MS) candidate(P_SHOT, SlingshotCue.SHOT)
                val metres = state.finished.lastOrNull { it.round == r }?.metres ?: 0
                val due = landingMs(metres) + AFTER_LANDING_MS
                if (r >= 1 && into >= due) {
                    if (state.phase == SlingshotPhase.FINISHED) {
                        if (!doneSaid) { doneSaid = true; if (into - due <= REST_STALE_MS) candidate(P_REST, SlingshotCue.DONE) }
                    } else if (rest.add(r) && into - due <= REST_STALE_MS) {
                        candidate(P_REST, if (r == rounds - 1) SlingshotCue.LAST_ROUND_NEXT else SlingshotCue.REST)
                    }
                }
            }
            SlingshotPhase.WAITING -> Unit
        }
        val chosen = best?.second ?: return emptyList()
        if (lastCueAt?.let { nowMs - it < MIN_GAP_MS } == true) return emptyList()
        lastCueAt = nowMs
        return listOf(chosen)
    }

    companion object {
        const val TEN_MS = 10_000L
        const val STALE_MS = 3_000L
        const val REST_STALE_MS = 5_000L
        const val MIN_GAP_MS = 1_200L
        const val AFTER_LANDING_MS = 600L

        private const val P_SHOT = 90
        private const val P_START = 80
        private const val P_TEN = 70
        private const val P_REST = 50

        /** About when a shot of [metres] has landed, after its release: the snap (about a second) plus the flight, which the picture takes as 2.1 s times the root of d over 340. */
        fun landingMs(metres: Int): Long = 1_000L + (2_100 * sqrt(metres.coerceAtLeast(0) / 340.0)).toLong()
    }
}
