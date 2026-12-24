package nl.ergobuddy.core.fitness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TestAdvisorTest {
    private val state = TestAdviceState()

    private fun compared(verdict: FitnessVerdict) = FitnessComparison.Compared(verdict, 0.12, 0.01, 150, 170.0, 190.0)

    private fun suggestion(s: TestAdviceState, nowMs: Long, verdict: FitnessVerdict = FitnessVerdict.BETTER) =
        TestAdvisor.suggestion(s, compared(verdict), nowMs)

    @Test
    fun suggestsOnlyWhenSomethingChanged() {
        assertEquals(FitnessVerdict.BETTER, suggestion(state, 0))
        assertEquals(FitnessVerdict.LOWER, suggestion(state, 0, FitnessVerdict.LOWER))
        assertNull(suggestion(state, 0, FitnessVerdict.NO_CHANGE))
        assertNull(TestAdvisor.suggestion(state, FitnessComparison.NotEnoughData(NotComparableReason.TOO_FEW_MEASUREMENTS, 0, 11), 0))
    }

    @Test
    fun notNowIsQuietForTwoMonthsAndKeepsTheBaseline() {
        val quiet = TestAdvisor.notNow(TestAdviceState(comparisonSinceMs = 7), 0)
        assertEquals(7L, quiet.comparisonSinceMs)
        assertNull(suggestion(quiet, 61 * DAY - 1))
        assertEquals(FitnessVerdict.BETTER, suggestion(quiet, 61 * DAY))
    }

    @Test
    fun noSuggestionWhileATestIsPlanned() {
        val planned = TestAdvisor.planTest(state)
        assertEquals(state.copy(testPlanned = false), TestAdvisor.unplan(planned))
        assertNull(suggestion(planned, 100 * DAY))
        assertNull(suggestion(TestAdvisor.notNow(planned, 0), 1), "removing the planned test counts as not now")
        assertEquals(FitnessVerdict.BETTER, suggestion(TestAdvisor.notNow(planned, 0), 61 * DAY))
    }

    @Test
    fun aTestStartsANewBaseline() {
        assertEquals(TestAdviceState(comparisonSinceMs = 100 * DAY), TestAdvisor.startOver(100 * DAY))
    }
}
