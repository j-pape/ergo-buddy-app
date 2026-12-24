package nl.ergobuddy.core.celebration

import kotlin.random.Random

/** The animations that can celebrate a completed workout. Drawn by the UI; this module only knows which one is next. */
enum class CelebrationKind {
    CONFETTI_CANNONS,
    UNICORN,
    FIREWORKS,
    ROWING_BOAT,
    BALLOONS,
    TROPHY,
}

/** Total length of a celebration in milliseconds (the UI may stop earlier when the user taps). */
const val CELEBRATION_DURATION_MS = 5_000L

/** How long the still version stays when the system animations are off. */
const val CELEBRATION_STILL_MS = 2_500L

/** Picks the next celebration at random, never the same one twice in a row ([last] is the previous pick; null = nothing played yet). */
class CelebrationPicker(private val random: Random = Random.Default, var last: CelebrationKind? = null) {
    fun next(): CelebrationKind {
        val all = CelebrationKind.entries
        val previous = last
        val pool = if (previous == null) all else all.filter { it != previous }
        return pool[random.nextInt(pool.size)].also { last = it }
    }
}
