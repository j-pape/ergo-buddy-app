package nl.ergobuddy.ui.history

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceTime
import nl.ergobuddy.ui.app.LocalAccountLinked
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.history.HistoryStats
import nl.ergobuddy.core.history.Last7Days
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.session.displayAvgSplitSec
import nl.ergobuddy.core.session.isDemo
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** History (11): totals of the last 7 days, minutes per week and the list of sessions (a card per session on portrait). */
@Composable
fun HistoryScreen(
    sessions: List<StoredSession>,
    last7: Last7Days,
    weekly: List<Int>,
    weekChange: Int?,
    utcOffsetMinutes: Int,
    landscape: Boolean,
    onOpen: (Long) -> Unit,
    onToWorkouts: () -> Unit,
    /** False when the screen around this one already shows the title. */
    header: Boolean = true,
    /** Now, for the period of the energy total; without it the newest session counts as now. */
    nowMs: Long? = null,
    /** The period the energy total opens on. */
    initialPeriod: nl.ergobuddy.core.energy.PeriodType = nl.ergobuddy.core.energy.PeriodType.SEASON,
) {
    val names = contentNames()
    PageBody {
        if (header) PageHeader(stringResource(Res.string.nav_history), stringResource(Res.string.hist_sub), landscape)
        TwoPane(landscape, 1.6f, 1f, left = {
            Card(radius = 22.dp) {
                Muted(stringResource(Res.string.dash_last7), size = 11)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Txt("${last7.workouts}", 32, weight = FontWeight.Bold); Muted(stringResource(Res.string.dash_workouts), size = 12) }
                    val total = formatTotalDuration(last7.seconds)
                    Column { Txt(total.value, 32, weight = FontWeight.Bold); Muted(stringResource(if (total.inMinutes) Res.string.dash_minutes else Res.string.dash_hours), size = 12) }
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) { Txt(formatKm(last7.distanceM, LocalLanguage.current), 32, weight = FontWeight.Bold); Muted("km", Modifier.padding(start = 3.dp, bottom = 6.dp), size = 12) }
                        Muted(stringResource(Res.string.hist_distance), size = 12)
                    }
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Muted(stringResource(Res.string.hist_minutes_week), Modifier.weight(1f), size = 11)
                    if (weekChange != null) Badge(if (weekChange >= 0) "▲ $weekChange%" else "▼ ${-weekChange}%", bg = if (weekChange >= 0) Palette.softIn else Palette.softHigh, fg = if (weekChange >= 0) Palette.good else Palette.high)
                }
                WeekBars(weekly, Modifier.padding(top = 10.dp))
            }
        })
        if (sessions.isNotEmpty()) {
            val entries = remember(sessions) { sessions.map { nl.ergobuddy.core.energy.EnergyEntry(it.record.startedAtMs, it.energyWh, it.record.isDemo) } }
            nl.ergobuddy.ui.energy.EnergyTotalCard(entries, nowMs ?: sessions.maxOf { it.record.startedAtMs }, utcOffsetMinutes, initial = initialPeriod)
        }
        if (sessions.isEmpty()) {
            Card(radius = 22.dp) {
                Txt(stringResource(Res.string.hist_empty_title), 17, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.hist_empty_text), Modifier.padding(top = 4.dp, bottom = 12.dp), size = 13)
                PillButton(stringResource(Res.string.hist_to_workouts), onToWorkouts, style = ButtonStyle.PRIMARY)
            }
        } else if (landscape) {
            Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted(stringResource(Res.string.hist_col_date), Modifier.weight(1.35f), size = 12)
                    Muted(stringResource(Res.string.hist_col_workout), Modifier.weight(2.0f), size = 12)
                    Muted(stringResource(Res.string.hist_col_duration), Modifier.weight(0.7f), size = 12)
                    Muted(stringResource(Res.string.hist_col_w), Modifier.weight(0.6f), size = 12)
                    Muted(stringResource(Res.string.hist_col_hr), Modifier.weight(0.8f), size = 12)
                    Muted(stringResource(Res.string.hist_col_in_target), Modifier.weight(1.0f), size = 12)
                    Box(Modifier.width(20.dp))
                }
                for (s in sessions) {
                    val r = s.record
                    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(vertical = 4.dp).noIndicationClick { onOpen(s.id) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // day and month stay together; the English day of the week is wider and may go on the line above
                        val date = dateShort(r.startedAtMs, utcOffsetMinutes).replace(' ', '\u00A0')
                        Muted(if (LocalLanguage.current == Language.ENGLISH) date.replaceFirst('\u00A0', ' ') else date, Modifier.weight(1.35f), size = 14)
                        Column(Modifier.weight(2.0f)) {
                            Txt(names.workoutName(r.workoutId, r.workoutName), 14, weight = FontWeight.Bold, maxLines = 3)
                            nl.ergobuddy.ui.energy.energyLine(s.energyWh, s.comparisonId)?.let { Muted(it, size = 12) }
                        }
                        Txt(formatClock(r.durationSec) + if (r.completed) "" else "*", 14, Modifier.weight(0.7f))
                        Txt(r.avgPowerW?.toString() ?: "–", 14, Modifier.weight(0.6f))
                        Txt(r.avgHeartRate?.toString() ?: "–", 14, Modifier.weight(0.8f))
                        Box(Modifier.weight(1.0f)) {
                            // a race has no target: its time instead of the bar
                            val race = RaceGame.from(r.game)
                            if (race != null) Txt(race.scoredMs?.let { RaceTime.format(it, LocalLanguage.current) } ?: "–", 14, weight = FontWeight.Bold, maxLines = 1) else InTargetBar(r.timeInTargetPct)
                        }
                        GlyphIcon(Glyph.CHEVRON_RIGHT, 14.dp, Palette.mute)
                    }
                }
            }
        } else {
            for (s in sessions) {
                val r = s.record
                Card(radius = 18.dp, onClick = { onOpen(s.id) }, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(names.workoutName(r.workoutId, r.workoutName), 16, weight = FontWeight.Bold, maxLines = 3)
                            nl.ergobuddy.ui.energy.energyLine(s.energyWh, s.comparisonId)?.let { Muted(it, size = 13) }
                            Muted("${formatClock(r.durationSec)} · ${r.avgPowerW?.let { "$it W" } ?: "–"} · ${r.avgHeartRate?.let { "$it bpm" } ?: "–"}" + if (r.completed) "" else " · ${stringResource(Res.string.hist_stopped)}", size = 12)
                        }
                        Column(horizontalAlignment = Alignment.End) { Muted(dateShort(r.startedAtMs, utcOffsetMinutes), size = 12); Box(Modifier.width(90.dp).padding(top = 6.dp)) { InTargetBar(r.timeInTargetPct) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekBars(weekly: List<Int>, modifier: Modifier = Modifier) {
    val max = (weekly.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        weekly.forEachIndexed { i, m ->
            val last = i == weekly.lastIndex
            Box(Modifier.weight(1f).height((8 + 52f * m / max).dp).clip(RoundedCornerShape(6.dp)).background(if (last) Palette.good else Color(0xFFD9CFB8)))
        }
    }
}

/** A small bar with the share on target (green) and the rest (light red); "–" without a target. */
@Composable
fun InTargetBar(pct: Int?) {
    if (pct == null) { Muted("–", size = 13); return }
    Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
        if (pct > 0) Box(Modifier.weight(pct.toFloat()).height(10.dp).background(Palette.good))
        if (pct < 100) Box(Modifier.weight((100 - pct).toFloat()).height(10.dp).background(Color(0xFFFFB5A1)))
    }
}

/** Result of one session (12): summary tiles, the power/heart rate chart with block bands, time on target per block and the heart rate zones. */
@Composable
fun ResultScreen(
    session: StoredSession,
    samples: List<SamplePoint>,
    zones: HeartRateZones,
    dateText: String,
    ftpOffer: Int?,
    knownFtpW: Int?,
    landscape: Boolean,
    onBack: () -> Unit,
    onSaveFtp: (Int) -> Unit,
    /** Deletes this session (after the confirmation shown here). */
    onDelete: () -> Unit = {},
    sharing: nl.ergobuddy.ImageSharing? = null,
    utcOffsetMinutes: Int = 0,
    /** Under the header, e.g. the button to keep a group's workout. */
    extra: @Composable () -> Unit = {},
) {
    val r = session.record
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) ModalCard({ askDelete = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(stringResource(Res.string.del_title), size = 20)
            Muted(stringResource(if (LocalAccountLinked.current) Res.string.del_text_linked else Res.string.del_text), size = 14)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), { askDelete = false }, style = ButtonStyle.OUTLINE, height = 48.dp)
                PillButton(stringResource(Res.string.del_confirm), { askDelete = false; onDelete() }, style = ButtonStyle.DANGER, height = 48.dp)
            }
        }
    }
    PageBody {
        PageHeader(contentNames().workoutName(r.workoutId, r.workoutName), if (r.isDemo) "$dateText · " + stringResource(Res.string.res_demo) else dateText, landscape, stringResource(Res.string.nav_history), onBack, action = { if (landscape) BackLink(stringResource(Res.string.nav_history), onBack) })
        extra()
        if (sharing != null) nl.ergobuddy.ui.share.ShareImagesButton(remember(session, samples) { r.copy(samples = samples) }, utcOffsetMinutes, sharing, Modifier.fillMaxWidth())
        val tiles: List<Triple<String, String, String?>> = listOf(
            Triple(stringResource(Res.string.res_time), formatClock(r.durationSec), null),
            Triple(stringResource(Res.string.res_avg_power), r.avgPowerW?.toString() ?: "–", "W"),
            Triple(stringResource(Res.string.res_avg_hr), r.avgHeartRate?.toString() ?: "–", "bpm"),
            Triple(stringResource(Res.string.res_avg_split), r.displayAvgSplitSec?.let { formatClock(it) } ?: "–", null),
            RaceGame.from(r.game).let { race ->
                if (race != null) Triple(stringResource(Res.string.res_race_time), race.scoredMs?.let { RaceTime.format(it, LocalLanguage.current) } ?: "–", null)
                else Triple(stringResource(Res.string.res_in_target), r.timeInTargetPct?.toString() ?: "–", "%")
            },
        )
        // three tiles per row on a landscape phone (five do not fit next to each other), two in portrait
        for (row in tiles.chunked(if (landscape) 3 else 2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (t in row) Box(Modifier.weight(1f)) { Tile(t, t === tiles.last()) }
            repeat((if (landscape) 3 else 2) - row.size) { Box(Modifier.weight(1f)) }
        }
        if (ftpOffer != null) {
            nl.ergobuddy.ui.components.FtpOfferCard(
                ftpOffer, knownFtpW, false, onSaveFtp, rampBased = r.workoutId == nl.ergobuddy.core.profile.FtpTest.RAMP_ID, explanation = nl.ergobuddy.ui.components.ftpExplanationFor(r.workoutId),
            )
            nl.ergobuddy.ui.components.FtpTestNotes(r.workoutId, nl.ergobuddy.ui.components.eightMinuteBlockPowers(r))
        }
        session.energyWh?.let { nl.ergobuddy.ui.energy.EnergyCard(it, session.comparisonId) }
        // chart
        var cum = 0
        val ends = r.blocks.map { cum += it.durationSec; cum }
        val bands = r.blocks.map { HistoryStats.powerBand(it.targetText) }
        Card(radius = 22.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Legend(Palette.ink, stringResource(Res.string.res_power)); Legend(Palette.high, stringResource(Res.string.res_hr)); if (r.game == null) Legend(Color(0xFFB8E3CD), stringResource(Res.string.res_band))
            }
            if (samples.size < 2) Muted(stringResource(Res.string.res_no_samples), Modifier.padding(vertical = 20.dp), size = 13)
            else SessionChart(samples, r.durationSec, ends, bands, Modifier.padding(top = 8.dp), height = if (landscape) 150.dp else 190.dp)
        }
        TwoPane(landscape, 1.7f, 1f, left = {
            Card(radius = 22.dp) {
                Muted(stringResource(Res.string.res_per_block), size = 11)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    r.blocks.forEachIndexed { i, b ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            val p = b.inTargetPct
                            if (b.kind == BlockKind.REST || p == null) {
                                Muted("–", size = 12)
                                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)).background(Palette.tlDone))
                            } else {
                                Txt("$p%", 12, weight = FontWeight.Bold)
                                Box(Modifier.fillMaxWidth().height(10.dp + 30.dp * p / 100).clip(RoundedCornerShape(8.dp)).background(if (p >= 65) Palette.good else Color(0xFFFFB5A1)))
                            }
                            Muted("${i + 1}", size = 11)
                        }
                    }
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Muted(stringResource(Res.string.res_hr_zones), size = 11)
                val shares = HistoryStats.hrZoneShares(samples, zones)
                if (shares.all { it == 0 }) Muted(stringResource(Res.string.res_no_hr), Modifier.padding(top = 8.dp), size = 13)
                else for (z in 1..5) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("Z$z", 12, Modifier.width(24.dp), FontWeight.Bold)
                    Box(Modifier.weight(1f)) { Box(Modifier.fillMaxWidth(shares[z - 1] / 100f).height(10.dp).clip(CircleShape).background(Palette.zones[z - 1])) }
                    Muted("${shares[z - 1]}%", Modifier.width(34.dp), size = 12)
                }
            }
        })
        PillButton(stringResource(Res.string.del_button), { askDelete = true }, Modifier.fillMaxWidth(), style = ButtonStyle.DANGER_OUTLINE, icon = Glyph.TRASH, height = 52.dp)
    }
}

/** A summary tile: label, big value and an optional unit. */
data class ResultTileData(val label: String, val value: String, val unit: String?)

/** The tile of the result screen (and of the summary right after a workout). */
@Composable
fun ResultTile(t: ResultTileData, highlight: Boolean) {
    Card(Modifier.fillMaxWidth(), color = if (highlight) Palette.softIn else Color.White, radius = 20.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Muted(t.label, size = 12)
        Row(verticalAlignment = Alignment.Bottom) {
            Txt(t.value, 26, weight = FontWeight.Bold, color = if (highlight) Palette.good else Palette.ink)
            if (t.unit != null) Muted(t.unit, Modifier.padding(start = 3.dp, bottom = 5.dp), size = 12)
        }
    }
}

@Composable
private fun Tile(t: Triple<String, String, String?>, highlight: Boolean) = ResultTile(ResultTileData(t.first, t.second, t.third), highlight)

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(16.dp).height(4.dp).clip(CircleShape).background(color))
        Muted(text, size = 12)
    }
}
