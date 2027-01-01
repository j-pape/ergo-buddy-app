package nl.ergobuddy.ui.plan

import nl.ergobuddy.core.plan.PlanRules
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.WeekKind
import nl.ergobuddy.core.profile.CivilDate
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.WorkoutView
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Text colours a little darker than the palette, for contrast on white. */
internal object PlanColors {
    val goodText = Color(0xFF0B7A43)
    val highText = Color(0xFFB82F14)
    val lightBar = Color(0xFFA9DCC0)
    val darkBox = Color(0xFF2F2A55)
}

internal fun civil(epochDay: Long): CivilDate = civilDateOf(epochDay * 86_400_000L)

private val weekdaysShort = listOf(Res.string.wd_s_1, Res.string.wd_s_2, Res.string.wd_s_3, Res.string.wd_s_4, Res.string.wd_s_5, Res.string.wd_s_6, Res.string.wd_s_7)
private val weekdaysLong = listOf(Res.string.wd_l_1, Res.string.wd_l_2, Res.string.wd_l_3, Res.string.wd_l_4, Res.string.wd_l_5, Res.string.wd_l_6, Res.string.wd_l_7)

@Composable
internal fun weekdayShort(weekday: Int): String = stringResource(weekdaysShort[weekday - 1])

@Composable
internal fun weekdayLong(weekday: Int): String = stringResource(weekdaysLong[weekday - 1]).midSentence()

/** `maandag 28 december` */
@Composable
internal fun dayText(epochDay: Long, withYear: Boolean = false): String = dateLong(civil(epochDay), withYear).let { it.take(1).midSentence() + it.drop(1) }

internal fun PlanGoal.title(): StringResource = when (this) {
    PlanGoal.FASTER_2K -> Res.string.plan_goal_2000
    PlanGoal.FITTER -> Res.string.plan_goal_fitter
    PlanGoal.RAISE_FTP -> Res.string.plan_goal_ftp
    PlanGoal.WEIGHT_HEALTH -> Res.string.plan_goal_health
    PlanGoal.RACE -> Res.string.plan_goal_race
}

/** `2 km` for whole kilometres, else metres. */
@Composable
internal fun distanceText(meters: Int): String =
    if (meters == PlanRules.LONG_PLAN_OVER_M) stringResource(Res.string.plan_marathon) else if (meters >= 1000 && meters % 1000 == 0) stringResource(Res.string.plan_km, meters / 1000) else stringResource(Res.string.plan_meters, meters)

/** A label with a coloured background that never wraps. */
@Composable
internal fun Chip(text: String, bg: Color = Palette.chip, fg: Color = Palette.subtle, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Txt(text, 13, weight = FontWeight.Bold, color = fg, maxLines = 1)
    }
}

/** Done and current weeks of a plan; one bar when there are too many weeks for segments. */
@Composable
internal fun WeekProgress(current: Int, total: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(7.dp)) {
        val round = CornerRadius(size.height / 2)
        if (total <= 16) {
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (total - 1)) / total
            for (i in 0 until total) {
                val color = when { i + 1 < current -> Palette.good; i + 1 == current -> Palette.dark; else -> Palette.tlTodo }
                drawRoundRect(color, Offset(i * (w + gap), 0f), Size(w, size.height), round)
            }
        } else {
            drawRoundRect(Palette.tlTodo, Offset.Zero, size, round)
            drawRoundRect(Palette.good, Offset.Zero, Size(size.width * current / total, size.height), round)
        }
    }
}

/** The load of every week as bars; lighter and taper weeks in a lighter green. */
@Composable
internal fun LoadBars(weeks: List<Pair<Int, WeekKind>>, modifier: Modifier = Modifier, height: Dp = 72.dp) {
    val max = weeks.maxOfOrNull { it.first }?.coerceAtLeast(1) ?: 1
    // with many weeks only some are numbered, else the numbers would not fit
    val every = if (weeks.size <= 12) 1 else if (weeks.size <= 24) 4 else 8
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val gap = if (weeks.size <= 16) 6.dp.toPx() else 2.dp.toPx()
            val w = (size.width - gap * (weeks.size - 1)) / weeks.size
            weeks.forEachIndexed { i, (load, kind) ->
                val h = (size.height * load / max).coerceAtLeast(3.dp.toPx())
                val color = if (kind == WeekKind.BUILD) Palette.good else PlanColors.lightBar
                val r = minOf(7.dp.toPx(), w / 2)
                drawRoundRect(color, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(r, r))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            var i = 0
            while (i < weeks.size) {
                val span = minOf(every, weeks.size - i)
                Box(Modifier.weight(span.toFloat()), contentAlignment = if (every == 1) Alignment.Center else Alignment.CenterStart) {
                    // a short last stretch has no room for its number
                    if (span * 2 >= every) Txt("${i + 1}", 12, color = Palette.mute, align = TextAlign.Center, maxLines = 1)
                }
                i += span
            }
        }
    }
}

