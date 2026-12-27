package nl.ergobuddy.explore

/** Debug builds only. A characteristic of an unknown device: [properties] as the Android bits (read 2, write without response 4, write 8, notify 16, indicate 32). */
class ExploreChar(val service: String, val uuid: String, val properties: Int) {
    val readable get() = properties and READ != 0
    val notifies get() = properties and (NOTIFY or INDICATE) != 0
    fun propertyNames(): List<String> = buildList {
        if (properties and READ != 0) add("read")
        if (properties and 4 != 0) add("write-no-response")
        if (properties and 8 != 0) add("write")
        if (properties and NOTIFY != 0) add("notify")
        if (properties and INDICATE != 0) add("indicate")
    }

    companion object {
        const val READ = 2
        const val NOTIFY = 16
        const val INDICATE = 32
    }
}

/** What the session asks the Bluetooth link to do. These are all it can ever ask: nothing is written to the device except the subscription of a characteristic. */
sealed interface ExploreAction {
    data object Connect : ExploreAction
    data object Discover : ExploreAction
    class Read(val char: ExploreChar) : ExploreAction
    class Subscribe(val char: ExploreChar) : ExploreAction
    data object Disconnect : ExploreAction
}

enum class ExplorePhase { CONNECTING, DISCOVERING, READING, SUBSCRIBING, LISTENING, DONE, FAILED }

/**
 * Debug builds only. The exploration of a device the app does not know, as a state machine without any Bluetooth in it (so that it can be tested with a simulated
 * device): connect, discover the services, log every characteristic with its properties, read what can be read, subscribe to every characteristic that notifies
 * or indicates, listen for [listenMs] and disconnect. One step at a time; a step that does not answer within [stepTimeoutMs] is skipped (it is logged), the
 * connection and the discovery get [connectTimeoutMs]; if those fail the session has failed and ends safely with a disconnect. It never asks for a write: the only
 * thing that changes on the device is the subscriptions.
 *
 * Everything goes to [log] as a line of the raw log format; the caller writes them.
 */
