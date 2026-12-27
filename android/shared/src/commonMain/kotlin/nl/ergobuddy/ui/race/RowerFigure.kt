package nl.ergobuddy.ui.race

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import nl.ergobuddy.core.race.RowerMotion
import kotlin.math.max

/**
 * The little rower of the logo on his machine, in the lanes of Race. One replaceable component: [drawRower] draws one participant, from a position, the colours,
 * whether it is the own one, whether it is the ghost (40 percent) and the phase of the stroke and the stroke rate. Nothing in the lanes knows how the figure is
 * drawn; the movement is in `core/race/RowerMotion.kt` (ported from the commercial), the drawing and the colours here, in the order of the design: from the back
 * to the front.
 *
 * The box is 100 x 60, x to the right (the racing direction). The measuring point on the metre scale is the front of the machine ([MEASURING_X],
 * [MEASURING_Y]): the figure is placed so that this point lies on the distance of the rower, and the little surge within a stroke is only drawn, never added to
 * the distance. Nothing is allocated while drawing: lines, circles and rounded rectangles only, the joints go into the scratch array of the [RowerPainter].
 */
object RowerLook {
    const val BOX_W = 100f
    const val BOX_H = 60f
    const val MEASURING_X = 99f
    const val MEASURING_Y = 52f

    /** Where the left side of the figure is when the measuring point lies at [anchorX]: the front of the machine is on the distance, the figure never slides before or behind it. */
    fun leftOf(anchorX: Float, width: Float): Float = anchorX - MEASURING_X * width / BOX_W

    /** How far the whole figure surges within a stroke, in box units (drawn only). */
    const val SURGE = 3f

    val Ink = Color(0xFF1F1B3A)
    val Handle = Color(0xFFFF9A4A)
    val OwnFill = Color(0xFFFF9A4A)
    val OwnRing = Color(0xFFFFC84A)
    val GhostHead = Color(0xFFCFCADE)
    const val GHOST_SHARE = 0.4f

    const val RAIL = 4f
    const val TORSO = 6.2f
    const val LEG = 5.2f
    const val LEG_EDGE = 7.4f
    const val SHOE = 4f
    const val ARM = 3.6f
    const val ARM_EDGE = 5.6f
    const val CHAIN = 1.5f
    const val HANDLE = 3f
    const val HEAD_R = 6.8f
    const val OWN_RING = 3.8f
    const val OTHER_RING = 2.5f
}

/** Holds what drawing needs between frames, so that nothing is made per frame. One per canvas. */
class RowerPainter {
    internal val joints = FloatArray(RowerMotion.JOINTS)
}

/**
 * Draws one rower. [anchorX] is the place of the rower along the lane (the metres) and [centreY] the middle of the lane; [width] is the width of the box of the
 * figure. [laneColour] is the colour of the lane under it (the edges round the limbs, and what a ghost fades into), [headColour] the colour of the avatar.
 */
