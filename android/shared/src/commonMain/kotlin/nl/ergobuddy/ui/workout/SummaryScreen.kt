package nl.ergobuddy.ui.workout

import nl.ergobuddy.ui.components.contentNames
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Title
import nl.ergobuddy.ui.history.ResultTile
import nl.ergobuddy.ui.history.ResultTileData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.formatElapsed
import nl.ergobuddy.core.present.formatMeters
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** End screen: total time, average power, split and heart rate as tiles and the time on target per block, in the style of the rest of the app. */
@Composable
fun SummaryScreen(
    summary: WorkoutSummary, onBack: () -> Unit, onSaveFtp: (Int) -> Unit = {}, saveFailed: Boolean = false, knownFtpW: Int? = null,
    sharing: nl.ergobuddy.ImageSharing? = null, utcOffsetMinutes: Int = 0,
    /** Something extra under the title, e.g. the question to keep a group's workout. */
    extra: @Composable () -> Unit = {},
    /** The energy generated, with a comparison; null = none to show. */
    energy: nl.ergobuddy.ui.energy.EnergyUi? = null,
    onAnotherEnergy: () -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg).windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing)) {
        val landscape = maxWidth > maxHeight
        val none = stringResource(Res.string.sum_none)
        val names = contentNames()
        val avgPower = summary.avgPowerW?.let { roundHalfUpInt(it) }
        val tiles: List<ResultTileData> = listOf(
            ResultTileData(stringResource(Res.string.sum_total_time), formatElapsed(summary.totalMs), null),
            *listOfNotNull(summary.distanceM?.let { ResultTileData(stringResource(Res.string.sum_distance), formatMeters(it), null) }).toTypedArray(),
            ResultTileData(stringResource(Res.string.sum_avg_power), avgPower?.toString() ?: none, if (avgPower != null) "W" else null),
            ResultTileData(stringResource(Res.string.res_avg_split), avgPower?.let { nl.ergobuddy.core.profile.Pace.splitSec(it.toDouble()) }?.let { formatClock(it) } ?: none, null),
            ResultTileData(stringResource(Res.string.sum_avg_hr), summary.avgHeartRate?.let { roundHalfUpInt(it).toString() } ?: none, if (summary.avgHeartRate != null) "bpm" else null),
        )
        val energyCard: @Composable () -> Unit = {
            energy?.let { nl.ergobuddy.ui.energy.EnergyCard(it.wh, it.comparisonId, onAnother = if (it.canChange) onAnotherEnergy else null) }
        }
        val head: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Title(stringResource(if (summary.completed) Res.string.sum_title else Res.string.sum_title_stopped), size = if (landscape) 28 else 30)
                    Muted(names.workoutName(summary.workoutId, summary.workout.name), size = 14)
                }
                extra()
                // two tiles per row also in landscape: the left half of the screen is too narrow for four or five next to each other
                for (pair in tiles.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (t in pair) Box(Modifier.weight(1f)) { ResultTile(t, false) } }
                if (saveFailed) nl.ergobuddy.ui.components.Card(color = Palette.softHigh, radius = 16.dp) {
                    nl.ergobuddy.ui.components.Txt(stringResource(Res.string.save_failed_title), 15, weight = FontWeight.Bold, color = Palette.high)
                    nl.ergobuddy.ui.components.Txt(stringResource(Res.string.save_failed_text), 12, color = Palette.ink)
                }
                // in landscape the button sits next to "Terug" at the bottom, where it is always in view
                if (!landscape) summary.record?.let { nl.ergobuddy.ui.share.ShareImagesButton(it, utcOffsetMinutes, sharing, Modifier.fillMaxWidth()) }
                RampResultBlock(summary, knownFtpW, onSaveFtp)
                if (summary.rampResult == null) summary.ftpCandidateW?.let {
                    val id = summary.record?.workoutId
                    nl.ergobuddy.ui.components.FtpOfferCard(it, knownFtpW, false, onSaveFtp, explanation = nl.ergobuddy.ui.components.ftpExplanationFor(id))
                    nl.ergobuddy.ui.components.FtpTestNotes(id, nl.ergobuddy.ui.components.eightMinuteBlockPowers(summary.record))
                }
                // under the result (and under the FTP offer of a test, which must stay in view); in landscape it sits on top of the right column instead
                if (!landscape) energyCard()
            }
        }
        val blocks: @Composable () -> Unit = {
            nl.ergobuddy.ui.components.Card(radius = 22.dp) {
                nl.ergobuddy.ui.components.Muted(stringResource(Res.string.sum_on_target), size = 11)
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    summary.workout.blocks.forEachIndexed { i, b ->
                        val r = summary.blockResults[i]
                        val frac = r.fractionInRange
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            nl.ergobuddy.ui.components.Txt("${i + 1}. ${names.blockName(summary.workoutId, b.name)}", 14, Modifier.weight(1f), maxLines = 1)
                            val label = when {
                                b.kind == nl.ergobuddy.core.workout.BlockKind.REST || b.target == null -> stringResource(Res.string.sum_no_target)
                                frac == null -> none
                                else -> "${roundHalfUpInt(frac * 100)}%"
                            }
                            val plain = b.kind == nl.ergobuddy.core.workout.BlockKind.REST || b.target == null || frac == null
                            nl.ergobuddy.ui.components.Txt(label, 14, weight = FontWeight.Bold, color = if (plain) Palette.mute else if (frac!! >= 0.65) Palette.good else Palette.high)
                        }
                        // a distance block: the time it took is the result
                        b.distanceM?.let { meters ->
                            if (r.elapsedMs > 0) nl.ergobuddy.ui.components.Txt(
                                stringResource(Res.string.sum_distance_in, formatMeters(roundHalfUpInt(minOf(r.distanceM, meters.toDouble()))), formatElapsed(r.elapsedMs + 500)),
                                13, Modifier.padding(start = 20.dp), weight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        val back: @Composable (Modifier) -> Unit = { m -> nl.ergobuddy.ui.components.PillButton(stringResource(Res.string.sum_back), onBack, m, height = 56.dp) }
        if (landscape) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState())) { head() }
                    Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { energyCard(); blocks() }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    summary.record?.let { nl.ergobuddy.ui.share.ShareImagesButton(it, utcOffsetMinutes, sharing, Modifier.weight(1f)) }
                    back(Modifier.weight(1f))
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { head(); blocks() }
                back(Modifier.fillMaxWidth())
            }
        }
    }
}

