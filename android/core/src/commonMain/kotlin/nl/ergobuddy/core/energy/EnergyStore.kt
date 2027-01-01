package nl.ergobuddy.core.energy

/** What is stored with a session about its energy: [wh] (null = no power, nothing to show) and the [comparisonId] shown with it (null = none). */
data class EnergyStamp(val wh: Double?, val comparisonId: String?)

/**
 * Where the energy of a saved session is kept, so that the end screen and the history show the same comparison. Implemented by the storage module;
 * kept as an interface so the UI layer does not depend on the database.
 */
interface EnergyStore {
    /** The stored energy of a session; null when the session is not there. */
    suspend fun stamp(sessionId: Long): EnergyStamp?

    /** The comparisons shown for the newest sessions, newest first. */
    suspend fun recentComparisonIds(limit: Int = 30): List<String>

    /** "Nog een": keeps another comparison with the session, so that the history shows what the end screen showed. */
    suspend fun setComparison(sessionId: Long, comparisonId: String)
}
