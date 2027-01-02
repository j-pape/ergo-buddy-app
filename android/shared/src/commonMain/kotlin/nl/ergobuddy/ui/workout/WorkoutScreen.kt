package nl.ergobuddy.ui.workout

import nl.ergobuddy.ui.components.contentNames
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.DeviationKind
import nl.ergobuddy.core.present.MetricUnit
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.present.ShownTarget
import nl.ergobuddy.core.present.TileKind
import nl.ergobuddy.core.present.deviationOf
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.present.formatElapsed
import nl.ergobuddy.core.present.formatMeters
import nl.ergobuddy.core.present.formatRange
import nl.ergobuddy.core.present.formatRemaining
import nl.ergobuddy.core.present.formatSplit
import nl.ergobuddy.core.present.gaugeModel
import nl.ergobuddy.core.present.isRest
import nl.ergobuddy.core.present.nextBlockInfo
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.present.tileLayout
import nl.ergobuddy.core.present.unit
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetStatus
import nl.ergobuddy.core.ramp.RampPhase
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.DText
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.theme.at
import nl.ergobuddy.ui.theme.du
import nl.ergobuddy.ui.theme.su
import org.jetbrains.compose.resources.stringResource

const val DESIGN_W = 1200f
const val DESIGN_H = 540f

/**
 * The in-workout screen, a faithful port of the chosen design ("Totaalband", 1200x540 design pixels). The design is scaled to fit the screen,
 * so it looks the same on every landscape phone. Stateless: everything comes from [state].
 */
@Composable
fun WorkoutScreen(
    state: WorkoutUiState, onToggleVoice: () -> Unit = {}, onTitleLongPress: () -> Unit = {}, onStop: () -> Unit = {}, onEndRamp: () -> Unit = {}, onEndCooldown: () -> Unit = {},
    /** What a group workout puts in the total band instead of the timeline: the peloton with a thin timeline. */
    band: (@Composable () -> Unit)? = null,
    /** Shown in place of the gauge card: the standing of a group workout during a rest. */
    card: (@Composable () -> Unit)? = null,
    /** Right of the status row: whose group this is. */
    note: String? = null,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg)) {
        val scale = minOf(maxWidth.value / DESIGN_W, maxHeight.value / DESIGN_H)
        ErgoTheme(scale) {
            Box(Modifier.align(Alignment.Center).size((DESIGN_W * scale).dp, (DESIGN_H * scale).dp)) {
                WorkoutContent(state, onToggleVoice, onTitleLongPress, onStop, onEndRamp, onEndCooldown, band, card, note)
            }
            // over everything and across the whole screen: the pops of the last three seconds, out of the "Klaar!" tile
            val s = state.engine
            if (state.ramp == null && s.nextBlock == null) {
                val (x, w) = doneTile(tileLayout(s.block.target).small != null)
                val left = (maxWidth - (DESIGN_W * scale).dp) / 2
                val top = (maxHeight - (DESIGN_H * scale).dp) / 2
                val mouth = popperMouth(x, w)
                // the big time and "Klaar!" stay readable
                val keepClear = listOf(Rect(836f, 184f, 1100f, 300f), Rect(x + 12f, 474f, mouth.x - 44f, 520f))
                FinalPops(s.totalRemainingMs, s.status == RunStatus.RUNNING, left, top, scale, mouth, keepClear)
            }
        }
    }
}

