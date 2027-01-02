package nl.ergobuddy.core.language

import nl.ergobuddy.core.bingo.BingoNames
import nl.ergobuddy.core.game.SoloGameNames
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceNames
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.slingshot.SlingshotNames
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/** Name and description of a workout or game in one language. */
data class WorkoutText(val name: String, val description: String = "")

/**
 * The texts of the built-in content in one language (workouts, ramp test, games). A new language adds one of these.
 *
 * @property workouts by workout id (library, game, race), plus [RAMP_WARMUP_KEY] and [RAMP_COOLDOWN_KEY]
 * @property blocks by canonical block name without its number (`Drempel` for `Drempel 2`)
 */
class ContentTexts(val workouts: Map<String, WorkoutText>, val blocks: Map<String, String>)

/** The two parts of the ramp test that run as a workout of their own, under the id of the ramp test. */
const val RAMP_WARMUP_KEY = "ramp-test/warmup"
const val RAMP_COOLDOWN_KEY = "ramp-test/cooldown"

/** A block name with a number behind it: `Drempel 2`, `Tabata 1.3`. */
internal val NUMBERED_BLOCK = Regex("""(.*\S) (\d+(?:\.\d+)*)""")

/** The Dutch texts: taken from the content itself, so there is nothing to keep in step. */
private val dutch: ContentTexts by lazy {
    val workouts = WorkoutLibrary.all.associate { it.id to WorkoutText(it.name, it.description) } +
        SoloGameNames.all.mapValues { WorkoutText(it.value) } +
        RaceCourse.ALL.associate { RaceNames.workoutId(it) to WorkoutText(RaceNames.sessionName(it)) } +
        mapOf(
            SlingshotNames.WORKOUT_ID to WorkoutText(SlingshotNames.SESSION_NAME),
            BingoNames.WORKOUT_ID to WorkoutText(BingoNames.SESSION_NAME),
            RAMP_WARMUP_KEY to WorkoutText(RampProtocol.warmup.name),
            RAMP_COOLDOWN_KEY to WorkoutText(RampProtocol.cooldown.name),
        )
    val blockNames = WorkoutLibrary.all.flatMap { t -> t.blocks.map { it.name } } +
        DemoWorkouts.pyramid.blocks.map { it.name } +
        RampProtocol.warmupBlocks.map { it.name } + RampProtocol.cooldownBlock.name +
        listOf(RampProtocol.STEP_WORD, CanonicalNames.ROUND, CanonicalNames.REST, CanonicalNames.LEG_HARD, CanonicalNames.LEG_EASY)
    ContentTexts(workouts, blockNames.map { NUMBERED_BLOCK.matchEntire(it)?.groupValues?.get(1) ?: it }.associateWith { it })
}

fun contentTexts(language: Language): ContentTexts = when (language) {
    Language.DUTCH -> dutch
    Language.ENGLISH -> english
}
