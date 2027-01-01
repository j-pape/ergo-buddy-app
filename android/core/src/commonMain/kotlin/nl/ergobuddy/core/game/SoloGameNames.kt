package nl.ergobuddy.core.game

/** The stored ids and canonical session names of the solo games; see `GameSpec`. Slingshot, Bingo and Race have their own. */
object SoloGameNames {
    const val CLIMB_ID = "climb"
    const val CLIMB = "Bergop"
    const val DIVE_ID = "dive"
    const val DIVE = "Schatduiken"
    const val TUG_ID = "tug"
    const val TUG = "Touwtrekken"
    const val COMMAND_ID = "command"
    const val COMMAND = "Commando"
    const val KNOCKOUT_ID = "knockout"
    const val KNOCKOUT = "Afvalrace"

    val all: Map<String, String> = mapOf(CLIMB_ID to CLIMB, DIVE_ID to DIVE, TUG_ID to TUG, COMMAND_ID to COMMAND, KNOCKOUT_ID to KNOCKOUT)
}
