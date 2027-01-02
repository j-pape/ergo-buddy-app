package nl.ergobuddy.group

import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.group.DiveRoute
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.group.GroupProgress
import nl.ergobuddy.core.group.KnockoutMeasure
import nl.ergobuddy.core.race.RaceCourse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The kept group says what it does as well as its stored name, so that it can be named in the language of the app when it is offered again. */
class SavedGroupLanguageTest {
    private fun saved(libraryId: String? = null, game: Game? = null) =
        SavedGroup("ABCD2345", "Sanne", "m1", false, "t", "Duurtraining 3×10", null, 1, null, GroupProgress(null, emptyList(), emptyList(), null, null), libraryId = libraryId, game = game)

    @Test
    fun whatTheGroupDoesIsKept() {
        val games = listOf(
            Game.Tug, Game.Climb, Game.Command, Game.Slingshot, Game.Dive(DiveRoute.CAVE), Game.Knockout(KnockoutMeasure.WATT), Game.Bingo(BingoLevel.HARD),
            Game.Race(RaceCourse.ALL.first()),
        )
        for (game in games) assertEquals(game, SavedGroup.decode(saved(game = game).encode())!!.game)
        val library = SavedGroup.decode(saved(libraryId = "duurtraining-3x10").encode())!!
        assertEquals("duurtraining-3x10", library.libraryId)
        assertEquals("Duurtraining 3×10", library.workoutName)
        assertNull(library.game)
    }

    @Test
    fun aFileOfAnEarlierVersionStillReads() {
        val old = SavedGroup.decode(saved().encode())!!
        assertNull(old.libraryId)
        assertNull(old.game)
        assertEquals("Duurtraining 3×10", old.workoutName)
    }
}
