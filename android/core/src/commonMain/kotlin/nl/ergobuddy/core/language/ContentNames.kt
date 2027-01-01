package nl.ergobuddy.core.language

import nl.ergobuddy.core.ramp.RampProtocol

private val RAMP_STEP_NAME = Regex("""${RampProtocol.STEP_WORD} (\d+ · \d+ W)""")
private val RACE_LEG_NAME = Regex("""(\d+ m) (${CanonicalNames.LEG_HARD}|${CanonicalNames.LEG_EASY})""")

/**
 * What to show for a stored name. Only built-in content is translated, told by its workout id: a workout somebody wrote (own, uploaded or shared)
 * has another id and keeps its names, also when one reads like a built-in one. Anything not in [texts] is shown as stored.
 *
 * Only for showing and speaking: what is stored, synced, exported or sent stays as it is.
 *
 * @param texts the language to show; null = the canonical one, so everything is shown as stored
 */
class ContentNames(private val texts: ContentTexts?) {
    fun workoutName(workoutId: String?, stored: String): String {
        val texts = texts ?: return stored
        return texts.workouts[key(workoutId, stored)]?.name ?: stored
    }

    fun description(workoutId: String?, stored: String): String {
        val texts = texts ?: return stored
        return texts.workouts[workoutId]?.description ?: stored
    }

    fun blockName(workoutId: String?, stored: String): String {
        val texts = texts ?: return stored
        val known = contentTexts(Language.CANONICAL).workouts[workoutId] ?: return stored
        texts.blocks[stored]?.let { return it }
        // the single block of a game or race carries its name
        if (stored == known.name) return texts.workouts[workoutId]?.name ?: stored
        RAMP_STEP_NAME.matchEntire(stored)?.let { m -> return texts.blocks[RampProtocol.STEP_WORD]?.let { "$it ${m.groupValues[1]}" } ?: stored }
        RACE_LEG_NAME.matchEntire(stored)?.let { m -> return texts.blocks[m.groupValues[2]]?.let { "${m.groupValues[1]} $it" } ?: stored }
        NUMBERED_BLOCK.matchEntire(stored)?.let { m -> return texts.blocks[m.groupValues[1]]?.let { "$it ${m.groupValues[2]}" } ?: stored }
        return stored
    }

    private fun key(workoutId: String?, stored: String): String? = when {
        workoutId != RampProtocol.WORKOUT_ID -> workoutId
        stored == RampProtocol.warmup.name -> RAMP_WARMUP_KEY
        stored == RampProtocol.cooldown.name -> RAMP_COOLDOWN_KEY
        else -> workoutId
    }

    companion object {
        fun of(language: Language): ContentNames = ContentNames(if (language == Language.CANONICAL) null else contentTexts(language))
    }
}
