package nl.ergobuddy.ui.slingshot

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import nl.ergobuddy.core.slingshot.SlingshotModel
import nl.ergobuddy.core.slingshot.SlingshotModel.AIM_X
import nl.ergobuddy.core.slingshot.SlingshotModel.AIM_Y
import nl.ergobuddy.core.slingshot.SlingshotModel.RW
import nl.ergobuddy.core.slingshot.SlingshotModel.StonePhase
import nl.ergobuddy.core.slingshot.SlingshotModel.TIPL_X
import nl.ergobuddy.core.slingshot.SlingshotModel.TIPL_Y
import nl.ergobuddy.core.slingshot.SlingshotModel.TIPR_X
import nl.ergobuddy.core.slingshot.SlingshotModel.TIPR_Y
import nl.ergobuddy.core.slingshot.SlingshotModel.smoother
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The stone of somebody else in a group: flies with the own one, [metres] far; [flag] = its landing gets a flag, else a dot. */
class GroupStone(val id: String, val metres: Int, val colour: Color, val initials: String, val flag: Boolean) {
    private var made: SlingshotModel.Shot? = null

    /** Its flight from the same pull as the own stone. */
    internal fun shot(px: Double): SlingshotModel.Shot = made?.takeIf { it.px == px } ?: SlingshotModel.Shot(px, maxOf(1.0, metres.toDouble())).also { made = it }
}

/** What the painter shows in one frame. [t] is the time to the release in seconds (negative while pulling), as in the model of the design. */
class SlingshotFrameInput {
    var t = -3.0
    var reduced = false
    var tensionOverride: Double? = null
    /** The shot of the round that ended last; null before the first. */
    var flight: SlingshotModel.Flight? = null
    var pullPx = 58.0
    var tension = 0.0
    var tauS = 99.0
    var slack = true
    var strong = false
    /** The ghost of the previous attempt (the pull length it had at this moment), or null. */
    var ghostPx: Double? = null
    var ghostAlpha = 1f
    /** A group: the others' stones of this shot, and who of them left together with the own one (the rest is only seen where it lands). */
    var others: List<GroupStone> = emptyList()
    var inFlight: Set<String> = emptySet()
}

/**
 * Draws the scene of Slingshot in the 822 x 369 design units of the prototype (designs/slingshot/definitief/prototype.html, block VIEW), scaled to the
 * canvas. One instance per screen; nothing is allocated per frame (paths, stones and the camera are reused).
 */