@Composable
private fun WorkoutContent(
    ui: WorkoutUiState, onToggleVoice: () -> Unit, onTitle: () -> Unit, onStop: () -> Unit, onEndRamp: () -> Unit, onEndCooldown: () -> Unit,
    band: (@Composable () -> Unit)?, card: (@Composable () -> Unit)?, note: String?,
) {
    val s = ui.engine
    val block = s.block
    val target = block.target
    val ts = s.target
    val status = ts?.status ?: TargetStatus.NO_DATA
    val ramp = ui.ramp
    val names = contentNames()

    // ---- total band
    Card(24f, 8f, 1152f, 110f) {
        DText(stringResource(Res.string.wk_total_done), 16f, Modifier.at(24f, 8f), color = Palette.mute)
        DText(formatElapsed(s.totalElapsedMs), 58f, Modifier.at(22f, 22f), weight = FontWeight.Bold, lineHeight = 62f)
        Box(Modifier.at(24f, 82f, 280f, 26f)) {
            if (ramp != null) {
                // the total is unknown during a ramp test: no "van ...", only where we are
                val line = when (ramp.phase) {
                    RampPhase.WARMUP -> stringResource(Res.string.wk_ramp_total_warmup, formatRemaining(ramp.warmupRemainingMs))
                    RampPhase.RAMP -> stringResource(Res.string.wk_ramp_total_ramp, ramp.step)
                    else -> stringResource(Res.string.wk_ramp_total_cooldown, formatRemaining(ramp.cooldownRemainingMs))
                }
                DText(line, 22f, Modifier, color = Palette.good, weight = FontWeight.Bold)
            } else androidx.compose.material3.Text(
                buildAnnotatedString {
                    // with a distance block ahead the total depends on how fast you row: marked as an estimate
                    val estimated = s.totalEstimated
                    withStyle(SpanStyle(fontSize = su(22f), color = Palette.mute)) { append(stringResource(Res.string.wk_total_left).let { if (it.isEmpty()) "" else "$it " } + if (estimated) "± " else "") }
                    withStyle(SpanStyle(fontSize = su(22f), color = Palette.good, fontWeight = FontWeight.Bold)) { append(formatRemaining(s.totalRemainingMs)) }
                    val after = stringResource(Res.string.wk_total_left_after)
                    if (after.isNotEmpty()) withStyle(SpanStyle(fontSize = su(22f), color = Palette.mute)) { append(" $after") }
                    val total = if (estimated) stringResource(Res.string.wk_about_minutes, roundHalfUpInt(s.totalDurationMs / 60_000.0)) else formatClock((s.totalDurationMs / 1000).toInt())
                    withStyle(SpanStyle(fontSize = su(22f), color = Palette.mute)) { append(" · " + stringResource(Res.string.wk_total_of) + " " + total) }
                },
                maxLines = 1, softWrap = false,
                // the base size is the size of the spans: with the default 14 sp underneath, the line box is placed lower than the letters and the bottom of them is cut off
                style = androidx.compose.ui.text.TextStyle(fontFamily = nl.ergobuddy.ui.theme.LocalFont.current, fontSize = su(22f), fontFeatureSettings = "tnum"),
            )
        }
        val frac = s.blockFraction
        val scale = nl.ergobuddy.ui.theme.LocalDesignScale.current
        // big touch targets, at least 56 dp tall whatever the screen size (the design px size depends on the scale)
        val bh = (56f / scale).coerceIn(74f, 100f)
        val by = (110f - bh) / 2f
        val voiceX = 994f - 12f - bh
        if (band == null) TimelineCanvas(ui.workout, s.blockIndex, frac, Modifier.at(310f, 2f, voiceX - 12f - 310f, 78f))
        else Box(Modifier.at(306f, 4f, voiceX - 8f - 306f, 102f)) { band() }
        val voiceLabel = stringResource(if (ui.voiceOn) Res.string.wk_btn_voice_on else Res.string.wk_btn_voice_off)
        ActionPill(
            Modifier.at(voiceX, by, bh, bh), if (ui.voiceOn) Palette.softIn else Palette.softHigh, if (ui.voiceOn) Palette.good else Palette.high, onToggleVoice,
            voiceLabel, showLabel = false,
        ) { PillIcon.Speaker(ui.voiceOn, it) }
        ActionPill(
            Modifier.at(994f, by, 146f, bh), Palette.softHigh, Palette.high, onStop, stringResource(Res.string.wk_btn_stop),
        ) { PillIcon.Stop(it) }
    }

    // ---- status row (connection dots, voice, title line)
    val deviceName = stringResource(
        when (ui.ergLabel) {
            ErgLabel.DEMO -> Res.string.wk_device_demo
            ErgLabel.FTMS -> Res.string.wk_device_rower
            ErgLabel.PM5 -> Res.string.wk_device_pm5
        },
    )
    Row(Modifier.at(24f, 120f, 420f, 28f), verticalAlignment = Alignment.CenterVertically) {
        Dot(dotColor(ui.ergDot))
        DText(" $deviceName${dotWord(ui.ergDot)}   ", 16f, Modifier, color = Palette.mute)
        Dot(dotColor(ui.hrDot))
        DText(" " + stringResource(Res.string.wk_device_hr) + dotWord(ui.hrDot), 16f, Modifier, color = Palette.mute)
    }
    Box(Modifier.at(300f, 120f, 600f, 28f), contentAlignment = Alignment.Center) {
        if (s.status == RunStatus.PAUSED || s.status == RunStatus.WAITING) {
            DText(
                stringResource(if (s.status == RunStatus.PAUSED) Res.string.wk_paused else Res.string.wk_waiting), 19f, Modifier,
                color = Palette.high, weight = FontWeight.Bold, align = TextAlign.Center,
            )
        } else {
            androidx.compose.material3.Text(
                buildAnnotatedString {
                    // own workouts have free names: one line, so the workout's name makes room for the block
                    val name = shortName(names.workoutName(ui.workoutId, ui.workout.name), MAX_TITLE_WORKOUT)
                    if (ramp != null) append("$name · ") else append(stringResource(Res.string.wk_title_line, name, s.blockIndex + 1, ui.workout.blocks.size))
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(shortName(names.blockName(ui.workoutId, block.name), MAX_TITLE_BLOCK)) }
                    if (ramp?.nextTargetW != null) append(" · " + stringResource(Res.string.wk_ramp_next_short, ramp.nextTargetW!!))
                },
                color = Palette.ink, maxLines = 1, softWrap = false,
                style = androidx.compose.ui.text.TextStyle(fontFamily = nl.ergobuddy.ui.theme.LocalFont.current, fontSize = su(19f), fontFeatureSettings = "tnum"),
            )
        }
    }
    // while the target is a power that stands in for heart rate, that hint takes the place of the note (below, where the unit is known)
    if (note != null && !(s.onStandIn && ramp == null)) Box(Modifier.at(910f, 120f, 266f, 28f), contentAlignment = Alignment.CenterEnd) { DText(note, 16f, Modifier, color = Palette.ink, weight = FontWeight.Bold) }
    // invisible hit area for the debug panel
    Box(Modifier.at(470f, 120f, 260f, 28f).clickable(onClick = onTitle))

    // ---- gauge
    val rest = isRest(block)
    // the all-out block of the 2 x 8 and the 20 minute test (not the ramp test, not a distance time trial): "as hard as you can", spread your strength
    val allOut = ramp == null && block.kind == nl.ergobuddy.core.workout.BlockKind.TEST && block.distanceM == null && target == null &&
        (ui.workoutId == nl.ergobuddy.core.profile.FtpTest.EIGHT_MIN_ID || ui.workoutId == nl.ergobuddy.core.profile.FtpTest.TWENTY_MIN_ID)
    // how a power target is read; the ramp test keeps its watt steps
    val control = nl.ergobuddy.ui.components.LocalPowerDisplay.current
    val display = if (ramp != null) PowerDisplay.WATT else control.display
    val shownTarget = target?.let { ShownTarget.of(it, display) }
    if (s.onStandIn && ramp == null) {
        Box(Modifier.at(846f, 120f, 330f, 28f), contentAlignment = Alignment.CenterEnd) {
            DText(stringResource(if (display == PowerDisplay.SPLIT) Res.string.wk_no_hr_split else Res.string.wk_no_hr_watt), 14f, Modifier, color = Palette.subtle, weight = FontWeight.Medium)
        }
    }
    val gauge = if (target != null && ts != null) gaugeModel(target, ts, display) else null
    // a stroke rate target is about the tempo, not about pushing harder
    val tempo = target is Target.StrokeRate
    // rest: a light target in calm colours, never a verdict (no words, no checkmark, no red or green)
    val word = if (rest) "" else when (status) {
        TargetStatus.IN_RANGE -> stringResource(Res.string.wk_status_in)
        TargetStatus.TOO_LOW -> stringResource(if (tempo) Res.string.wk_status_spm_low else Res.string.wk_status_low)
        TargetStatus.TOO_HIGH -> stringResource(if (tempo) Res.string.wk_status_spm_high else Res.string.wk_status_high)
        TargetStatus.NO_DATA -> stringResource(Res.string.wk_status_nodata)
    }.let { w ->
        when {
            ramp?.warning == true -> stringResource(Res.string.wk_ramp_warning)
            ramp?.easier == true -> stringResource(Res.string.wk_ramp_easier)
            else -> w
        }
    }
    val goalLine = if (target != null && ts != null) {
        val unitLabel = unitText(if (gauge != null && shownTarget != null) gauge.unit else ts.metric?.unit() ?: MetricUnit.WATT)
        val dev = deviationOf(ts, shownTarget)
        val sub = if (rest) "" else when (dev?.kind) {
            null -> if (status == TargetStatus.IN_RANGE) stringResource(Res.string.wk_stay_here) else ""
            DeviationKind.BELOW -> stringResource(Res.string.wk_dev_below, dev.amount, unitLabel)
            DeviationKind.ABOVE -> stringResource(Res.string.wk_dev_above, dev.amount, unitLabel)
            DeviationKind.SLOWER -> stringResource(Res.string.wk_dev_slower, dev.amount)
            DeviationKind.FASTER -> stringResource(Res.string.wk_dev_faster, dev.amount)
        }
        if (ramp != null && ramp.phase == RampPhase.RAMP && ramp.stepTargetW != null) {
            // the step is shown as a step, never as an FTP
            (stringResource(Res.string.wk_ramp_goal, ramp.step, ramp.stepTargetW!!) + " · " + sub).trimEnd(' ', '·')
        } else stringResource(Res.string.wk_goal_line, formatRange(target, display), unitLabel, sub).trimEnd(' ', '·')
    } else ""
    if (card != null) card() else GaugeCard(
        gauge = gauge, status = status, statusWord = word, goalLine = goalLine,
        freeTitle = stringResource(if (rest) Res.string.wk_rest_title else if (allOut) Res.string.wk_allout_title else Res.string.wk_free_title),
        freeSub = stringResource(if (rest) Res.string.wk_rest_sub else if (allOut) Res.string.wk_allout_sub else Res.string.wk_free_sub),
        freeValue = s.live.powerW?.let { roundHalfUpInt(it).toString() } ?: "–",
        freeUnit = stringResource(Res.string.wk_unit_w),
        calmLabel = stringResource(if (tempo) Res.string.wk_slow else Res.string.wk_calm), hardLabel = stringResource(if (tempo) Res.string.wk_fast else Res.string.wk_hard), calm = rest,
        unitSwitch = if (ramp == null && shownTarget != null) UnitSwitch(
            split = display == PowerDisplay.SPLIT, watt = stringResource(Res.string.wk_unit_w), splitUnit = stringResource(Res.string.wk_unit_s_per_500),
            action = stringResource(Res.string.wk_unit_switch_action), onSwitch = control::toggle,
        ) else null,
    )

    // ---- heart rate thermometer
    val hrZone = s.hrZone
    Thermometer(
        hr = s.live.heartRate, zone = hrZone, lowerBounds = ui.zones.lowerBounds, displayMax = ui.zones.maxHr + 5,
        targetRange = (target as? Target.HeartRate)?.let { it.minBpm..it.maxBpm },
        label = stringResource(Res.string.wk_hr_label), zoneLabel = stringResource(Res.string.wk_hr_zone, hrZone ?: 0).let { if (hrZone == null) "–" else it },
        targetLabel = (target as? Target.HeartRate)?.let { stringResource(Res.string.wk_hr_target, formatRange(it)) },
        bpmLabel = stringResource(Res.string.wk_bpm),
    )

    // ---- countdown
    val total = s.blockElapsedMs + s.blockRemainingMs
    // a distance block counts in metres: what is left, and how far you are
    val meters = s.blockTargetM
    CountdownCard(
        stringResource(if (ramp?.phase == RampPhase.RAMP) Res.string.wk_ramp_countdown else Res.string.wk_countdown_label),
        if (meters != null) "${meters - s.blockRemainingM!!} / ${formatMeters(meters)}" else formatElapsed(s.blockElapsedMs) + " / " + formatClock((total / 1000).toInt()),
        if (meters != null) formatMeters(s.blockRemainingM!!) else formatRemaining(s.blockRemainingMs),
        s.blockFraction,
    )

    // ---- tiles
    val layout = tileLayout(target, display)
    @Composable fun tile(kind: TileKind, x: Float) {
        // SPM and its range
        when (kind) {
            TileKind.SPM -> {
                val st = s.spm
                val range = block.spmRange
                val out = st != null && (st.status == TargetStatus.TOO_LOW || st.status == TargetStatus.TOO_HIGH)
                tileSlot(x) { BigTile(x, stringResource(Res.string.wk_tile_spm), s.live.spm?.let { roundHalfUpInt(it).toString() } ?: "–", "", range?.let { "${it.first}–${it.last}" }, out) }
            }
            TileKind.SPLIT -> tileSlot(x) { BigTile(x, stringResource(Res.string.wk_tile_split), s.live.splitSec?.let { formatSplit(it) } ?: "–", "", null, false) }
            TileKind.POWER -> tileSlot(x) { BigTile(x, stringResource(Res.string.wk_tile_power), s.live.powerW?.let { roundHalfUpInt(it).toString() } ?: "–", stringResource(Res.string.wk_unit_w), null, false) }
        }
    }
    tile(layout.first, 822f)
    tile(layout.second, 1005f)

    // ---- next block + small tile (the ramp test has its own bottom row: what comes next, and the button to give up)
    val next = s.nextBlock?.let { nextBlockInfo(it, display) }
    val nextText = next?.let {
        buildString {
            append(shortName(names.blockName(ui.workoutId, it.name), MAX_NEXT_BLOCK)).append(' ').append(it.duration)
            if (it.targetText != null) append(" · ").append(it.targetText).append(' ').append(unitText(it.unit!!))
        }
    } ?: ""
    if (ramp != null) {
        // the bottom edge is the same as the gauge card's (152 + 376 = 528); 72 px is at least 48 dp on a 369 dp wide phone (the tiles end at 452)
        val bh = 72f
        val by = 528f - bh
        when (ramp.phase) {
            RampPhase.WARMUP -> NextCard(822f, 354f, 24f, stringResource(Res.string.wk_next), stringResource(Res.string.wk_ramp_next_ramp))
            RampPhase.RAMP -> ActionPill(
                Modifier.at(822f, by, 354f, bh), Palette.high, androidx.compose.ui.graphics.Color.White, onEndRamp, stringResource(Res.string.wk_ramp_cant),
            ) { }
            else -> if (ramp.canEndCooldown) ActionPill(
                Modifier.at(822f, by, 354f, bh), Palette.softIn, Palette.good, onEndCooldown, stringResource(Res.string.wk_ramp_finish_cooldown),
            ) { } else NextCard(822f, 354f, 24f, stringResource(Res.string.wk_next), stringResource(Res.string.wk_ramp_next_cooldown))
        }
    } else if (layout.small != null) {
        SmallTile(822f, stringResource(Res.string.wk_tile_power), s.live.powerW?.let { roundHalfUpInt(it).toString() } ?: "–", stringResource(Res.string.wk_unit_w))
        if (next != null) NextCard(952f, 224f, 17f, stringResource(Res.string.wk_next), nextText) else DoneCard(doneTile(true).first, doneTile(true).second, 24f, stringResource(Res.string.wk_next), stringResource(Res.string.wk_done))
    } else if (next != null) {
        NextCard(822f, 354f, 24f, stringResource(Res.string.wk_next), nextText)
    } else {
        DoneCard(doneTile(false).first, doneTile(false).second, 28f, stringResource(Res.string.wk_next), stringResource(Res.string.wk_done))
    }
}

