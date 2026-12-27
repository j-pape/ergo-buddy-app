package nl.ergobuddy.ui.bingo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.bingo.BingoAttempt
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.core.group.BingoDraw
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BingoLevel.nameText(): String = stringResource(
    when (this) {
        BingoLevel.EASY -> Res.string.bingo_level_easy
        BingoLevel.MEDIUM -> Res.string.bingo_level_medium
        BingoLevel.HARD -> Res.string.bingo_level_hard
    },
)

@Composable
private fun BingoLevel.noteText(): String = stringResource(
    when (this) {
        BingoLevel.EASY -> Res.string.bingo_level_easy_note
        BingoLevel.MEDIUM -> Res.string.bingo_level_medium_note
        BingoLevel.HARD -> Res.string.bingo_level_hard_note
    },
)

private fun splitRange(level: BingoLevel): Pair<String, String> = BingoDraw.splits(level).let { splitText(it.first) to splitText(it.last) }

@Composable
private fun BingoLevel.rangeLine(): String {
    val (fast, slow) = splitRange(this)
    val rate = BingoDraw.rateRange(this)
    return stringResource(Res.string.bingo_level_range, fast, slow, rate.first, rate.last)
}

/** A level as a button: the name and under it, small, the split range. A screen reader says the name, the split and the stroke rate. */
@Composable
private fun LevelButton(level: BingoLevel, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val (a, b) = splitRange(level)
    val rate = BingoDraw.rateRange(level)
    val description = stringResource(Res.string.bingo_level_a11y, level.nameText(), a, b, rate.first, rate.last)
    val ink = if (selected) Color.White else Palette.ink
    Column(
        modifier.heightIn(min = 52.dp).clip(shape).background(if (selected) Palette.ink else Palette.card).border(2.dp, if (selected) Palette.ink else Palette.fieldBorder, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected; contentDescription = description }.padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Txt(level.nameText(), 13, weight = FontWeight.Bold, color = ink, maxLines = 1)
        Txt("$a–$b", 12, color = if (selected) Palette.darkMute else Palette.mute, maxLines = 1)
    }
}

/** The start page of Bingo (solo): what the game is, the level, the own best on that level, and the button that starts it. */
@Composable
fun BingoPage(level: BingoLevel, best: BingoAttempt?, landscape: Boolean, onLevel: (BingoLevel) -> Unit, onStart: () -> Unit, onBack: () -> Unit, onGroup: (() -> Unit)? = null, groupLinked: Boolean = true) {
    PageBody(bottom = { nl.ergobuddy.ui.components.StartButtons(onStart, onGroup, groupLinked = groupLinked, landscape = landscape) }) {
        PageHeader(stringResource(Res.string.bingo_title), stringResource(Res.string.bingo_sub), landscape, stringResource(Res.string.bingo_back), onBack)
        TwoPane(landscape, 1.2f, 1f, left = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(stringResource(Res.string.bingo_rules), 15)
                    Muted(stringResource(Res.string.bingo_level_caps), size = 12)
                    // the three levels side by side, each with its split range under the name, so that they can be compared; stacked at large text
                    if (LocalDensity.current.fontScale >= 1.5f) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (l in BingoLevel.entries) LevelButton(l, l == level, Modifier.fillMaxWidth()) { onLevel(l) } }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (l in BingoLevel.entries) LevelButton(l, l == level, Modifier.weight(1f)) { onLevel(l) } }
                    }
                    Muted(level.noteText(), size = 13)
                    Muted(level.rangeLine(), size = 13)
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted(if (best != null) stringResource(Res.string.bingo_best_line, best.points) else stringResource(Res.string.bingo_best_none), size = 14)
                }
            }
        })
        nl.ergobuddy.ui.components.GroupLockHint(onGroup, groupLinked, landscape)
    }
}
