package nl.ergobuddy.ui.group

import androidx.compose.runtime.Composable
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.shared.resources.*
import org.jetbrains.compose.resources.stringResource

/** What the invitation and the lobby say about a game: who wins, what is played, and what the others see of you. */
internal class GameTexts(val winner: String, val rules: String, val shared: String)

@Composable
internal fun gameTexts(game: Game): GameTexts = when (game) {
    is Game.Race -> GameTexts(stringResource(Res.string.grace_wins), stringResource(Res.string.grace_same), stringResource(Res.string.grace_name_note))
    is Game.Bingo -> GameTexts(
        stringResource(Res.string.gbi_winner, bingoLevelName(game.level)), stringResource(Res.string.gbi_rules), stringResource(Res.string.gbi_name_note),
    )
    Game.Slingshot -> GameTexts(stringResource(Res.string.gsl_winner), stringResource(Res.string.gsl_rules), stringResource(Res.string.gsl_name_note))
}

@Composable
internal fun bingoLevelName(level: BingoLevel): String = stringResource(
    when (level) {
        BingoLevel.EASY -> Res.string.bingo_level_easy
        BingoLevel.MEDIUM -> Res.string.bingo_level_medium
        BingoLevel.HARD -> Res.string.bingo_level_hard
    },
)
