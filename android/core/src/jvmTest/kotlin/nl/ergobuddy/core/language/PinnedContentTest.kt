package nl.ergobuddy.core.language

import java.io.File
import nl.ergobuddy.core.bingo.BingoNames
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceNames
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.slingshot.SlingshotNames
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the Dutch content as it is stored, synced, exported and sent to other phones: these values are canonical and may only change on purpose.
 * The actual text is written to `build/pinned/content.txt`, to compare with `src/jvmTest/resources/pinned/content.txt` after such a change.
 */
class PinnedContentTest {
    private fun render(): String = buildString {
        for (t in WorkoutLibrary.all) {
            appendLine("${t.id}|${t.name}|${t.category.label}|${t.description}|${t.blocks.joinToString(";") { it.name }}")
        }
        appendLine("categories|" + WorkoutCategory.entries.joinToString(";") { it.label })
        appendLine("demo|${DemoWorkouts.pyramid.name}|${DemoWorkouts.pyramid.blocks.joinToString(";") { it.name }}")
        appendLine("ramp|${RampProtocol.NAME}|${RampProtocol.warmup.name}|${RampProtocol.cooldown.name}|${RampProtocol.stepName(3, 150)}")
        appendLine("race|" + RaceCourse.ALL.joinToString(";") { "${RaceNames.workoutId(it)}=${RaceNames.sessionName(it)}" })
        appendLine("games|${BingoNames.SESSION_NAME}|${SlingshotNames.SESSION_NAME}")
    }

    @Test
    fun contentIsUnchanged() {
        val actual = render()
        File("build/pinned").apply { mkdirs() }.resolve("content.txt").writeText(actual)
        assertEquals(javaClass.getResource("/pinned/content.txt")?.readText().orEmpty(), actual)
    }
}
