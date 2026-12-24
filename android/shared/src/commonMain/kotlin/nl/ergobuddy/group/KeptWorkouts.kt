package nl.ergobuddy.group

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.exchange.ExchangeWorkout
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.CustomWorkoutRepository

/** A workout somebody else started a group with, which this phone did not have. [key] is also the workout id of that training in Historie. */
data class WorkoutOffer(val key: String, val name: String, val document: String, val maker: String)

/**
 * The workouts of the group trainings this phone rowed along with, so that one can still be kept afterwards: after the group, and later from the
 * training in Historie. Kept means: among the shared workouts, with the maker's name, on this phone only.
 */
class KeptWorkouts(private val store: TextStore, private val workouts: CustomWorkoutRepository, private val nowMs: () -> Long) {
    private val lock = Mutex()

    suspend fun remember(offer: WorkoutOffer): Unit = lock.withLock {
        val all = read().filterNot { it.key == offer.key } + offer
        store.save(JsonArray(all.takeLast(REMEMBERED).map(::encode)).toString())
    }

    /** The workout of training [key]; null when there is none, or when this phone has it already (also under another name or id). */
    suspend fun offer(key: String?): WorkoutOffer? = lock.withLock { missing(key) }

    /** Keeps it; false when there is nothing to keep. */
    suspend fun keep(key: String): Boolean = lock.withLock {
        val offer = missing(key) ?: return false
        val root = runCatching { Json.parseToJsonElement(offer.document) as JsonObject }.getOrNull() ?: return false
        val name = freeName(offer.name)
        val document = JsonObject(root + ("name" to JsonPrimitive(name))).toString()
        workouts.addShared(
            CustomWorkoutEntity(
                offer.key, CustomWorkoutEntity.SHARED, name, (root["category"] as? JsonPrimitive)?.contentOrNull, offer.maker, version = 1,
                schemaVersion = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: 1, document = document, accountId = null, shareCode = null,
                updatedAt = nowMs(),
            ),
        )
        true
    }

    private suspend fun missing(key: String?): WorkoutOffer? {
        val offer = read().firstOrNull { it.key == key } ?: return null
        val shape = shape(offer.document) ?: return null
        val own = workouts.all()
        val known = own.any { it.id == offer.key || shape(it.document) == shape } || WorkoutLibrary.all.any { template ->
            shape == shape(template.resolve(CONTEXT), template.openEnded)
        }
        return offer.takeUnless { known }
    }

    /** "Name", or "Name (2)" when another workout on this phone is called that already. */
    private suspend fun freeName(name: String): String {
        val taken = workouts.all().map { readable(it.document)?.name ?: it.name }.toSet()
        if (name !in taken) return name
        return generateSequence(2) { it + 1 }.map { "${name.take(MAX_NAME - 6)} ($it)" }.first { it !in taken }
    }

    private suspend fun read(): List<WorkoutOffer> = runCatching {
        (Json.parseToJsonElement(store.load().orEmpty()) as JsonArray).map { element ->
            val o = element as JsonObject
            fun text(key: String) = (o.getValue(key) as JsonPrimitive).content
            WorkoutOffer(text("key"), text("name"), text("document"), text("maker"))
        }
    }.getOrDefault(emptyList())

    private fun encode(offer: WorkoutOffer) = buildJsonObject {
        put("key", offer.key)
        put("name", offer.name)
        put("document", offer.document)
        put("maker", offer.maker)
    }

    private fun readable(document: String): ExchangeWorkout? = (ExchangeParser.parse(document) as? ExchangeResult.Readable)?.workout

    private fun shape(document: String): Any? = readable(document)?.let { workout ->
        runCatching { shape(Workout(workout.name, workout.templates(FTP).map { it.resolve(CONTEXT) }), workout.openEnded) }.getOrNull()
    }

    /** What makes two workouts the same one: what is rowed, not what it is called. */
    private fun shape(workout: Workout, openEnded: Boolean): Any = openEnded to workout.blocks.map { Triple(it.kind, it.duration, it.target) to it.spmRange }

    companion object {
        private const val REMEMBERED = 20
        private const val MAX_NAME = 80
        private const val FTP = 200
        private val CONTEXT = ResolveContext(EffectiveFtp(FTP, false), HeartRateZones())

        fun key(document: String): String = "groep-" + document.hashCode().toUInt().toString(16)
    }
}