fun DrawScope.drawRower(
    painter: RowerPainter, anchorX: Float, centreY: Float, width: Float, phase: Float, rate: Float, laneColour: Color, headColour: Color, own: Boolean, ghost: Boolean,
) {
    val k = width / RowerLook.BOX_W
    val j = painter.joints
    RowerMotion.pose(phase.toDouble(), rate.toDouble(), j)
    val surge = RowerLook.SURGE * RowerMotion.surge(phase.toDouble(), rate.toDouble()).toFloat()
    val x0 = RowerLook.leftOf(anchorX, width) + surge * k
    val y0 = centreY - RowerLook.BOX_H * k / 2f

    // a ghost is the whole figure at 40 percent: every colour is mixed with the lane once, so that where limbs overlap nothing gets darker
    fun c(color: Color): Color = if (ghost) lerp(laneColour, color, RowerLook.GHOST_SHARE) else color
    val ink = c(RowerLook.Ink)
    fun px(i: Int) = x0 + j[i] * k
    fun py(i: Int) = y0 + j[i + 1] * k
    fun bx(x: Float) = x0 + x * k
    fun by(y: Float) = y0 + y * k
    fun line(color: Color, from: Offset, to: Offset, w: Float, cap: StrokeCap = StrokeCap.Round) = drawLine(color, from, to, strokeWidth = max(1f, w * k), cap = cap)

    // 1. the rail, the flywheel, the foot plate and the seat under the hip
    line(ink, Offset(bx(6f), by(53f)), Offset(bx(94f), by(53f)), RowerLook.RAIL)
    drawCircle(ink, 10f * k, Offset(bx(89f), by(42f)))
    drawRoundRect(ink, Offset(bx(74f), by(47.5f)), Size(9f * k, 3.5f * k), CornerRadius(1.75f * k))
    drawRoundRect(ink, Offset(px(RowerMotion.HIP) - 7f * k, by(47f)), Size(14f * k, 4f * k), CornerRadius(2f * k))
    // 2. the chain from the hand to the flywheel
    line(ink, Offset(px(RowerMotion.HAND), py(RowerMotion.HAND)), Offset(bx(82f), by(40f)), RowerLook.CHAIN)
    // 3. the torso
    line(ink, Offset(px(RowerMotion.HIP), py(RowerMotion.HIP)), Offset(px(RowerMotion.SHOULDER), py(RowerMotion.SHOULDER)), RowerLook.TORSO)
    // 4. the edge in the colour of the lane, flat ends, from a third of the thigh along the knee to the foot: the leg stands out against the torso
    val hipX = px(RowerMotion.HIP); val hipY = py(RowerMotion.HIP)
    val kneeX = px(RowerMotion.KNEE); val kneeY = py(RowerMotion.KNEE)
    val footX = px(RowerMotion.FOOT); val footY = py(RowerMotion.FOOT)
    val thirdX = hipX + (kneeX - hipX) / 3f; val thirdY = hipY + (kneeY - hipY) / 3f
    line(laneColour, Offset(thirdX, thirdY), Offset(kneeX, kneeY), RowerLook.LEG_EDGE, StrokeCap.Butt)
    line(laneColour, Offset(kneeX, kneeY), Offset(footX, footY), RowerLook.LEG_EDGE, StrokeCap.Butt)
    // 5. the leg and the shoe
    line(ink, Offset(hipX, hipY), Offset(kneeX, kneeY), RowerLook.LEG)
    line(ink, Offset(kneeX, kneeY), Offset(footX, footY), RowerLook.LEG)
    line(ink, Offset(footX, footY), Offset(px(RowerMotion.TOE), py(RowerMotion.TOE)), RowerLook.SHOE)
    // 6. the edge along the arm and the arm
    val shX = px(RowerMotion.SHOULDER); val shY = py(RowerMotion.SHOULDER)
    val elX = px(RowerMotion.ELBOW); val elY = py(RowerMotion.ELBOW)
    val handX = px(RowerMotion.HAND); val handY = py(RowerMotion.HAND)
    line(laneColour, Offset(shX, shY), Offset(elX, elY), RowerLook.ARM_EDGE)
    line(laneColour, Offset(elX, elY), Offset(handX, handY), RowerLook.ARM_EDGE)
    line(ink, Offset(shX, shY), Offset(elX, elY), RowerLook.ARM)
    line(ink, Offset(elX, elY), Offset(handX, handY), RowerLook.ARM)
    // 7. the handle: a little vertical stroke
    line(c(RowerLook.Handle), Offset(handX, handY - 3.2f * k), Offset(handX, handY + 3.2f * k), RowerLook.HANDLE)
    // 8. the head: the own one is orange with a yellow ring, the others have the colour of their avatar in a dark ring, the ghost one grey
    val hx = px(RowerMotion.HEAD); val hy = py(RowerMotion.HEAD)
    if (ghost) {
        drawCircle(c(RowerLook.GhostHead), RowerLook.HEAD_R * k, Offset(hx, hy))
    } else if (own) {
        drawCircle(RowerLook.OwnRing, RowerLook.HEAD_R * k, Offset(hx, hy))
        drawCircle(RowerLook.OwnFill, (RowerLook.HEAD_R - RowerLook.OWN_RING) * k, Offset(hx, hy))
    } else {
        drawCircle(ink, RowerLook.HEAD_R * k, Offset(hx, hy))
        drawCircle(headColour, (RowerLook.HEAD_R - RowerLook.OTHER_RING) * k, Offset(hx, hy))
    }
}
