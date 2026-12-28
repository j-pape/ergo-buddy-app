package nl.ergobuddy.ui

import nl.ergobuddy.ui.game.GameCountdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GameCountdownTest {
    @Test fun inAGroupTheNumberFollowsTheSharedClockAndNotTheMachine() {
        var startsIn = 5_000L
        val countdown = GameCountdown({ startsIn }, 10_000)
        // the machine's clock stands still: it does not matter
        val shown = (5 downTo 1).map { startsIn = it * 1000L; countdown.look(77_000).left }
        assertEquals(listOf(5, 4, 3, 2, 1), shown)
        startsIn = -20
        assertNull(countdown.look(90_000).left)
        assertEquals(89_980, countdown.goMs)
        startsIn = 4_000
        assertNull(countdown.look(95_000).left)
        assertEquals(89_980, countdown.goMs, "the go does not move any more")
    }

    @Test fun aCorrectionOfTheSharedClockNeverCountsBackNorSkipsAndEveryNumberIsSaidOnce() {
        var startsIn = 0L
        val countdown = GameCountdown({ startsIn }, 10_000)
        val said = ArrayList<Int>()
        val shown = listOf(3_900L, 3_100, 2_900, 3_050, 2_950, 700, 650, 600).map {
            startsIn = it
            countdown.look(null).also { look -> look.say?.let(said::add) }.left
        }
        assertEquals(listOf(4, 4, 3, 3, 3, 2, 1, 1), shown)
        assertEquals(listOf(3, 2, 1), said)
    }

    @Test fun aStartThatIsGivenAgainCountsDownAnew() {
        var startsIn: Long? = 2_500L
        val countdown = GameCountdown({ startsIn }, 10_000)
        assertEquals(3, countdown.look(null).say)
        startsIn = null
        assertEquals(3, countdown.look(null).left)
        startsIn = 8_000
        assertEquals(8, countdown.look(null).left)
        startsIn = 7_200
        assertEquals(8, countdown.look(null).left)
    }

    @Test fun whenTheGoPassesBeforeTheMachineSentAnythingItIsFixedAtTheFirstSample() {
        var startsIn = 500L
        val countdown = GameCountdown({ startsIn }, 10_000)
        countdown.look(null)
        startsIn = -100
        countdown.look(null)
        assertNull(countdown.goMs)
        startsIn = -2_100
        countdown.look(50_000)
        assertEquals(47_900, countdown.goMs)
    }

    @Test fun soloCountsFromTheFirstSampleOnTheClockOfTheSource() {
        val countdown = GameCountdown(null, 3_000)
        assertNull(countdown.look(null).left)
        assertEquals(3, countdown.look(1_000).left)
        assertEquals(2, countdown.look(2_500).left)
        assertEquals(1, countdown.look(3_100).left)
        countdown.look(4_200)
        assertEquals(4_000, countdown.goMs)
    }
}
