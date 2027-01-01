package nl.ergobuddy.ui.race

import nl.ergobuddy.core.language.Language
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceTime
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val RecordYellow = Color(0xFFFFF3D3)

/**
 * What a race came to: the time in tenths, against the best before, the averages and the split of every stretch. A race that was stopped has no time,
 * only where it stopped; one with a gap in the link counts here but says plainly that it is no record. Opslaan and Weggooien are the user's.
 */
@Composable
fun RaceResultScreen(
    course: RaceCourse,
    result: RaceResultUi,
    landscape: Boolean,
    utcOffsetMinutes: Int,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    /** "Nog een keer!": a complete race, alone, goes on with a new one with the same settings; null = no such button. */
    onAgain: (() -> Unit)? = null,
) {
    val g = result.game
    val complete = g.complete
    PageBody(bottom = { Buttons(result, landscape, onSave, onDiscard, onAgain.takeIf { complete }) }) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Title(stringResource(if (complete) Res.string.race_done_title else Res.string.race_stopped_title), size = if (landscape) 28 else 26)
            Muted(stringResource(if (complete) Res.string.race_done_sub else Res.string.race_stopped_sub), size = 13)
        }
        TwoPane(landscape, 1f, 1f, left = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeCard(course, result, utcOffsetMinutes)
                if (complete) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stat(stringResource(Res.string.race_avg_split), result.avgSplitSec?.let { formatSplit(it) } ?: "–", Modifier.weight(1f))
                        Stat(stringResource(Res.string.race_avg_spm), result.avgSpm?.toString() ?: "–", Modifier.weight(1f))
                        if (result.avgHeartRate != null) Stat(stringResource(Res.string.race_avg_hr), result.avgHeartRate.toString(), Modifier.weight(1f), unit = stringResource(Res.string.race_hr_unit))
                    }
                }
                Notes(result)
            }
        }, right = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                result.splitsMs?.let { Splits(course, it) }
            }
        })
    }
}

@Composable
private fun TimeCard(course: RaceCourse, result: RaceResultUi, utcOffsetMinutes: Int) {
    val g = result.game
    val shape = RoundedCornerShape(20.dp)
    val record = result.newRecord
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (record) RecordYellow else Color.White).then(if (record) Modifier.border(2.dp, Palette.accent, shape) else Modifier).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val date = dateLong(civilDateOf(result.startedAtMs, utcOffsetMinutes), withYear = true)
        Muted(stringResource(Res.string.race_result_line, stringResource(course.nameRes()), date), size = 12)
        if (record) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlyphIcon(Glyph.FLAG, 14.dp)
            Txt(stringResource(Res.string.race_new_record), 13, weight = FontWeight.Bold)
        }
        if (g.complete && result.scoredMs != null) {
            Txt(RaceTime.format(result.scoredMs, LocalLanguage.current), 44, weight = FontWeight.Bold, maxLines = 1)
            val against = result.againstBestMs
            val best = result.best
            when {
                result.firstTime -> Txt(stringResource(Res.string.race_first_time, course.plainName()), 14, weight = FontWeight.Bold, color = Color(0xFF0B7A43))
                against != null && best != null && against < 0 -> Txt(stringResource(Res.string.race_faster_than_best, secondsText(-against, LocalLanguage.current), RaceTime.format(best.scoredMs, LocalLanguage.current)), 14, weight = FontWeight.Bold, color = Color(0xFF0B7A43))
                against != null && best != null && against > 0 -> Txt(stringResource(Res.string.race_slower_than_best, secondsText(against, LocalLanguage.current), RaceTime.format(best.scoredMs, LocalLanguage.current)), 14, weight = FontWeight.Bold, color = Palette.high)
                against != null && best != null -> Txt(stringResource(Res.string.race_level_with_best, RaceTime.format(best.scoredMs, LocalLanguage.current)), 14, weight = FontWeight.Bold)
            }
        } else {
            Txt(stringResource(Res.string.race_stopped_at, thousands(result.stoppedAtMetres ?: 0)), 28, weight = FontWeight.Bold)
        }
    }
}