class SlingshotPainter(private val measurer: TextMeasurer, font: androidx.compose.ui.text.font.FontFamily?, lastTimeText: String, youText: String) {
    private val family = font
    private val cam = SlingshotModel.Camera()
    private val stone = SlingshotModel.Stone()
    private val tmp = SlingshotModel.Stone()
    private val path = Path()
    private val ink = Color(0xFF1F1B3A)
    private val mute = Color(0xFF5F5A7E)
    private val labels = (0..1500 step 50).associateWith { measurer.measure(it.toString(), TextStyle(fontFamily = font, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF5A3A10), textAlign = TextAlign.Center)) }
    private val ghostLabel = measurer.measure(lastTimeText, TextStyle(fontFamily = font, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = mute, textAlign = TextAlign.Center))
    private val jijLabel = measurer.measure(youText, TextStyle(fontFamily = font, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = ink))

    private fun tens(f: Double): Color {
        val a = floatArrayOf(255f, 154f, 74f); val b = floatArrayOf(217f, 71f, 43f); val c = floatArrayOf(150f, 20f, 40f)
        val from = if (f < .5) a else b; val to = if (f < .5) b else c; val u = (if (f < .5) f / .5 else (f - .5) / .5).toFloat()
        return Color((from[0] + (to[0] - from[0]) * u) / 255f, (from[1] + (to[1] - from[1]) * u) / 255f, (from[2] + (to[2] - from[2]) * u) / 255f)
    }

    private fun DrawScope.stone(x: Float, y: Float, r: Float, ghost: Boolean) {
        val lw = max(2f, r * .145f)
        if (ghost) {
            drawCircle(mute, r, Offset(x, y), style = Stroke(lw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5f, 4f))))
            return
        }
        drawCircle(Color(0xFF8B8AA3), r, Offset(x, y))
        drawCircle(ink, r, Offset(x, y), style = Stroke(lw))
        for (dx in floatArrayOf(-.35f, .35f)) drawCircle(ink, r * .13f, Offset(x + dx * r, y - .1f * r))
        path.reset()
        // a calm mouth: the lower arc of a circle
        path.addArc(androidx.compose.ui.geometry.Rect(x - r * .4f, y + r * .3f - r * .4f, x + r * .4f, y + r * .3f + r * .4f), 27f, 126f)
        drawPath(path, ink, style = Stroke(max(1.6f, r * .12f), cap = StrokeCap.Round))
    }

    private fun DrawScope.band(ax: Float, ay: Float, bx: Float, by: Float, f: Double, th: Float, amp: Float, ph: Float) {
        path.reset()
        val n = 18
        for (i in 0..n) {
            val u = i / n.toFloat()
            val x = ax + (bx - ax) * u
            val y = ay + (by - ay) * u + sin(u * PI.toFloat() * 7 + ph) * amp * sin(u * PI.toFloat())
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tens(f), style = Stroke(th, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.fork(fx: Float, gy: Float, sc: Float) {
        translate(fx, gy + 2 * sc) {
            scale(sc, sc, Offset.Zero) {
                translate(-80f, -126f) {
                    stroke(Color(0xFF8A5A2A), 40f, 80f, 126f, 80f, 70f, StrokeCap.Butt)
                    stroke(Color(0xFF9A6A34), 28f, 80f, 78f, 38f, 14f, StrokeCap.Round)
                    stroke(Color(0xFF7A4A1E), 28f, 80f, 78f, 124f, 28f, StrokeCap.Round)
                    stroke(Color(0xFF5A3410), 12f, 62f, 126f, 98f, 126f, StrokeCap.Round)
                    drawCircle(Color(0xFF5A3410), 11f, Offset(38f, 14f))
                    drawCircle(Color(0xFF4A2A0C), 11f, Offset(124f, 28f))
                }
            }
        }
    }

    /** Text measured in px, drawn in design units: scaled back by the density around its own place. */
    private fun DrawScope.label(layout: androidx.compose.ui.text.TextLayoutResult, x: Float, y: Float, color: Color, alpha: Float, center: Boolean) {
        scale(1f / density, 1f / density, Offset(x, y)) {
            drawText(layout, color = color, alpha = alpha, topLeft = Offset(x - if (center) layout.size.width / 2f else 0f, y))
        }
    }

    private fun DrawScope.stroke(c: Color, w: Float, x1: Float, y1: Float, x2: Float, y2: Float, cap: StrokeCap) =
        drawLine(c, Offset(x1, y1), Offset(x2, y2), strokeWidth = w, cap = cap)

    private val initialLabels = HashMap<String, androidx.compose.ui.text.TextLayoutResult>()

    private fun initials(text: String) = initialLabels.getOrPut(text) { measurer.measure(text, TextStyle(fontFamily = family, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center)) }

    /** The others of a group: small stones with initials in the air; where they land a flag (the top three and the neighbours) or a dot. */
    private fun DrawScope.others(f: SlingshotFrameInput, own: SlingshotModel.Shot, t: Double, rs: Float, gy: Float) {
        var flags = 0
        for (other in f.others) {
            val shot = other.shot(own.px)
            val landed = t >= shot.landingT
            if (!landed && other.id !in f.inFlight) continue
            SlingshotModel.stoneAt(shot, maxOf(0.0, t), f.reduced, tmp)
            val x = SlingshotModel.screenX(cam, tmp.x).toFloat()
            val y = SlingshotModel.screenY(cam, tmp.y).toFloat()
            val r = rs * .62f
            if (!landed) {
                drawCircle(other.colour, r, Offset(x, y))
                drawCircle(ink, r, Offset(x, y), style = Stroke(1.6f))
                if (r > 6f) label(initials(other.initials), x, y - 6f, ink, 1f, center = true)
                continue
            }
            val lx = SlingshotModel.screenX(cam, shot.d).toFloat()
            if (!other.flag) {
                drawCircle(other.colour, 4.5f, Offset(lx, gy - 5f))
                drawCircle(ink, 4.5f, Offset(lx, gy - 5f), style = Stroke(1.2f))
                continue
            }
            // flags of different heights, so that near landings stay readable
            val h = 34f + 17f * (flags++ % 3)
            drawLine(ink, Offset(lx, gy), Offset(lx, gy - h), 2.2f, StrokeCap.Round)
            path.reset(); path.moveTo(lx, gy - h); path.lineTo(lx + 28, gy - h); path.lineTo(lx + 23, gy - h + 8); path.lineTo(lx + 28, gy - h + 16); path.lineTo(lx, gy - h + 16); path.close()
            drawPath(path, other.colour); drawPath(path, ink, style = Stroke(1.6f, join = StrokeJoin.Round))
            label(initials(other.initials), lx + 11, gy - h + 2, ink, 1f, center = true)
        }
    }

    /** Draws a frame in the area of the canvas: the scene of 822 x 369 design units is centred, sky and ground run on to the edges. */
    fun DrawScope.paint(f: SlingshotFrameInput) {
        val u = min(size.width / 822f, size.height / 369f)
        val ox = (size.width - 822f * u) / 2f
        val oy = (size.height - 369f * u) / 2f
        val t = f.t
        val flight = f.flight
        val fl = if (t >= 0) flight else null
        if (fl != null) fl.camera(t, cam) else { cam.z = SlingshotModel.Z0; cam.cx = (SlingshotModel.SCR_CX - SlingshotModel.FORK_SX0) / SlingshotModel.Z0; cam.gy = SlingshotModel.GYS0; cam.k = 1.0; cam.rs = 22.0 }
        val z = cam.z; val k = cam.k; val sc = (z / SlingshotModel.Z0).toFloat()
        // the sky fills the whole area; the scene of 822 x 369 design units sits in the middle of it
        drawRect(Brush.verticalGradient(listOf(Color(0xFFCFE6FF), Color(0xFFEAF3FF), Color(0xFFFFF1DE)), oy, oy + 369f * u), Offset(-3000f, -3000f), Size(size.width + 6000f, size.height + 6000f))
        translate(ox, oy) {
        scale(u, u, Offset.Zero) {
            val gy = cam.gy.toFloat()
            drawRect(Color(0xFFF2D9A8), Offset(-2000f, gy), Size(5000f, 2000f))
            drawRect(Color(0xFF8A6A3A), Offset(-2000f, gy), Size(5000f, (5 + 2 * k).toFloat()))
            // the ruler comes in after the release
            val ra = smoother((t - .3) / 1.0).toFloat()
            if (ra > 0 && fl != null) for (m in 0..fl.rulerMetres step 50) {
                val x = SlingshotModel.screenX(cam, m.toDouble()).toFloat()
                drawRect(Color(0xFF5A3A10).copy(alpha = ra), Offset(x - 1, gy + 8), Size(2f, 8f))
                val lab = labels[m] ?: continue
                label(lab, x, gy + 20f, Color(0xFF5A3A10), ra, center = true)
            }
            fork(SlingshotModel.screenX(cam, 0.0).toFloat(), gy, sc)

            val shot = fl?.shot
            val wx: Double; val wy: Double
            if (fl != null && shot != null) { SlingshotModel.stoneAt(shot, t, f.reduced, stone); wx = stone.x; wy = stone.y }
            else { wx = -f.pullPx / 10; wy = (90 - SlingshotModel.SAG * (f.pullPx - 8)) / 10 }
            val sxStone = SlingshotModel.screenX(cam, wx).toFloat()
            val env = if (f.reduced) 0.0 else smoother((t + 1.3) / 1.0) * (1 - smoother((t + .12) / .12))
            val shake = if (t < 0 && !f.reduced && f.tauS < .25) (3 * sin(f.tauS * 2 * PI * 14) * (1 - f.tauS / .25)).toFloat() else if (t < 0) (.12 * env * sin(t * 70)).toFloat() * 10f else 0f
            val syStone = (SlingshotModel.screenY(cam, wy)).toFloat() + shake
            val rs = cam.rs.toFloat()
            val thick = ((12 - f.tension * 6) * (.5 + .5 * k)).toFloat()
            val tipL = floatArrayOf(SlingshotModel.screenX(cam, TIPL_X).toFloat(), (SlingshotModel.screenY(cam, TIPL_Y) + cam.rs).toFloat())
            val tipR = floatArrayOf(SlingshotModel.screenX(cam, TIPR_X).toFloat(), (SlingshotModel.screenY(cam, TIPR_Y) + cam.rs).toFloat())
            val amp = if (f.reduced) 0f else if (f.tauS < .25) (14 * (1 - f.tauS / .25) * (.5 + .5 * k)).toFloat() else if (t > -1.0 && t < 0) (4 * env).toFloat() else 0f
            val te = shot?.te ?: 0.0
            if (fl == null || t < te) {
                val ex = sxStone + 8 * sc
                val slackDrop = if (f.slack && t < 0) 16f else 0f
                band(tipL[0], tipL[1], ex, syStone + slackDrop, f.tension, thick, amp, 1.6f)
                band(tipR[0], tipR[1], ex, syStone + 2 + slackDrop, f.tension, thick, amp, 0f)
            } else if (shot != null) {
                val a = t - te; val c = 7.0; val om = 22.0
                for (side in 0..1) {
                    val tx = if (side == 0) TIPL_X else TIPR_X; val ty = if (side == 0) TIPL_Y else TIPR_Y
                    val r0x = AIM_X - tx; val r0y = AIM_Y - ty
                    val e = exp(-c * a); val cs = cos(om * a); val sn = sin(om * a)
                    val relX: Double; val relY: Double
                    if (f.reduced) { val d = exp(-14 * a); relX = r0x * d; relY = r0y * d }
                    else { relX = e * (r0x * cs + ((shot.v0 * shot.dirX + c * r0x) / om) * sn); relY = e * (r0y * cs + ((shot.v0 * shot.dirY + c * r0y) / om) * sn) }
                    val tpx = SlingshotModel.screenX(cam, tx).toFloat(); val tpy = SlingshotModel.screenY(cam, ty).toFloat() + rs
                    val epx = SlingshotModel.screenX(cam, tx + relX).toFloat(); val epy = SlingshotModel.screenY(cam, ty + relY).toFloat() + rs
                    band(tpx, tpy, epx, epy, .5 * exp(-a * 5), thick, if (f.reduced) 0f else (6 * e * (.5 + .5 * k)).toFloat(), side * 1.6f + a.toFloat() * 30f)
                }
            }
            // the ghost of the previous attempt: a ring where the stone was, the difference six times bigger (a hint, not a measurement)
            val gp = f.ghostPx
            if (gp != null && t < -.4) {
                val a = (1 - smoother((t + 1.6) / .8)).toFloat() * f.ghostAlpha
                if (a > 0f) {
                    val px = SlingshotModel.ghostRingPx(f.pullPx, gp)
                    val gx = SlingshotModel.screenX(cam, -px / 10).toFloat(); val gyy = SlingshotModel.screenY(cam, (90 - SlingshotModel.SAG * (px - 8)) / 10).toFloat()
                    stone(gx, gyy, rs + 4, true)
                    label(ghostLabel, gx, gyy + rs + 10, mute, a, center = true)
                }
            }
            // the trail of the stone while it flies
            if (fl != null && shot != null && t > te) {
                var a = te
                while (a < t) {
                    SlingshotModel.stoneAt(shot, a, f.reduced, tmp)
                    if (tmp.phase == StonePhase.AIR) drawCircle(ink.copy(alpha = .55f), 2.6f, Offset(SlingshotModel.screenX(cam, tmp.x).toFloat(), SlingshotModel.screenY(cam, tmp.y).toFloat()))
                    a += .07
                }
            }
            if (fl != null && shot != null && f.others.isNotEmpty()) others(f, shot, t, rs, gy)
            stone(sxStone, syStone, rs, false)
            // dust and the flag at the landing
            if (fl != null && shot != null) {
                val la = shot.landingT
                if (t >= la) {
                    val uu = (t - la).toFloat()
                    val lx = SlingshotModel.screenX(cam, shot.d).toFloat(); val ly = SlingshotModel.screenY(cam, RW).toFloat()
                    if (!f.reduced && uu < .7f) for (i in 0 until 5) drawCircle(Color(0xFF8A6A3A).copy(alpha = .55f * (1 - uu / .7f)), 3 + uu * 9, Offset(lx - 14 + i * 9 + uu * (i - 2) * 18, ly + rs - 6 - uu * 20 * (i % 2 + 1)))
                    val grow = if (f.reduced) 1f else min(1f, uu / .25f) * (1 + .12f * sin(PI.toFloat() * min(1f, uu / .25f)))
                    val h = 86f * grow
                    drawLine(ink, Offset(lx, gy), Offset(lx, gy - h), 3.4f, StrokeCap.Round)
                    path.reset(); path.moveTo(lx, gy - h); path.lineTo(lx + 38, gy - h); path.lineTo(lx + 31, gy - h + 11); path.lineTo(lx + 38, gy - h + 22); path.lineTo(lx, gy - h + 22); path.close()
                    // in a group the own flag is the yellow of the own row: orange is somebody else's colour there
                    drawPath(path, if (f.others.isEmpty()) Color(0xFFFF9A4A) else Color(0xFFFFC84A)); drawPath(path, ink, style = Stroke(2.2f, join = StrokeJoin.Round))
                    label(jijLabel, lx + 4, gy - h + 4, ink, 1f, center = false)
                }
            }
        }
        }
    }
}
