package nl.ergobuddy.ui.race

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.profile.ProfileInput
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.race.RaceBest
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceTargets
import nl.ergobuddy.core.race.RaceTime
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.app.RaceOpponentChoice
import nl.ergobuddy.ui.app.RaceSetup
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

fun raceNameRes(c: RaceCourse): StringResource = c.nameRes()

internal fun RaceCourse.nameRes(): StringResource = when (id) {
    "500" -> Res.string.race_500
    "1000" -> Res.string.race_1000
    "2000" -> Res.string.race_2000
    "6000" -> Res.string.race_6000
    else -> Res.string.race_broken
}

internal fun RaceCourse.subRes(): StringResource = if (isBroken) Res.string.race_broken_sub else Res.string.race_2000_sub

/** `2 km` for the sentences ("Je beste 2 km", "tegen je beste 2k"): the name of the course in running text. */
@Composable
internal fun RaceCourse.plainName(): String = if (isBroken) "broken 2k" else stringResource(nameRes())

/**
 * The page where a race is chosen: the distance, who against, and the own best times. Solo only; a group is made from its own page.
 *
 * @param ftpW the FTP for the suggestion of a target time; null = the field starts empty
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RacePage(
    setup: RaceSetup,
    bests: Map<String, RaceBest>,
    ftpW: Int?,
    landscape: Boolean,
    utcOffsetMinutes: (Long) -> Int,
    onChange: ((RaceSetup) -> RaceSetup) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    /** To make a group for a race; null while that cannot be done. */
    onGroup: (() -> Unit)? = null,
    groupLinked: Boolean = true,
    /** The Afvalrace, the other choice of this page; null when it cannot be played. */
    onKnockout: (() -> Unit)? = null,
    onKnockoutGroup: (() -> Unit)? = null,
) {
    val best = bests[setup.course.id]
    val choice = setup.effectiveChoice(best)
    val target = setup.target(ftpW)
    val ready = choice != RaceOpponentChoice.TARGET || target != null
    val knockout = onKnockout != null && nl.ergobuddy.ui.knockout.KnockoutChoice.on
    PageBody(bottom = {
        nl.ergobuddy.ui.components.StartButtons(
            if (knockout) onKnockout!! else onStart, if (knockout) onKnockoutGroup else onGroup, soloEnabled = knockout || ready,
            groupLinked = groupLinked, landscape = landscape,
        )
    }) {
        PageHeader(stringResource(Res.string.race_title), stringResource(if (onKnockout != null) Res.string.ko_sub else Res.string.race_sub), landscape, stringResource(Res.string.race_back), onBack)
        if (onKnockout != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (other in listOf(false, true)) {
                nl.ergobuddy.ui.components.PillButton(
                    stringResource(if (other) Res.string.ko_title else Res.string.ko_distance), { nl.ergobuddy.ui.knockout.KnockoutChoice.on = other },
                    style = if (other == knockout) nl.ergobuddy.ui.components.ButtonStyle.PRIMARY else nl.ergobuddy.ui.components.ButtonStyle.OUTLINE, height = 40.dp,
                )
            }
        }
        if (knockout) nl.ergobuddy.ui.knockout.KnockoutSetup() else TwoPane(landscape, 1f, 1.1f, left = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted(stringResource(Res.string.race_distance_label), size = 12)
                // the distances as chips, two or three to a row
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in RaceCourse.ALL) CourseChip(c, selected = c == setup.course) { onChange { s -> if (s.course == c) s else s.copy(course = c, targetMs = null) } }
                }
            }
        }, right = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted(stringResource(Res.string.race_against_label), size = 12)
                OpponentRow(
                    selected = choice == RaceOpponentChoice.BEST, enabled = best != null,
                    title = stringResource(Res.string.race_best),
                    sub = if (best != null) {
                        stringResource(Res.string.race_best_sub, RaceTime.format(best.scoredMs), setup.course.plainName())
                    } else stringResource(Res.string.race_best_none, setup.course.plainName()),
                    chip = best?.let { stringResource(Res.string.race_best_split, formatSplit(RaceTargets.splitSec(setup.course, it.scoredMs))) },
                ) { onChange { s -> s.copy(choice = RaceOpponentChoice.BEST) } }
                OpponentRow(
                    selected = choice == RaceOpponentChoice.TARGET, enabled = true, title = stringResource(Res.string.race_target),
                    sub = stringResource(Res.string.race_target_sub), chip = null,
                ) { onChange { s -> s.copy(choice = RaceOpponentChoice.TARGET) } }
                if (choice == RaceOpponentChoice.TARGET) TargetTime(setup, ftpW, onChange)
                OpponentRow(
                    selected = choice == RaceOpponentChoice.NONE, enabled = true, title = stringResource(Res.string.race_nobody),
                    sub = stringResource(Res.string.race_nobody_sub), chip = null,
                ) { onChange { s -> s.copy(choice = RaceOpponentChoice.NONE) } }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    GlyphIcon(Glyph.PEOPLE, 18.dp, Palette.mute)
                    Muted(stringResource(Res.string.race_group_note), size = 13)
                }
                BestTimes(bests)
            }
        })
        nl.ergobuddy.ui.components.GroupLockHint(onGroup, groupLinked, landscape)
    }
}