/** `4 s` or `0,4 s` for a difference in ms. */
@Composable
private fun secondsText(ms: Long, language: Language): String = RaceTime.signedSeconds(abs(ms), language).removePrefix("+").removePrefix("-")

internal fun thousands(n: Int): String = if (n >= 1000) "${n / 1000}.${(n % 1000).toString().padStart(3, '0')}" else "$n"

@Composable
private fun Notes(result: RaceResultUi) {
    if (result.game.dataGap) Note(stringResource(Res.string.race_gap_note))
    if (!result.game.complete) Note(stringResource(Res.string.race_stopped_note))
}

@Composable
private fun Note(text: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.warn).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlyphIcon(Glyph.INFO, 18.dp)
        Txt(text, 12)
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, unit: String? = null) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Muted(label, size = 11)
        Row(verticalAlignment = Alignment.Bottom) {
            Txt(value, 24, weight = FontWeight.Bold)
            unit?.let { Muted(it, Modifier.padding(start = 3.dp, bottom = 3.dp), size = 11) }
        }
    }
}

@Composable
private fun Splits(course: RaceCourse, splitsMs: List<Long>) {
    val fastest = splitsMs.indices.minByOrNull { splitsMs[it] }
    val slowest = splitsMs.max().toFloat()
    // the bars start below the fastest, so that a difference of a second can be seen
    val base = splitsMs.min() * 0.85f
    Card(radius = 20.dp) {
        Txt(stringResource(if (course.isBroken) Res.string.race_legs_title else Res.string.race_splits_title), 15, weight = FontWeight.Bold)
        for ((i, ms) in splitsMs.withIndex()) {
            val from = if (course.isBroken) course.legStart(i) else i * 500
            val to = if (course.isBroken) course.legStart(i + 1) else (i + 1) * 500
            val label = if (course.isBroken) stringResource(if (course.legs[i].hard) Res.string.race_leg_hard else Res.string.race_leg_easy, course.legs[i].metres)
            else stringResource(Res.string.race_range, from, to)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted(label, Modifier.weight(0.9f), size = 12)
                Box(Modifier.weight(1.3f).height(8.dp).clip(CircleShape).background(Palette.tlTodo)) {
                    Box(Modifier.fillMaxWidth(((ms - base) / (slowest - base)).coerceIn(0.05f, 1f)).height(8.dp).clip(CircleShape).background(if (i == fastest && splitsMs.size > 1) Palette.good else Palette.low))
                }
                // a split per 500 m is the time of that stretch; a leg of a broken 2k is shown as its time
                Txt(RaceTime.format(ms, LocalLanguage.current), 14, Modifier.padding(start = 4.dp), FontWeight.Bold, maxLines = 1)
                if (i == fastest && splitsMs.size > 1 && !course.isBroken) Badge(stringResource(Res.string.race_fastest), bg = Palette.softIn, fg = Palette.good)
            }
        }
    }
}

@Composable
private fun Buttons(result: RaceResultUi, landscape: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onAgain: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // alone and landscape the three buttons share a row (little height), upright the big one has its own
        if (onAgain != null && !landscape) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, icon = Glyph.PLAY, height = 56.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onAgain != null && landscape) PillButton(stringResource(Res.string.game_again), onAgain, Modifier.weight(1.7f), ButtonStyle.PRIMARY, icon = Glyph.PLAY, height = 48.dp)
            PillButton(
                stringResource(if (result.saved) Res.string.race_saved else Res.string.race_save), onSave, Modifier.weight(1f), if (onAgain != null) ButtonStyle.OUTLINE else ButtonStyle.PRIMARY,
                icon = Glyph.CHECK, enabled = !result.saved, height = 48.dp,
            )
            PillButton(stringResource(Res.string.race_discard), onDiscard, Modifier.weight(1f), ButtonStyle.DANGER_OUTLINE, icon = Glyph.TRASH, height = 48.dp)
        }
        if (result.saveFailed) Txt(stringResource(Res.string.race_save_failed), 12, color = Palette.high)
    }
}
