package nl.ergobuddy.core.command

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * What the drill sergeant of Commando is doing. Nothing here knows the words of an order: an order with and one without "commando" look and move the same.
 */
enum class CommandMood { MEASURING, ORDER, DONE, HEARD, FOOLED, MISSED }

/**
 * The pose of the sergeant as numbers, in the coordinates of his drawing (150 x 250, standing), so that a change of mood can be mixed and nothing jumps.
 * Everything is written into an array of the caller.
 */
object SergeantMotion {
    /** The mouth open round, for calling: 0..1. */
    const val MOUTH = 0

    /** The big laughing mouth and the closed eyes: 0..1. */
    const val LAUGH = 1

    /** The closed mouth: 1 smiles, -1 is down. */
    const val SMILE = 2
    const val HAND_X = 3
    const val HAND_Y = 4

    /** The megaphone in the hand: 0..1. */
    const val MEGAPHONE = 5

    /** The thumb up on the hand: 0..1. */
    const val THUMB = 6

    /** The eyebrows: 1 stern, 0 friendly. */
    const val BROW = 7

    /** The eyelids: 0 open, 1 shut. */
    const val LIDS = 8
    const val HEAD_X = 9
    const val HEAD_Y = 10
    const val BODY_Y = 11

    /** Tears of laughter: 0..1. */
    const val TEARS = 12

    /** The whistle: 0 hangs on its cord, 1 is at the mouth. */
    const val WHISTLE = 13

    /** The lines of sound next to the megaphone or whistle: 0..1. */
    const val SOUND = 14

    /** The other hand, on the far side from the megaphone. */
    const val OFF_X = 15
    const val OFF_Y = 16

    /** Bent knees: how far the upper body is down. */
    const val CROUCH = 17
    const val SIZE = 18

    /** How often he slaps his knee, per second, while he laughs. */
    const val SLAPS_PER_S = 2.2f

    /** How long he calls an order: the same for every order. */
    const val CALL_MS = 1800L
    const val LOWER_MS = 320L
    const val BLINK_EVERY_MS = 3700L
    const val BLINK_MS = 140L
    const val WHISTLE_EVERY_MS = 9000L
    const val WHISTLE_MS = 1400L

    /** Three nods: the last ends with the head up again. */
    private const val HEARD_NODS_S = 3f / (2f * 0.85f)

    /**
     * The pose [sinceMs] after [mood] began, at [clockMs] of the running clock (breathing, blinking, the whistle). With [still] nothing moves by itself.
     */
    fun pose(mood: CommandMood, sinceMs: Long, clockMs: Long, still: Boolean, out: FloatArray) {
        val since = sinceMs.coerceAtLeast(0L)
        val t = since / 1000f
        rest(out)
        when (mood) {
            CommandMood.MEASURING -> {
                out[SMILE] = 1f
                if (!still) whistle(clockMs, out)
            }
            CommandMood.ORDER -> {
                out[BROW] = 1f
                out[MEGAPHONE] = 1f
                // from calling (the megaphone up, the mouth going with the words) to waiting (lowered, watching), in one movement
                val lowered = if (still) 0f else smooth((since - CALL_MS) / LOWER_MS.toFloat())
                val calling = 1f - lowered
                out[HAND_X] = 112f + 16f * lowered
                out[HAND_Y] = 84f + 66f * lowered
                out[MOUTH] = if (still) 1f else (0.7f + 0.3f * wave(t * 4.5f)) * calling
                out[SOUND] = calling
                out[BROW] = 1f - 0.4f * lowered
                if (!still) {
                    out[HEAD_Y] = 1.2f * wave(t * 4.5f) * calling
                    out[HEAD_X] = 2f * wave((t - CALL_MS / 1000f) * 0.35f) * lowered
                }
            }
            CommandMood.DONE -> {
                out[HAND_X] = 132f
                out[HAND_Y] = 94f
                // the other hand on his hip
                out[OFF_X] = 36f
                out[OFF_Y] = 154f
                out[THUMB] = 1f
                out[SMILE] = 1f
                if (!still && t < 1f) {
                    // the thumb pumps twice
                    out[HAND_Y] = 94f - 9f * abs(wave(t))
                    out[BODY_Y] = -2f * abs(wave(t))
                }
            }
            CommandMood.HEARD -> {
                out[SMILE] = 1f
                // the hands calmly on the hips
                out[HAND_X] = 108f
                out[HAND_Y] = 156f
                out[OFF_X] = 34f
                out[OFF_Y] = 156f
                if (!still && t < HEARD_NODS_S) {
                    // three calm nods with the eyes half shut
                    val nod = abs(wave(t * 0.85f))
                    out[HEAD_Y] = 6f * nod
                    out[LIDS] = 0.75f * nod
                }
            }
            CommandMood.FOOLED -> {
                out[LAUGH] = 1f
                out[TEARS] = 1f
                // bent over with laughing: one hand on his belly, the other slaps his knee
                out[HAND_X] = 104f
                out[HAND_Y] = 200f
                out[OFF_X] = 62f
                out[OFF_Y] = 142f
                out[CROUCH] = 9f
                if (!still) {
                    out[HAND_Y] = 200f - 22f * abs(wave(t * SLAPS_PER_S / 2f))
                    out[HAND_X] = 104f + 14f * abs(wave(t * SLAPS_PER_S / 2f))
                    out[HEAD_Y] = 2.5f * wave(t * 3.2f)
                    out[BODY_Y] = 1.5f * wave(t * 3.2f + 0.2f)
                    out[HEAD_X] = 1.5f * wave(t * 1.1f)
                }
            }
            CommandMood.MISSED -> {
                out[SMILE] = -1f
                out[BROW] = 0.4f
                out[HAND_X] = 108f
                out[HAND_Y] = 156f
                out[OFF_X] = 34f
                out[OFF_Y] = 156f
                if (!still && t < 1.6f) out[HEAD_X] = 6f * wave(t * 1.6f) * (1f - t / 1.6f)
            }
        }
        if (!still) {
            out[BODY_Y] += 1.2f * wave(clockMs / 3200f)
            if (mod(clockMs, BLINK_EVERY_MS) < BLINK_MS) out[LIDS] = 1f
        }
    }

