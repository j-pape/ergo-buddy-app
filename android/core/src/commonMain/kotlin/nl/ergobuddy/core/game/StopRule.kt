package nl.ergobuddy.core.game

/**
 * What stopping means in every game that steers by effort, from one place so that they all feel alike: no stroke for [QUIET_FACTOR] times a stroke of this rower
 * (at least [QUIET_MIN_MS]) is stopping; then the effort falls away to nothing in [FALL_MS], and with the next stroke it is back at once. The stroke time is learned
 * from the strokes (about two thirds old, one third new). The effort of the meter itself goes "no data" after 6,5 s; this rule starts earlier and fades instead.
 *
 * [requireStart]: a rower who has not made a single stroke by [NO_START_MS] has not started, and that counts as stopping too (for a game where no data means
 * "stay where you are", such as Schatduiken); without it nothing is known before the first stroke and nothing fades.
 *
 * Feed [follow] on every update with the time since the start of the game; ask [remaining] (1 while rowing, 0 when it has faded) or [percent].
 */
class StopRule(private val requireStart: Boolean = false) {
    /** How long a stroke of this rower takes now, in ms. */
    var strokeMs = 2_700.0; private set
    private var lastCount = -1
    private var lastStrokeMs = -1L
    private var lastPercent: Double? = null

    fun follow(elapsedMs: Long, effort: Effort) {
        effort.percent?.let { lastPercent = it }
        val count = effort.strokes
        if (lastCount < 0) {
            lastCount = count
            effort.lastStrokeAgoMs?.let { lastStrokeMs = elapsedMs - it }
            return
        }
        if (count > lastCount) {
            val at = elapsedMs - (effort.lastStrokeAgoMs ?: 0L)
            if (lastStrokeMs >= 0 && count - lastCount == 1) {
                val interval = at - lastStrokeMs
                if (interval in 800L..8_000L) strokeMs = strokeMs * 0.6 + interval * 0.4
            }
            lastStrokeMs = at
            lastCount = count
        }
    }

    /** How long without a stroke is still rowing. */
    val allowedMs: Double get() = maxOf(QUIET_MIN_MS.toDouble(), QUIET_FACTOR * strokeMs)

    /** How long it is quiet at [elapsedMs]: since the last stroke, or (without one) since the start, counted so that [NO_START_MS] is when a rower who has not started starts to fade. */
    fun quietMs(elapsedMs: Long): Double =
        if (lastStrokeMs >= 0) (elapsedMs - lastStrokeMs).toDouble() else if (requireStart) elapsedMs - (NO_START_MS - allowedMs) else 0.0

    /** 1 while rowing, falling to 0 in [FALL_MS] once it is quiet for longer than [allowedMs]. */
    fun remaining(elapsedMs: Long): Double = 1.0 - ((quietMs(elapsedMs) - allowedMs) / FALL_MS).coerceIn(0.0, 1.0)

    /** The effort to use, in percent of the FTP: the smoothed effort (its last value when it is "no data" but the rower has not stopped) times [remaining]; 0 when nothing is known. */
    fun percent(elapsedMs: Long, effort: Effort): Double = (effort.percent ?: lastPercent ?: 0.0) * remaining(elapsedMs)

    companion object {
        const val QUIET_FACTOR = 1.4
        const val QUIET_MIN_MS = 3_500L
        const val FALL_MS = 2_500.0
        const val NO_START_MS = 15_000.0
    }
}