/** Where the "Klaar!" tile is (x and width): beside the Watt tile when there is one. */
private fun doneTile(besideSmallTile: Boolean): Pair<Float, Float> = if (besideSmallTile) 952f to 224f else 822f to 354f

@Composable
private fun tileSlot(@Suppress("UNUSED_PARAMETER") x: Float, content: @Composable () -> Unit) = content()

@Composable
private fun unitText(u: MetricUnit): String = when (u) {
    MetricUnit.WATT -> stringResource(Res.string.wk_unit_w)
    MetricUnit.BPM -> stringResource(Res.string.wk_bpm)
    MetricUnit.SEC_PER_500 -> stringResource(Res.string.wk_unit_s_per_500)
    MetricUnit.SPM -> stringResource(Res.string.wk_unit_spm)
}

private fun dotColor(d: ConnectionDot?) = when (d) {
    ConnectionDot.CONNECTED -> Palette.good
    ConnectionDot.SEARCHING -> Palette.accent
    ConnectionDot.LOST -> Palette.high
    null -> Palette.mute
}

@Composable
private fun dotWord(d: ConnectionDot?): String = when (d) {
    ConnectionDot.SEARCHING -> " · " + stringResource(Res.string.wk_state_searching)
    ConnectionDot.LOST -> " · " + stringResource(Res.string.wk_state_lost)
    else -> ""
}

private const val MAX_TITLE_WORKOUT = 22
private const val MAX_TITLE_BLOCK = 26
private const val MAX_NEXT_BLOCK = 22

/** At most [max] characters, with an ellipsis; the repeat number at the end ("2", "1.3") is kept. */
internal fun shortName(name: String, max: Int): String {
    if (name.length <= max) return name
    val number = Regex(" [0-9]+(\\.[0-9]+)*$").find(name)?.value.orEmpty()
    var cut = name.take((max - number.length - 1).coerceAtLeast(1))
    // never half of a surrogate pair
    if (cut.last().isHighSurrogate()) cut = cut.dropLast(1)
    return cut.trimEnd() + "…" + number
}