/** The small icons the plan screens need besides the app's own. */
internal enum class PlanGlyph { MOON, PAUSE, DOTS, STOP, TROPHY }

@Composable
internal fun PlanIcon(glyph: PlanGlyph, size: Dp = 22.dp, color: Color = Palette.ink, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val w = s * 0.09f
        val stroke = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), w, StrokeCap.Round)
        when (glyph) {
            PlanGlyph.MOON -> drawPath(
                Path().apply {
                    moveTo(0.82f * s, 0.6f * s)
                    cubicTo(0.6f * s, 0.7f * s, 0.3f * s, 0.45f * s, 0.42f * s, 0.14f * s)
                    cubicTo(0.02f * s, 0.3f * s, 0.12f * s, 0.88f * s, 0.55f * s, 0.86f * s)
                    cubicTo(0.68f * s, 0.85f * s, 0.78f * s, 0.75f * s, 0.82f * s, 0.6f * s)
                },
                color, style = stroke,
            )
            PlanGlyph.PAUSE -> { line(0.35f, 0.2f, 0.35f, 0.8f); line(0.65f, 0.2f, 0.65f, 0.8f) }
            PlanGlyph.DOTS -> for (y in listOf(0.2f, 0.5f, 0.8f)) drawCircle(color, w * 0.9f, p(0.5f, y))
            PlanGlyph.STOP -> drawRoundRect(color, p(0.24f, 0.24f), Size(0.52f * s, 0.52f * s), CornerRadius(0.08f * s), style = stroke)
            PlanGlyph.TROPHY -> {
                drawPath(Path().apply { moveTo(0.3f * s, 0.15f * s); lineTo(0.7f * s, 0.15f * s); lineTo(0.7f * s, 0.4f * s); cubicTo(0.7f * s, 0.7f * s, 0.3f * s, 0.7f * s, 0.3f * s, 0.4f * s); close() }, color, style = stroke)
                line(0.5f, 0.63f, 0.5f, 0.82f); line(0.32f, 0.85f, 0.68f, 0.85f)
                line(0.3f, 0.25f, 0.14f, 0.28f); line(0.14f, 0.28f, 0.3f, 0.48f); line(0.7f, 0.25f, 0.86f, 0.28f); line(0.86f, 0.28f, 0.7f, 0.48f)
            }
        }
    }
}

/** A selectable row of the wizard: icon, title with a line below, an optional chip and a round marker. */
@Composable
internal fun OptionRow(
    title: String, text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null, badge: String? = null,
    minHeight: Dp = 64.dp,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(if (selected) Color(0xFFF2FBF6) else Color.White)
            .border(3.dp, if (selected) Palette.good else Color.Transparent, shape).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (minHeight < 60.dp) 4.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (glyph != null) Box(Modifier.size(if (minHeight < 60.dp) 34.dp else 38.dp).clip(CircleShape).background(if (selected) Palette.good else Palette.field), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, 20.dp, if (selected) Color.White else Palette.ink)
        }
        Column(Modifier.weight(1f)) {
            Txt(title, 16, weight = FontWeight.Bold)
            if (text.isNotEmpty()) Muted(text, size = 13)
        }
        if (badge != null) Chip(badge, Palette.softIn, PlanColors.goodText)
        Marker(selected)
    }
}

/** The round marker of a choice. */
@Composable
internal fun Marker(selected: Boolean) {
    if (selected) Box(Modifier.size(26.dp).clip(CircleShape).background(Palette.good), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.CHECK, 16.dp, Color.White) }
    else Box(Modifier.size(26.dp).border(2.dp, Palette.mute, CircleShape))
}

/** A round 48 dp button with an icon. */
@Composable
internal fun RoundButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).background(Color.White).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

/** A short uppercase heading inside a card. */
@Composable
internal fun Cap(text: String, modifier: Modifier = Modifier) = Txt(text, 12, modifier, FontWeight.Bold, Palette.mute)

internal val Fill = Modifier.fillMaxWidth()


/** `43 min · Interval`; an estimated time is shown with `±`. */
@Composable
internal fun metaText(view: WorkoutView, last: String): String =
    stringResource(if (view.estimated) Res.string.plan_meta_about else Res.string.plan_meta, view.minutes, last)
