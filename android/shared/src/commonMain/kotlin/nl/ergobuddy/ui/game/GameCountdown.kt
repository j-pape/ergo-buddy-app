package nl.ergobuddy.ui.game

/**
 * What one look at a [GameCountdown] gives: the second to show (null = no countdown to show), the number to say now (3, 2 or 1, null = nothing) and, only on the
 * first look of a countdown, how long it is until the go.
 */
data class CountdownLook(val left: Int?, val say: Int?, val beginsGoInMs: Long? = null)

/**
 * The countdown of a game up to the go.
 *
 * In a group ([startsInMs] given) every look asks how long it still is until the shared start, so the number follows the shared clock whatever the rowing
 * machine sends and however its clock runs. Solo, the go is [soloMs] after the first look, on a clock of the source that also runs while the machine is
 * silent. The go itself is fixed once, on the clock of the source ([goMs]), and never moves again. The shown number never counts back and never skips a
 * second when the shared clock is corrected; a start that was taken back and given again (more than a second later) counts down anew.
 */
class GameCountdown(private val startsInMs: (() -> Long?)?, private val soloMs: Long) {
    /** The go on the clock of the source; null until it has passed (or while the source has not sent anything yet). */
    var goMs: Long? = null
        private set

    /** True when the start is shared with a group: the countdown then runs without waiting for the machine. */
    val shared: Boolean get() = startsInMs != null

    private var soloGoMs: Long? = null
    private var shown: Int? = null
    private var said: Int? = null

    /** [clock] is the clock of the source running on through silences, null before its first sample. */
    fun look(clock: Long?): CountdownLook {
        if (goMs != null) return NOTHING
        val remaining = if (startsInMs != null) {
            startsInMs.invoke() ?: return CountdownLook(shown, null)
        } else {
            if (clock == null) return NOTHING
            (soloGoMs ?: (clock + soloMs).also { soloGoMs = it }) - clock
        }
        if (remaining <= 0) {
            if (clock != null) goMs = clock + remaining
            return NOTHING
        }
        val target = ((remaining + 999) / 1000).toInt()
        val before = shown
        // the first look, or a new start
        val begins = before == null || target > before + 1
        if (begins) said = null
        val left = if (before == null || begins) target else target.coerceIn(before - 1, before)
        shown = left
        val say = left.takeIf { it in 1..3 && it != said }
        if (say != null) said = say
        return CountdownLook(left, say, remaining.takeIf { begins })
    }

    /** Forgets the countdown: another game is drawn. */
    fun reset() {
        goMs = null
        soloGoMs = null
        shown = null
        said = null
    }

    private companion object {
        val NOTHING = CountdownLook(null, null)
    }
}