/** The ramp test's outcome: why it ended, the numbers, "minder betrouwbaar" with its reasons, or why there is no result. The save card never saves by itself. */
@Composable
private fun RampResultBlock(summary: WorkoutSummary, knownFtpW: Int?, onSaveFtp: (Int) -> Unit) {
    val r = summary.rampResult ?: return
    nl.ergobuddy.ui.components.Card(Modifier.fillMaxWidth(), color = androidx.compose.ui.graphics.Color.White, radius = 16.dp) {
        nl.ergobuddy.ui.components.Txt(stringResource(Res.string.ramp_result_title), 15, weight = FontWeight.Bold)
        summary.rampEndReason?.let {
            nl.ergobuddy.ui.components.Muted(
                stringResource(when (it) {
                    nl.ergobuddy.core.ramp.RampEndReason.BUTTON -> Res.string.ramp_ended_button
                    nl.ergobuddy.core.ramp.RampEndReason.BELOW_TARGET -> Res.string.ramp_ended_below
                    nl.ergobuddy.core.ramp.RampEndReason.NO_STROKE -> Res.string.ramp_ended_stroke
                    nl.ergobuddy.core.ramp.RampEndReason.SLOW_FADE -> Res.string.ramp_ended_fade
                    nl.ergobuddy.core.ramp.RampEndReason.NO_DATA -> Res.string.ramp_none_data
                    nl.ergobuddy.core.ramp.RampEndReason.LINK_LOST -> Res.string.ramp_ended_link
                }),
                Modifier.padding(top = 2.dp), size = 12,
            )
        }
        if (r.ftpW == null) {
            nl.ergobuddy.ui.components.Txt(
                stringResource(when (r.reasons.firstOrNull()) {
                    nl.ergobuddy.core.ramp.RampReason.TOO_SHORT -> Res.string.ramp_none_short
                    nl.ergobuddy.core.ramp.RampReason.DATA_GAP -> Res.string.ramp_none_gap
                    else -> Res.string.ramp_none_data
                }),
                13, Modifier.padding(top = 8.dp), color = Palette.ink,
            )
        } else {
            nl.ergobuddy.ui.components.Muted(
                stringResource(Res.string.ramp_result_detail, kotlin.math.round(r.mmpW!!).toInt(), kotlin.math.round(r.ptargetW!!).toInt()), Modifier.padding(top = 2.dp), size = 12,
            )
            for (reason in r.reasons) nl.ergobuddy.ui.components.Txt(
                "· " + stringResource(when (reason) {
                    nl.ergobuddy.core.ramp.RampReason.SHORT -> Res.string.ramp_reason_short
                    nl.ergobuddy.core.ramp.RampReason.LONG -> Res.string.ramp_reason_long
                    nl.ergobuddy.core.ramp.RampReason.LINK_LOST -> Res.string.ramp_reason_link
                    else -> Res.string.ramp_reason_below
                }),
                12, color = Palette.ink,
            )
        }
    }
    r.ftpW?.let {
        nl.ergobuddy.ui.components.FtpOfferCard(it, knownFtpW, r.lessReliable, onSaveFtp, rampBased = true)
        nl.ergobuddy.ui.components.FtpTestNotes(nl.ergobuddy.core.profile.FtpTest.RAMP_ID, emptyList())
    }
}
