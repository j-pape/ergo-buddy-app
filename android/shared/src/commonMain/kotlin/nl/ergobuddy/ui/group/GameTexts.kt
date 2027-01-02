package nl.ergobuddy.ui.group

import nl.ergobuddy.core.group.DiveRoute
import nl.ergobuddy.core.group.KnockoutMeasure
import nl.ergobuddy.ui.components.contentNames
import nl.ergobuddy.ui.race.raceNameRes
import androidx.compose.runtime.Composable
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the invitation and the lobby say about a game: who wins, what is played, and what the others see of you. */
internal class GameTexts(val winner: String, val rules: String, val shared: String)

@Composable
internal fun gameTexts(game: Game): GameTexts = when (game) {
    is Game.Race -> GameTexts(stringResource(Res.string.grace_wins), stringResource(Res.string.grace_same), stringResource(Res.string.grace_name_note))
    is Game.Bingo -> GameTexts(
        stringResource(Res.string.gbi_winner, bingoLevelName(game.level)), stringResource(Res.string.gbi_rules), stringResource(Res.string.gbi_name_note),
    )
    Game.Tug -> GameTexts("", stringResource(Res.string.gnew_tug_rules), seen(Res.string.gnew_tug_seen))
    is Game.Dive -> GameTexts(stringResource(Res.string.gnew_dive_wins), stringResource(Res.string.gnew_dive_rules), seen(Res.string.gnew_dive_seen))
    Game.Climb -> GameTexts("", stringResource(Res.string.gnew_climb_rules), seen(Res.string.gnew_climb_seen))
    Game.Command -> GameTexts(stringResource(Res.string.gnew_command_wins), stringResource(Res.string.gnew_command_rules), seen(Res.string.gnew_command_seen))
    is Game.Knockout -> GameTexts("", stringResource(Res.string.gnew_knockout_rules), seen(Res.string.gnew_knockout_seen))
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

/** What the others see, as the owner approved it, with what never leaves the phone. */
@Composable
private fun seen(text: StringResource): String = stringResource(text) + " " + stringResource(Res.string.gnew_never)

/** What a game is called, with the choice that was made in it (a distance, a level, a water). */
@Composable
internal fun gameName(game: Game): String = when (game) {
    is Game.Race -> stringResource(raceNameRes(game.course)).let { if (game.course.isBroken) it else stringResource(Res.string.race_group_choice, it) }
    is Game.Bingo -> "${stringResource(Res.string.bingo_title)} ${bingoLevelName(game.level)}"
    is Game.Dive -> "${stringResource(Res.string.gnew_dive_title)} ${stringResource(if (game.route == DiveRoute.CAVE) Res.string.dive_route_cave else Res.string.dive_route_reef)}"
    is Game.Knockout -> "${stringResource(Res.string.ko_title)} ${stringResource(if (game.measure == KnockoutMeasure.FTP) Res.string.ko_ftp else Res.string.ko_watt)}"
    Game.Slingshot -> stringResource(Res.string.slingshot_title)
    Game.Climb -> stringResource(Res.string.gnew_climb_title)
    Game.Command -> stringResource(Res.string.gnew_command_title)
    Game.Tug -> stringResource(Res.string.gnew_tug_title)
}

/**
 * The name of what a group does, for showing: a game by what it is, a library workout in the language of the app, anything else as it was given. The
 * name that is kept and sent stays the Dutch one.
 */
@Composable
internal fun groupWorkoutName(stored: String, libraryId: String?, game: Game?): String =
    if (game != null) gameName(game) else contentNames().workoutName(libraryId, stored)
