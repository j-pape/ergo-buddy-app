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

    /** The app came to the foreground after a cold start or after 30 minutes away; the item is the platform (`android` or `ios`). */
    APP_OPENED("app_opened"),

    /** Sent in addition to a started workout or game, at the same moment: alone, or in a group as the host or a guest. The item is [UsageRole.item]. */
    SESSION_STARTED("session_started"),
}

/** Whether a workout or game is done alone, or in a group by the phone that made the group (host) or by one that joined it (guest). */
enum class UsageRole(private val kind: String) {
    SOLO("solo"), GROUP_HOST("group_host"), GROUP_GUEST("group_guest");

    /** `workout_solo`, `game_group_host` and so on, the items of the contract. */
    fun item(workout: Boolean): String = (if (workout) "workout_" else "game_") + kind
}

/** The role of this phone in a group, from "this phone made the group"; null when that is not known (nothing is counted then, rather than a guess). */
fun usageRoleOf(starter: Boolean?): UsageRole? = when (starter) { true -> UsageRole.GROUP_HOST; false -> UsageRole.GROUP_GUEST; null -> null }

/** The start of a workout or game: [event] with its [item], and in addition how it is done ([role]; nothing when that is not known). */
fun UsageRecorder.recordStart(event: UsageEvent, item: String, role: UsageRole?) {
    record(event, item)
    if (role != null) record(UsageEvent.SESSION_STARTED, role.item(workout = event == UsageEvent.WORKOUT_STARTED))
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

/**
 * When the app counts as opened: it comes to the foreground after a cold start (the first time in this process), or after at least [awayMs] in the background. A
 * rotation or the recreation of the activity is a short gap, so it never counts; a process that starts without a screen (a service, Bluetooth) has not come to the
 * foreground yet, so it does not count until a screen shows. A workout that runs while the app is away keeps it the same opening: the time away only starts when the
 * workout is over.
 */
class OpeningClock(private val clock: () -> Long, private val awayMs: Long = AWAY_MS) {
    private var seen = false
    private var inForeground = false
    private var workout = false
    private var idleSince: Long? = null

    /** The app is in front; true when that is a new opening. */
    fun foreground(): Boolean {
        if (inForeground) return false
        inForeground = true
        val since = idleSince
        val opening = !seen || (since != null && clock() - since >= awayMs)
        seen = true
        idleSince = null
        return opening
    }

    fun background() {
        if (!inForeground) return
        inForeground = false
        idleSince = if (workout) null else clock()
    }

    /** A workout or game screen is (not) running: while it runs there is no time away. */
    fun workoutActive(active: Boolean) {
        workout = active
        if (!inForeground && seen) idleSince = if (active) null else clock()
    }

    companion object {
        const val AWAY_MS = 30 * 60 * 1000L
    }
}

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
 * The anonymous counts of started and finished workouts and games and of how often the app is opened, and the consent to send them. Nothing is kept or sent before the rower says yes; saying no
 * (or switching off) deletes what waits. The counts wait in a small file; a report is made of them at the start of the app and after a finished training or game, and
 * they are taken out of the file BEFORE the report is sent: a count that is lost is better than one that is counted twice. A failure is silent.
 *
 * The consent belongs to a wording of the question ([WORDING]): a yes to an older wording keeps covering workouts and games, but not the openings, which are neither
 * kept nor sent until the question has been answered again ([questionDue]). The answer, whichever it is, ends that question for good.
 *
 * [enabled] is false for the simulated rower's world: a debug build counts nothing and sends nothing.
 */
class UsageTracker(
    private val store: TextStore,
    private val api: UsageApi,
    private val scope: CoroutineScope,
    private val enabled: Boolean = true,
    /** `android` or `ios`: the item of an opening. */
    private val platform: String = "android",
    clock: () -> Long = { 0L },
) : UsageRecorder {
    private val opening = OpeningClock(clock)
    private val _wording = MutableStateFlow(0)

    /** The wording of the question that was answered; 0 for an answer from before wordings were kept (or none). */
    val wording: StateFlow<Int> = _wording.asStateFlow()
    private val _due = MutableStateFlow(false)

    /** Everybody who answered an older wording, or none, is asked once more, calmly, on the home screen. False once answered, and until the file is read. */
    val questionDue: StateFlow<Boolean> = _due.asStateFlow()
    private var dismissed = false
    /** How often the question was closed without an answer; at the second time it is not asked again. */
    private var closed = 0
    private var openingPending = false
    private val lock = Mutex()
    private val counts = LinkedHashMap<Pair<UsageEvent, String>, Int>()
    private val _consent = MutableStateFlow(UsageConsent.NOT_ASKED)
    val consent: StateFlow<UsageConsent> = _consent.asStateFlow()
    private val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()

    init {
        scope.launch {
            lock.withLock {
                runCatching { read(store.load()) }
                _due.value = enabled && _wording.value < WORDING && closed < MAX_ASKS && !dismissed
                loaded.complete(Unit)
            }
            countPendingOpening()
            flush()
        }
    }

    /** The answer of the rower: in the first start of a new installation, or the switch in the settings. Anything but yes deletes the waiting counts at once. */
    fun setConsent(value: UsageConsent) {
        _consent.value = value
        _wording.value = WORDING
        _due.value = false
        scope.launch {
            loaded.await()
            lock.withLock {
                if (value != UsageConsent.YES) counts.clear()
                write()
            }
            // the opening that is going on counts once, now that it may
            if (value == UsageConsent.YES) { countPendingOpening(); flush() }
        }
    }

    /**
     * The question was closed without an answer: nothing changes, and it comes back at the next cold start, at most [MAX_ASKS] times in all. Left unanswered, openings
     * are not counted, the old answer keeps covering workouts and games, and the switch in the settings can still turn it on.
     */
    fun dismissQuestion() {
        dismissed = true
        _due.value = false
        scope.launch {
            loaded.await()
            lock.withLock {
                if (_wording.value >= WORDING) return@withLock
                closed++
                write()
            }
        }
    }

    /** The app comes to the foreground (a screen is visible). */
    fun foreground() {
        if (opening.foreground()) noteOpening()
    }

    fun background() = opening.background()

    /** A workout or game screen runs (or has ended): a workout that goes on while the app is away keeps being the same opening. */
    fun workoutActive(active: Boolean) = opening.workoutActive(active)

    private fun noteOpening() {
        if (!enabled) return
        openingPending = true
        scope.launch { loaded.await(); countPendingOpening() }
    }

    /** The current opening, once, when the consent covers openings: a yes to the current wording. */
    private suspend fun countPendingOpening() {
        val counted = lock.withLock {
            if (!openingPending || !covers(UsageEvent.APP_OPENED)) return@withLock false
            openingPending = false
            add(UsageEvent.APP_OPENED, platform)
            write()
            true
        }
        if (counted) flush()
    }

    private fun covers(event: UsageEvent) = _consent.value == UsageConsent.YES && (!newInWording(event) || _wording.value >= WORDING)

    /** The events that an answer to an older wording does not cover. */
    private fun newInWording(event: UsageEvent) = event == UsageEvent.APP_OPENED || event == UsageEvent.SESSION_STARTED

    private fun add(event: UsageEvent, item: String) {
        val key = event to item.take(80)
        counts[key] = minOf((counts[key] ?: 0) + 1, UsageReport.MAX_COUNT)
    }

    override fun record(event: UsageEvent, item: String) {
        if (!enabled || !covers(event)) return
        scope.launch {
            loaded.await()
            lock.withLock {
                if (!covers(event)) return@withLock
                add(event, item)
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
        // nothing to keep: no answer, and the question never closed
        if (value == UsageConsent.NOT_ASKED && closed == 0) { runCatching { store.save(null) }; return }
        val text = buildJsonObject {
            if (value.wire != null) put("consent", value.wire)
            put("wording", _wording.value)
            if (closed > 0) put("closed", closed)
            put("counts", buildJsonArray { for ((k, n) in counts) add(buildJsonObject { put("event", k.first.wire); put("item", k.second); put("count", n) }) })
        }.toString()
        runCatching { store.save(text) }
    }

    private fun read(text: String?) {
        if (text == null) return
        val root = Json.parseToJsonElement(text).jsonObject
        _consent.value = UsageConsent.entries.firstOrNull { it.wire != null && it.wire == root["consent"]?.jsonPrimitive?.contentOrNull } ?: UsageConsent.NOT_ASKED
        _wording.value = root["wording"]?.jsonPrimitive?.intOrNull ?: 0
        closed = root["closed"]?.jsonPrimitive?.intOrNull ?: 0
        if (_consent.value != UsageConsent.YES) return
        for (e in (root["counts"] as? JsonArray).orEmpty()) {
            val o = e as? JsonObject ?: continue
            val event = UsageEvent.entries.firstOrNull { it.wire == o["event"]?.jsonPrimitive?.contentOrNull } ?: continue
            val item = o["item"]?.jsonPrimitive?.contentOrNull ?: continue
            val n = o["count"]?.jsonPrimitive?.intOrNull ?: continue
            if (newInWording(event) && _wording.value < WORDING) continue
            counts[event to item] = n.coerceIn(1, UsageReport.MAX_COUNT)
        }
    }

    companion object {
        /** The wording of the question that this version asks (2: workouts and games, openings, and alone or in a group). */
        const val WORDING = 2

        /** The renewed question is shown at most this many times when it is closed without an answer. */
        const val MAX_ASKS = 2
    }
}