    private fun rest(out: FloatArray) {
        out.fill(0f, 0, SIZE)
        out[HAND_X] = 122f
        out[HAND_Y] = 168f
        out[OFF_X] = 18f
        out[OFF_Y] = 168f
    }

    /** Now and then he takes the whistle to his mouth and blows. */
    private fun whistle(clockMs: Long, out: FloatArray) {
        val at = mod(clockMs, WHISTLE_EVERY_MS) - (WHISTLE_EVERY_MS - WHISTLE_MS)
        if (at < 0) return
        val p = at / WHISTLE_MS.toFloat()
        val up = smooth((minOf(p, 1f - p) / 0.25f).coerceIn(0f, 1f))
        out[WHISTLE] = up
        out[HAND_X] += (84f - out[HAND_X]) * up
        out[HAND_Y] += (90f - out[HAND_Y]) * up
        out[SOUND] = if (p > 0.3f && p < 0.7f && (at / 120L) % 2L == 0L) 1f else 0f
    }

    private fun mod(a: Long, b: Long): Long = ((a % b) + b) % b

    private fun wave(cycles: Float): Float = sin(cycles * 2f * PI.toFloat())

    fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}

/** Keeps the sergeant between the frames: a new mood is reached from the pose he is in, over [BLEND_MS]. No allocation per frame. */
class SergeantAnimator {
    val pose = FloatArray(SergeantMotion.SIZE)
    private val from = FloatArray(SergeantMotion.SIZE)
    private val target = FloatArray(SergeantMotion.SIZE)
    private var mood: CommandMood? = null
    private var began = 0L
    private var changedAt = 0L

    /** [sinceMs] is when [newMood] began, on the clock [clockMs]; a new value is a new call, also in the same mood. */
    fun update(newMood: CommandMood, sinceMs: Long, clockMs: Long, still: Boolean): FloatArray {
        val first = mood == null
        if (newMood != mood || sinceMs != began) {
            pose.copyInto(from)
            mood = newMood
            began = sinceMs
            changedAt = if (first) clockMs - BLEND_MS else clockMs
        }
        SergeantMotion.pose(newMood, clockMs - sinceMs, clockMs, still, target)
        val w = if (still || first) 1f else SergeantMotion.smooth((clockMs - changedAt) / BLEND_MS.toFloat())
        for (i in pose.indices) pose[i] = if (w >= 1f) target[i] else from[i] + (target[i] - from[i]) * w
        return pose
    }

    companion object {
        const val BLEND_MS = 380L
    }
}
