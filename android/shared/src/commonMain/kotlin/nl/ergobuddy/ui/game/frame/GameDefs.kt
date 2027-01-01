package nl.ergobuddy.ui.game.frame

import nl.ergobuddy.shared.resources.gframe_score_points
import androidx.compose.ui.graphics.Color
import nl.ergobuddy.core.game.GameSpec
import nl.ergobuddy.core.game.SoloGameNames
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.games_climb_text
import nl.ergobuddy.shared.resources.games_command_text
import nl.ergobuddy.shared.resources.games_dive_text
import nl.ergobuddy.shared.resources.games_tug_text
import nl.ergobuddy.shared.resources.ko_how_text
import nl.ergobuddy.shared.resources.ko_title
import nl.ergobuddy.shared.resources.gnew_climb_title
import nl.ergobuddy.shared.resources.gnew_command_title
import nl.ergobuddy.shared.resources.gnew_dive_title
import nl.ergobuddy.shared.resources.gnew_tug_title
import nl.ergobuddy.ui.game.GamePicture

// One definition per new game of 0.7.0. The builder of a game replaces `build = null` by its parts (`GameBuild`) in its own file; the registration, the card and
// the way the score is stored are here, so that nothing else has to change when a game is added.

/** Bergop: push a rock up real mountains; the score is the height in metres after ten minutes. */
val ClimbGame = SoloGameDef(
    GameSpec(SoloGameNames.CLIMB_ID, SoloGameNames.CLIMB, durationSec = 600), GamePicture.CLIMB, Color(0xFFE8F4DC), Res.string.gnew_climb_title, Res.string.games_climb_text,
    groupChoice = "climb", minutes = 10, formatScore = { thousands(it) + " m" },
    // the climb follows the effort of the last two or three strokes (the rock rolls on, it does not jerk)
    smoothing = 0.6,
    build = nl.ergobuddy.ui.climb.ClimbBuild.build,
)

/** Schatduiken: a submarine that follows the effort; the score is the points. */
val DiveGame = SoloGameDef(
    GameSpec(SoloGameNames.DIVE_ID, SoloGameNames.DIVE, durationSec = 240), GamePicture.DIVE, Color(0xFFDDF1FA), Res.string.gnew_dive_title, Res.string.games_dive_text,
    groupChoice = "dive", minutes = 4, formatScore = { thousands(it) }, scoreWords = Res.string.gframe_score_points,
    // the boat follows the last stroke: 0.8 new and 0.2 old (the run holds small differences and lets the boat sink when the rower stops)
    smoothing = 0.8,
    build = nl.ergobuddy.ui.game.dive.DiveBuild,
)

/** Touwtrekken: two teams, one rope; solo against the app, the score is the number of rounds won. */
val TugGame = SoloGameDef(
    GameSpec(SoloGameNames.TUG_ID, SoloGameNames.TUG, durationSec = 180), GamePicture.TUG, Color(0xFFF1E6FF), Res.string.gnew_tug_title, Res.string.games_tug_text,
    groupChoice = "tug", minutes = 3, formatScore = { it.toString() },
    // the rope jerks with every stroke: the effort is the last stroke, hardly smoothed
    smoothing = 0.9, build = nl.ergobuddy.ui.tug.TugBuild,
)

/** Commando: eight orders, only the ones with "commando" are to be done; the score is the order reached. */
val CommandGame = SoloGameDef(
    GameSpec(SoloGameNames.COMMAND_ID, SoloGameNames.COMMAND, durationSec = 240, rules = nl.ergobuddy.core.command.CommandRun.RULES), GamePicture.COMMAND, Color(0xFFFFE0E0), Res.string.gnew_command_title, Res.string.games_command_text,
    groupChoice = "command", minutes = 4, formatScore = { it.toString() },
    build = nl.ergobuddy.ui.game.command.CommandBuild,
)

/** Afvalrace: a choice within Race, not a card of its own; the score is the minutes lasted. */
val KnockoutGame = SoloGameDef(
    GameSpec(SoloGameNames.KNOCKOUT_ID, SoloGameNames.KNOCKOUT, durationSec = 600), GamePicture.CLIMB, Color(0xFFFFE9D6), Res.string.ko_title, Res.string.ko_how_text,
    groupChoice = "knockout-ftp", minutes = 10, formatScore = { "$it min" },
)
