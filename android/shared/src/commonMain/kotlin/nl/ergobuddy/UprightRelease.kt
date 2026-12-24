package nl.ergobuddy

/** How long the phone has to be held upright before the screen follows. */
private const val HOLD_MS = 1_000L
private const val UPRIGHT_DEGREES = 30

/**
 * Turns the readings of an orientation sensor into one call to [release], once the phone has been upright for a moment.
 *
 * @param after runs the action after the delay; returns what cancels it
 */
class UprightRelease(private val after: (Long, () -> Unit) -> (() -> Unit), private val release: () -> Unit) {
    private var cancel: (() -> Unit)? = null

    /** [degrees] the phone is turned from upright, 0..359; negative when it lies flat or the sensor cannot tell. */
    fun turned(degrees: Int) {
        val upright = degrees >= 0 && (degrees <= UPRIGHT_DEGREES || degrees >= 360 - UPRIGHT_DEGREES)
        if (!upright) stop()
        else if (cancel == null) cancel = after(HOLD_MS) { cancel = null; release() }
    }

    fun stop() {
        cancel?.invoke()
        cancel = null
    }
}
