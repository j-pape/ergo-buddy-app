package nl.ergobuddy.core.command

import kotlin.math.PI
import kotlin.math.sin

/** How a heart of Commando moves when the life is lost: it jumps up in size, wiggles and settles as an empty, cracked heart. */
object HeartMotion {
    const val LOSS_MS = 900L

    /** The size [sinceMs] after the loss; 1 before and after. */
    fun scale(sinceMs: Long): Float {
        val p = part(sinceMs) ?: return 1f
        return 1f + 0.45f * sin(PI.toFloat() * p)
    }

    /** The tilt in degrees: to and fro, dying out. */
    fun tilt(sinceMs: Long): Float {
        val p = part(sinceMs) ?: return 0f
        return 18f * sin(6f * PI.toFloat() * p) * (1f - p)
    }

    /** How far the little pieces have flown, 0..1; null when there are none. */
    fun pieces(sinceMs: Long): Float? = part(sinceMs)

    private fun part(sinceMs: Long): Float? = if (sinceMs < 0L || sinceMs >= LOSS_MS) null else sinceMs / LOSS_MS.toFloat()
}
