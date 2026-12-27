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

/** The start page of Bingo (solo): what the game is, the level, the own best on that level, and the button that starts it. */
@Composable
fun BingoPage(level: BingoLevel, best: BingoAttempt?, landscape: Boolean, onLevel: (BingoLevel) -> Unit, onStart: () -> Unit, onBack: () -> Unit, onGroup: (() -> Unit)? = null, groupLinked: Boolean = true) {
    PageBody(bottom = { nl.ergobuddy.ui.components.StartButtons(onStart, onGroup, groupLinked = groupLinked) }) {
        PageHeader(stringResource(Res.string.bingo_title), stringResource(Res.string.bingo_sub), landscape, stringResource(Res.string.bingo_back), onBack)
        TwoPane(landscape, 1.2f, 1f, left = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(stringResource(Res.string.bingo_rules), 15)
                    Muted(stringResource(Res.string.bingo_level_caps), size = 12)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (l in BingoLevel.entries) {
                            PillButton(l.nameText(), { onLevel(l) }, Modifier.weight(1f), if (l == level) ButtonStyle.PRIMARY else ButtonStyle.OUTLINE, height = 40.dp)
                        }
                    }
                    Muted(level.noteText(), size = 13)
                }
            }
        }, right = {
            Card(radius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted(if (best != null) stringResource(Res.string.bingo_best_line, best.points) else stringResource(Res.string.bingo_best_none), size = 14)
                }
            }
        })
    }
}
