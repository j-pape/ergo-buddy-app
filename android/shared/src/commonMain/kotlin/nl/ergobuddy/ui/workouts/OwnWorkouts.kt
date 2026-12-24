// Workouts built on the website ("Eigen") and received ones ("Gedeeld"): from the stored document to what the library shows and the engine rows.
package nl.ergobuddy.ui.workouts

import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.workout.exchange.EXCHANGE_SCHEMA_VERSION
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.exchange.ExchangeWorkout
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutTemplate
import nl.ergobuddy.storage.CustomWorkoutEntity

/** The library filters that are not a category. */
enum class LibrarySource { FAVORITES, OWN, SHARED }

/** What a view of an own or shared workout adds. */
data class OwnInfo(val shared: Boolean, val sharedBy: String?, val category: WorkoutCategory?)

/** A stored own or shared workout, readable or not. */
data class OwnWorkout(val id: String, val storedName: String, val shared: Boolean, val sharedBy: String?, val content: ExchangeResult) {
    val workout: ExchangeWorkout? get() = (content as? ExchangeResult.Readable)?.workout

    /** The name shown and stored with a session: the document's, made safe for one line. */
    val name: String get() = workout?.name ?: storedName.replace(Regex("\\s+"), " ").trim().take(80)

    /** The workout in the form of the library for a user with [ftp]; null when it cannot be read. */
    fun template(ftp: Int): WorkoutTemplate? = workout?.let {
        WorkoutTemplate(id, name, it.category ?: WorkoutCategory.DUUR, it.description, it.templates(ftp), it.openEnded)
    }

    /** What a card or the detail page shows; null when it cannot be read. */
    fun view(profile: UserProfile, currentYear: Int): WorkoutView? {
        val template = template(profile.effectiveFtp().value) ?: return null
        // a document the parser accepted but the app cannot turn into targets is simply not offered
        return runCatching { workoutView(template, profile, currentYear) }.getOrNull()?.copy(own = OwnInfo(shared, sharedBy, workout?.category))
    }
}

fun CustomWorkoutEntity.toOwnWorkout() = OwnWorkout(
    id, name, shared = origin == CustomWorkoutEntity.SHARED, sharedBy,
    if (schemaVersion > EXCHANGE_SCHEMA_VERSION) ExchangeResult.NeedsUpdate else ExchangeParser.parse(document),
)
