package nl.ergobuddy.core.language

import nl.ergobuddy.core.plan.PlanGoal

/**
 * Words the app itself puts into stored content, in [Language.CANONICAL]. They are part of what is stored, synced, exported and sent: never change
 * them and never translate them there. What is shown goes through [ContentNames].
 */
object CanonicalNames {
    /** The block name of the rest between the rounds of a game. */
    const val REST = "Rust"

    /** The block name of a round of a game: `Ronde 2`. */
    const val ROUND = "Ronde"

    /** The two kinds of legs of a broken race: `500 m rustig`. */
    const val LEG_HARD = "hard"
    const val LEG_EASY = "rustig"

    /** The target text of an all-out test block in a stored session. */
    const val ALL_OUT_TARGET = "Zo hard mogelijk"

    /** The name a block without a name gets in an own or shared workout. It is not translated: it cannot be told apart from a name somebody wrote. */
    const val UNNAMED_BLOCK = "Blok"

    /** What the account lists a generated plan as: `2000 m sneller · 8 weken`, the words of the Schema tab in Dutch. */
    fun scheduleName(goal: PlanGoal, weeks: Int): String {
        val title = when (goal) {
            PlanGoal.FASTER_2K -> "2000 m sneller"
            PlanGoal.FITTER -> "Fitter worden"
            PlanGoal.RAISE_FTP -> "FTP verhogen"
            PlanGoal.WEIGHT_HEALTH -> "Afvallen en gezondheid"
            PlanGoal.RACE -> "Wedstrijd"
        }
        return "$title · ${if (weeks == 1) "1 week" else "$weeks weken"}"
    }
}
