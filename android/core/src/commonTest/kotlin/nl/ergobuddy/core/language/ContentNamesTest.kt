package nl.ergobuddy.core.language

import nl.ergobuddy.core.bingo.BingoNames
import nl.ergobuddy.core.game.SoloGameNames
import nl.ergobuddy.core.plan.schedule.UploadedSchedule
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceNames
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.ramp.StoredStep
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContentNamesTest {
    /** A made-up second language: every text of the Dutch one with `x:` before it. */
    private val other = contentTexts(Language.DUTCH).let { nl ->
        ContentTexts(
            nl.workouts.mapValues { WorkoutText("x:${it.value.name}", "x:${it.value.description}") },
            nl.blocks.mapValues { "x:${it.value}" },
        )
    }
    private val names = ContentNames(other)

    @Test
    fun builtInContentIsLookedUp() {
        val t = WorkoutLibrary.drempel3x8
        assertEquals("x:Drempel 3×8", names.workoutName(t.id, t.name))
        assertEquals("x:${t.description}", names.description(t.id, t.description))
        assertEquals("x:Drempel 2", names.blockName(t.id, "Drempel 2"))
        assertEquals("x:Rust", names.blockName(t.id, "Rust"))
        assertEquals("x:Tabata 1.3", names.blockName(WorkoutLibrary.tabata.id, "Tabata 1.3"))
        assertEquals("x:Rust tussen rondes", names.blockName(WorkoutLibrary.tabata.id, "Rust tussen rondes"))
    }

    @Test
    fun oldSessionsShowTheNameOfNow() {
        assertEquals("x:Duur 25", names.workoutName("duur-25", "Duur 25 (old name)"))
    }

    @Test
    fun theRampTestAndItsPartsAreLookedUp() {
        val id = RampProtocol.WORKOUT_ID
        assertEquals("x:FTP-test (ramp)", names.workoutName(id, RampProtocol.NAME))
        assertEquals("x:Opwarmen", names.workoutName(id, RampProtocol.warmup.name))
        assertEquals("x:Cooldown", names.workoutName(id, RampProtocol.cooldown.name))
        assertEquals("x:Versnelling 2", names.blockName(id, "Versnelling 2"))
        assertEquals("x:Stap 3 · 150 W", names.blockName(id, RampProtocol.stepName(3, 150)))
    }

    @Test
    fun gamesAndRacesAreLookedUp() {
        assertEquals("x:Bergop", names.workoutName(SoloGameNames.CLIMB_ID, "Bergop"))
        assertEquals("x:Bergop", names.blockName(SoloGameNames.CLIMB_ID, "Bergop"))
        assertEquals("x:Ronde 3", names.blockName(BingoNames.WORKOUT_ID, "Ronde 3"))
        val broken = RaceCourse.ALL.first { it.isBroken }
        assertEquals("500 m x:rustig", names.blockName(RaceNames.workoutId(broken), "500 m rustig"))
        val straight = RaceCourse.ALL.first { !it.isBroken }
        assertEquals("x:${RaceNames.sessionName(straight)}", names.blockName(RaceNames.workoutId(straight), RaceNames.sessionName(straight)))
    }

    @Test
    fun whatSomebodyWroteIsNeverLookedUp() {
        val ids = listOf(null, "0b6f3c1e-own-workout", "groep-1a2b3c", UploadedSchedule.ownWorkoutId("schedule", "duur-25"))
        for (id in ids) {
            for (name in listOf("Rust", "Drempel", "Drempel 2", "Duur 25", "Bergop")) {
                assertEquals(name, names.workoutName(id, name))
                assertEquals(name, names.blockName(id, name))
                assertEquals(name, names.description(id, name))
            }
        }
    }

    @Test
    fun aBlockThatIsNotInTheTableFallsBackToTheStoredText() {
        assertEquals("Iets anders 4", names.blockName("duur-25", "Iets anders 4"))
    }

    @Test
    fun theCanonicalLanguageShowsWhatIsStored() {
        val dutch = ContentNames.of(Language.DUTCH)
        assertEquals("Oude naam", dutch.workoutName("duur-25", "Oude naam"))
        assertEquals("Oude tekst", dutch.description("duur-25", "Oude tekst"))
        assertEquals("Drempel 2", dutch.blockName("drempel-3x8", "Drempel 2"))
    }

    /** A language that misses a text fails here. */
    @Test
    fun everyLanguageHasEveryText() {
        val blockNames = (WorkoutLibrary.all.flatMap { t -> t.blocks.map { it.name } } + DemoWorkouts.pyramid.blocks.map { it.name } +
            RampProtocol.warmupBlocks.map { it.name }).map { NUMBERED_BLOCK.matchEntire(it)?.groupValues?.get(1) ?: it }.toSet()
        for (language in Language.entries) {
            val texts = contentTexts(language)
            val canonical = contentTexts(Language.CANONICAL)
            assertEquals(emptySet(), canonical.workouts.keys - texts.workouts.keys, "$language: workouts")
            assertEquals(emptySet(), canonical.blocks.keys - texts.blocks.keys, "$language: blocks")
            assertEquals(emptySet(), blockNames - texts.blocks.keys, "$language: library blocks")
            for (t in WorkoutLibrary.all) {
                val text = texts.workouts.getValue(t.id)
                assertTrue(text.name.isNotBlank() && text.description.isNotBlank(), "$language: ${t.id}")
            }
        }
    }

    @Test
    fun anOldStoredRampSessionStillGivesItsStepScheme() {
        // literally as it was stored, not built with the code of today
        val stored = listOf(
            StoredStep(0, "Rustig inroeien", 300, null),
            StoredStep(7, "Stap 1 · 100 W", 60, 100),
            StoredStep(8, "Stap 2 · 110 W", 60, 110),
        )
        val scheme = RampProtocol.schemeFromBlocks(stored)!!
        assertEquals(10, scheme.stepW)
        assertEquals(60, scheme.stepSec)
    }
}
