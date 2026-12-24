package nl.ergobuddy.core.fitness

/**
 * What fitness tracking needs to remember. It never changes the FTP itself: when fitness seems to have changed it only suggests a real test
 *, so that the figure only changes when the user agrees.
 *
 * @property comparisonSinceMs the comparison starts over after this moment (last test or typed in FTP); null = since the first measurement
 * @property quietUntilMs no suggestion before this time ("Niet nu")
 * @property testPlanned a test is the next workout
 */
data class TestAdviceState(
    val comparisonSinceMs: Long? = null,
    val quietUntilMs: Long? = null,
    val testPlanned: Boolean = false,
)

/** When to suggest a test, and the answers as pure state transitions. */
object TestAdvisor {
    /**
     * The direction to word the suggestion with ([FitnessVerdict.BETTER] or [FitnessVerdict.LOWER]), or null: no change found, a test is already
     * planned, or too soon after "Niet nu".
     */
    fun suggestion(state: TestAdviceState, comparison: FitnessComparison, nowMs: Long): FitnessVerdict? {
        if (comparison !is FitnessComparison.Compared || comparison.verdict == FitnessVerdict.NO_CHANGE) return null
        if (state.testPlanned) return null
        if (state.quietUntilMs != null && nowMs < state.quietUntilMs) return null
        return comparison.verdict
    }

    /** "Niet nu": the baseline stays and there is no new suggestion for two months. */
    fun notNow(state: TestAdviceState, nowMs: Long): TestAdviceState = state.copy(
        quietUntilMs = nowMs + FitnessConfig.DAYS_QUIET_AFTER_NOT_NOW * FitnessConfig.DAY_MS,
        testPlanned = false,
    )

    /**
     * "Test plannen". Removing a planned test that the app had suggested is answered with [notNow]; removing one the user planned on their own with
     * [unplan], because the two quiet months are only about suggestions.
     */
    fun planTest(state: TestAdviceState): TestAdviceState = state.copy(testPlanned = true)

    fun unplan(state: TestAdviceState): TestAdviceState = state.copy(testPlanned = false)

    /**
     * A new baseline: after an FTP test, **whatever its result** (also the same FTP, so that the same signal does not return at once), and when the
     * user types in another FTP.
     */
    fun startOver(nowMs: Long): TestAdviceState = TestAdviceState(comparisonSinceMs = nowMs)
}