class ExploreSession(
    private val log: (String) -> Unit,
    private val formats: ExploreLogLines,
    private val listenMs: Long = 60_000L,
    private val stepTimeoutMs: Long = 8_000L,
    private val connectTimeoutMs: Long = 20_000L,
) {
    var phase = ExplorePhase.CONNECTING; private set

    /** Why it failed, for the screen. */
    var failure: String? = null; private set

    /** The characteristics found, and how many subscriptions worked. */
    var characteristics: List<ExploreChar> = emptyList(); private set
    var subscribed = 0; private set
    var notifications = 0; private set

    private var deadline = 0L
    private var listenEnds = 0L
    private val toRead = ArrayDeque<ExploreChar>()
    private val toSubscribe = ArrayDeque<ExploreChar>()
    private var waiting: ExploreAction? = null

    /** Seconds still to listen; 0 outside the listening. */
    fun secondsLeft(now: Long): Int = if (phase == ExplorePhase.LISTENING) ((listenEnds - now + 999) / 1000).toInt().coerceAtLeast(0) else 0

    fun start(now: Long): List<ExploreAction> {
        deadline = now + connectTimeoutMs
        waiting = ExploreAction.Connect
        return listOf(ExploreAction.Connect)
    }

    fun onConnected(now: Long): List<ExploreAction> {
        if (phase != ExplorePhase.CONNECTING) return emptyList()
        phase = ExplorePhase.DISCOVERING
        deadline = now + connectTimeoutMs
        waiting = ExploreAction.Discover
        log(formats.note(now, "connected"))
        return listOf(ExploreAction.Discover)
    }

    fun onServices(now: Long, found: List<ExploreChar>?): List<ExploreAction> {
        if (phase != ExplorePhase.DISCOVERING) return emptyList()
        if (found == null) return fail(now, "no services")
        characteristics = found
        for (c in found) log(formats.characteristic(c.service, c.uuid, c.propertyNames()))
        found.filter { it.readable }.forEach { toRead += it }
        found.filter { it.notifies }.forEach { toSubscribe += it }
        phase = ExplorePhase.READING
        return next(now)
    }

    fun onRead(now: Long, c: ExploreChar, bytes: ByteArray?): List<ExploreAction> {
        if (phase != ExplorePhase.READING || (waiting as? ExploreAction.Read)?.char !== c) return emptyList()
        log(formats.read(now, c.uuid, bytes))
        return next(now)
    }

    fun onSubscribed(now: Long, c: ExploreChar, ok: Boolean): List<ExploreAction> {
        if (phase != ExplorePhase.SUBSCRIBING || (waiting as? ExploreAction.Subscribe)?.char !== c) return emptyList()
        if (ok) subscribed++ else log(formats.note(now, "subscribe failed ${c.uuid}"))
        return next(now)
    }

    fun onNotification(now: Long, c: ExploreChar, bytes: ByteArray) {
        if (phase != ExplorePhase.LISTENING && phase != ExplorePhase.SUBSCRIBING) return
        notifications++
        log(formats.notification(now, c.uuid, bytes))
    }

    /** The link went away. Before the listening it is a failure; during it the exploration ends with what there is. */
    fun onDisconnected(now: Long, status: Int): List<ExploreAction> {
        if (phase == ExplorePhase.DONE || phase == ExplorePhase.FAILED) return emptyList()
        log(formats.note(now, "disconnected status=$status in $phase"))
        if (phase == ExplorePhase.LISTENING || (phase == ExplorePhase.SUBSCRIBING && subscribed > 0)) { phase = ExplorePhase.DONE; return emptyList() }
        phase = ExplorePhase.FAILED
        failure = "disconnected"
        return emptyList()
    }

    /** Time passes; the screen and the Bluetooth link call this a few times a second. */
    fun tick(now: Long): List<ExploreAction> {
        when (phase) {
            ExplorePhase.CONNECTING, ExplorePhase.DISCOVERING -> if (now >= deadline) return fail(now, "no answer in ${phase.name.lowercase()}")
            ExplorePhase.READING, ExplorePhase.SUBSCRIBING -> if (now >= deadline) {
                log(formats.note(now, "timeout on ${describe(waiting)}, skipped"))
                return next(now)
            }
            ExplorePhase.LISTENING -> if (now >= listenEnds) {
                phase = ExplorePhase.DONE
                log(formats.note(now, "done: $notifications notifications from $subscribed subscriptions"))
                return listOf(ExploreAction.Disconnect)
            }
            else -> Unit
        }
        return emptyList()
    }

    /** The rower stops it before the end. */
    fun cancel(now: Long): List<ExploreAction> {
        if (phase == ExplorePhase.DONE || phase == ExplorePhase.FAILED) return emptyList()
        log(formats.note(now, "cancelled in $phase"))
        phase = if (notifications > 0 || subscribed > 0) ExplorePhase.DONE else ExplorePhase.FAILED
        if (phase == ExplorePhase.FAILED) failure = "cancelled"
        return listOf(ExploreAction.Disconnect)
    }

    private fun next(now: Long): List<ExploreAction> {
        if (toRead.isNotEmpty()) {
            val c = toRead.removeFirst()
            val a = ExploreAction.Read(c)
            waiting = a; deadline = now + stepTimeoutMs; phase = ExplorePhase.READING
            return listOf(a)
        }
        if (toSubscribe.isNotEmpty()) {
            val c = toSubscribe.removeFirst()
            val a = ExploreAction.Subscribe(c)
            waiting = a; deadline = now + stepTimeoutMs; phase = ExplorePhase.SUBSCRIBING
            return listOf(a)
        }
        waiting = null
        phase = ExplorePhase.LISTENING
        listenEnds = now + listenMs
        log(formats.note(now, "listening for ${listenMs / 1000} s to $subscribed characteristics"))
        return emptyList()
    }

    private fun fail(now: Long, why: String): List<ExploreAction> {
        phase = ExplorePhase.FAILED
        failure = why
        log(formats.note(now, "failed: $why"))
        return listOf(ExploreAction.Disconnect)
    }

    private fun describe(a: ExploreAction?) = when (a) {
        is ExploreAction.Read -> "read ${a.char.uuid}"
        is ExploreAction.Subscribe -> "subscribe ${a.char.uuid}"
        else -> a?.toString() ?: "nothing"
    }
}

/** The lines the session writes, so that it does not depend on how the log is made (the real ones come from `RawLogFormat`). */
interface ExploreLogLines {
    fun note(now: Long, text: String): String
    fun characteristic(service: String, uuid: String, properties: List<String>): String
    fun read(now: Long, uuid: String, bytes: ByteArray?): String
    fun notification(now: Long, uuid: String, bytes: ByteArray): String
}