internal fun formatSplit(sec: Int): String = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/** A distance as a chip: the name, with its short line under it for the ones that have one (the chosen one is dark). */
@Composable
private fun CourseChip(c: RaceCourse, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val label = stringResource(c.nameRes())
    val sub = if (c.id == "2000" || c.isBroken) stringResource(c.subRes()) else null
    val ink = if (selected) androidx.compose.ui.graphics.Color.White else Palette.ink
    Column(
        Modifier.heightIn(min = 52.dp).widthIn(min = 96.dp).clip(shape).background(if (selected) Palette.ink else Palette.card).border(2.dp, if (selected) Palette.ink else Palette.fieldBorder, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected; contentDescription = label }.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Txt(label, 16, weight = FontWeight.Bold, color = ink, maxLines = 1)
        sub?.let { Txt(it, 11, color = if (selected) Palette.darkMute else Palette.mute, align = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}

@Composable
private fun OpponentRow(selected: Boolean, enabled: Boolean, title: String, sub: String, chip: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(if (enabled) Palette.card else Palette.field)
            .border(if (selected) 2.dp else 1.dp, if (selected) Palette.ink else Palette.fieldBorder, shape)
            .let { if (enabled) it.clickable(role = Role.RadioButton, onClick = onClick) else it }.semantics { this.selected = selected }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (enabled) Palette.ink else Palette.fieldBorder, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.ink))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, 15, weight = FontWeight.Bold, color = if (enabled) Palette.ink else Palette.mute)
            Muted(sub, size = 12)
        }
        chip?.let { Badge(it) }
    }
}

/** The target time as `7:40` with one second steps, what it comes to as a split and in watts, and where the suggestion comes from. */
@Composable
private fun TargetTime(setup: RaceSetup, ftpW: Int?, onChange: ((RaceSetup) -> RaceSetup) -> Unit) {
    val course = setup.course
    val target = setup.target(ftpW)
    var text by remember(course, setup.targetMs, ftpW) { mutableStateOf(target?.let { formatShort(it) } ?: "") }
    val parsed = ProfileInput.splitSeconds(text)?.let { it * 1000L }
    val step = if (course.hardMetres >= 3000) 5_000L else 1_000L
    // an empty field gets a sensible start value at the first tap: 2:30 per 500 m
    val startMs = (course.hardMetres * 150_000.0 / 500).toLong() / 1000 * 1000
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.card).border(2.dp, Palette.ink, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButton("−", stringResource(Res.string.race_target_less), enabled = (parsed ?: target ?: startMs) > step) { onChange { s -> s.copy(targetMs = ((parsed ?: target ?: startMs) - step)) } }
            Field(stringResource(Res.string.race_target_time), text, { t -> text = t; ProfileInput.splitSeconds(t)?.let { sec -> onChange { s -> s.copy(targetMs = sec * 1000L) } } }, Modifier.weight(1f), error = text.isNotBlank() && parsed == null)
            StepButton("+", stringResource(Res.string.race_target_more), enabled = true) { onChange { s -> s.copy(targetMs = ((parsed ?: target ?: startMs) + step)) } }
        }
        if (text.isNotBlank() && parsed == null) Txt(stringResource(Res.string.race_target_invalid), 12, color = Palette.high)
        val shown = parsed ?: target
        if (shown != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(stringResource(Res.string.race_target_split, formatSplit(RaceTargets.splitSec(course, shown))))
            Badge(stringResource(Res.string.race_target_watts, RaceTargets.watts(course, shown)))
            if (setup.targetMs == null && ftpW != null) Badge(stringResource(Res.string.race_target_ftp, RaceTargets.percentOfFtp(course), RaceTargets.suggestedWatts(course, ftpW) ?: 0), bg = Palette.warn, fg = Palette.ink)
        }
    }
}

@Composable
private fun StepButton(label: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).border(2.dp, Palette.ink, CircleShape).let { if (enabled) it.clickable(role = Role.Button, onClick = onClick) else it }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Txt(label, 24, weight = FontWeight.Bold, color = if (enabled) Palette.ink else Palette.mute) }
}

/** `7:40` for a time in ms (whole seconds; a target is chosen in seconds). */
internal fun formatShort(ms: Long): String = RaceTime.format(ms).substringBefore(',')

@Composable
private fun BestTimes(bests: Map<String, RaceBest>) {
    Card(radius = 16.dp, padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Txt(stringResource(Res.string.race_best_times), 14, weight = FontWeight.Bold)
        for (c in RaceCourse.ALL) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(stringResource(c.nameRes()), 13)
            val b = bests[c.id]
            Txt(if (b != null) RaceTime.format(b.scoredMs) else "–", 13, weight = FontWeight.Bold, color = if (b != null) Palette.ink else Palette.mute)
        }
    }
}
