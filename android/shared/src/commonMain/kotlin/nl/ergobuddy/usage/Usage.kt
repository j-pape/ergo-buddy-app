package nl.ergobuddy.usage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nl.ergobuddy.group.TextStore

/** What is counted (the names are those of `contracts/usage/openapi.yaml`). */
enum class UsageEvent(val wire: String) {
    WORKOUT_STARTED("workout_started"),
    WORKOUT_FINISHED("workout_finished"),
    GAME_STARTED("game_started"),
    GAME_FINISHED("game_finished"),
}

/** The item of a workout that is not in the library: never a title. */
const val OWN_WORKOUT = "own"

/** What the screens that run a workout or game tell. Only [UsageTracker] does anything with it. */
interface UsageRecorder {
    fun record(event: UsageEvent, item: String)

    object None : UsageRecorder {
        override fun record(event: UsageEvent, item: String) {}
    }
}

/** Whether the rower said yes to counting. [NOT_ASKED] counts as no: the question is asked once, in the first start of a new installation. */
enum class UsageConsent(val wire: String?) { NOT_ASKED(null), YES("yes"), NO("no") }

/** One line of a report. */
data class UsageCount(val event: UsageEvent, val item: String, val count: Int)

/** Sends one report; what comes back is not used: a report is sent once, whatever the answer. */
fun interface UsageApi {
    suspend fun send(counts: List<UsageCount>)
}

/** The request body of the contract (version 1). The split keeps a report within 40 events and 4096 bytes. */
object UsageReport {
    const val MAX_EVENTS = 40
    const val MAX_BYTES = 4096
    const val MAX_COUNT = 50

    fun json(counts: List<UsageCount>): String = buildJsonObject {
        put("v", 1)
        put("events", buildJsonArray {
            for (c in counts) add(buildJsonObject { put("event", c.event.wire); put("item", c.item); put("count", c.count) })
        })
    }.toString()

    /** The counts for one report and the rest for the next occasion. */
    fun split(counts: List<UsageCount>): Pair<List<UsageCount>, List<UsageCount>> {
        val batch = ArrayList<UsageCount>()
        for (c in counts) {
            if (batch.size == MAX_EVENTS || json(batch + c).encodeToByteArray().size > MAX_BYTES) break
            batch += c
        }
        return batch to counts.drop(batch.size)
    }
}

/**
 * The anonymous counts of started and finished workouts and games, and the consent to send them. Nothing is kept or sent before the rower says yes; saying no
 * (or switching off) deletes what waits. The counts wait in a small file; a report is made of them at the start of the app and after a finished training or game, and
 * they are taken out of the file BEFORE the report is sent: a count that is lost is better than one that is counted twice. A failure is silent.
 *
 * [enabled] is false for the simulated rower's world: a debug build counts nothing and sends nothing.
 */
class UsageTracker(
    private val store: TextStore,
    private val api: UsageApi,
    private val scope: CoroutineScope,
    private val enabled: Boolean = true,
) : UsageRecorder {
    private val lock = Mutex()
    private val counts = LinkedHashMap<Pair<UsageEvent, String>, Int>()
    private val _consent = MutableStateFlow(UsageConsent.NOT_ASKED)
    val consent: StateFlow<UsageConsent> = _consent.asStateFlow()
    private val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        scope.launch {
            lock.withLock {
                runCatching { read(store.load()) }
                loaded.complete(Unit)
            }
            flush()
        }
    }

    /** The answer of the rower: in the first start of a new installation, or the switch in the settings. Anything but yes deletes the waiting counts at once. */
    fun setConsent(value: UsageConsent) {
        _consent.value = value
        scope.launch {
            loaded.await()
            lock.withLock {
                if (value != UsageConsent.YES) counts.clear()
                write()
            }
            if (value == UsageConsent.YES) flush()
        }
    }

    override fun record(event: UsageEvent, item: String) {
        if (!enabled || _consent.value != UsageConsent.YES) return
        scope.launch {
            loaded.await()
            lock.withLock {
                if (_consent.value != UsageConsent.YES) return@withLock
                val key = event to item.take(80)
                counts[key] = minOf((counts[key] ?: 0) + 1, UsageReport.MAX_COUNT)
                write()
            }
            if (event == UsageEvent.WORKOUT_FINISHED || event == UsageEvent.GAME_FINISHED) flush()
        }
    }

    /** One report with what waits (at most as much as the contract allows), when the rower said yes. */
    suspend fun flush() {
        if (!enabled) return
        val batch = lock.withLock {
            if (_consent.value != UsageConsent.YES || counts.isEmpty()) return
            val (batch, rest) = UsageReport.split(counts.map { (k, n) -> UsageCount(k.first, k.second, n) })
            if (batch.isEmpty()) return
            counts.clear()
            for (c in rest) counts[c.event to c.item] = c.count
            // the counts are gone from the file before the request is made
            write()
            batch
        }
        runCatching { api.send(batch) }
    }

    /** What waits, for the tests and the settings. */
    suspend fun waiting(): List<UsageCount> = lock.withLock { counts.map { (k, n) -> UsageCount(k.first, k.second, n) } }

    private suspend fun write() {
        val value = _consent.value
        if (value == UsageConsent.NOT_ASKED) { runCatching { store.save(null) }; return }
        val text = buildJsonObject {
            put("consent", value.wire)
            put("counts", buildJsonArray { for ((k, n) in counts) add(buildJsonObject { put("event", k.first.wire); put("item", k.second); put("count", n) }) })
        }.toString()
        runCatching { store.save(text) }
    }

    private fun read(text: String?) {
        if (text == null) return
        val root = Json.parseToJsonElement(text).jsonObject
        _consent.value = UsageConsent.entries.firstOrNull { it.wire != null && it.wire == root["consent"]?.jsonPrimitive?.contentOrNull } ?: UsageConsent.NOT_ASKED
        if (_consent.value != UsageConsent.YES) return
        for (e in (root["counts"] as? JsonArray).orEmpty()) {
            val o = e as? JsonObject ?: continue
            val event = UsageEvent.entries.firstOrNull { it.wire == o["event"]?.jsonPrimitive?.contentOrNull } ?: continue
            val item = o["item"]?.jsonPrimitive?.contentOrNull ?: continue
            val n = o["count"]?.jsonPrimitive?.intOrNull ?: continue
            counts[event to item] = n.coerceIn(1, UsageReport.MAX_COUNT)
        }
    }
}
