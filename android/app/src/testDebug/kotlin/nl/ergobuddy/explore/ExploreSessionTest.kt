package nl.ergobuddy.explore

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The exploration of an unknown device against a simulated one: what it asks of the link, what it logs, and how it ends when things go wrong. */
class ExploreSessionTest {
    private val lines = ArrayList<String>()
    private val formats = object : ExploreLogLines {
        override fun note(now: Long, text: String) = "note:$text"
        override fun characteristic(service: String, uuid: String, properties: List<String>) = "char:$uuid:${properties.joinToString("+")}"
        override fun read(now: Long, uuid: String, bytes: ByteArray?) = "read:$uuid:${bytes?.size ?: "error"}"
        override fun notification(now: Long, uuid: String, bytes: ByteArray) = "notify:$uuid:${bytes.size}"
    }

    private val service = "00001826-0000-1000-8000-00805f9b34fb"
    private val rowerData = ExploreChar(service, "00002ad1-0000-1000-8000-00805f9b34fb", ExploreChar.NOTIFY)
    private val feature = ExploreChar(service, "00002acc-0000-1000-8000-00805f9b34fb", ExploreChar.READ)
    private val control = ExploreChar(service, "00002ad9-0000-1000-8000-00805f9b34fb", 8 or ExploreChar.INDICATE) // writable and indicating: only subscribed
    private val name = ExploreChar("00001800-0000-1000-8000-00805f9b34fb", "00002a00-0000-1000-8000-00805f9b34fb", ExploreChar.READ or 8)
    private val all = listOf(name, feature, rowerData, control)

    private fun session(listenMs: Long = 60_000, stepTimeoutMs: Long = 8_000) = ExploreSession({ lines += it }, formats, listenMs, stepTimeoutMs)

    /** Runs a simulated device through the session; returns every action it asked for, in order. */
    private fun runToTheEnd(s: ExploreSession): List<ExploreAction> {
        val asked = ArrayList<ExploreAction>()
        var t = 0L
        fun go(actions: List<ExploreAction>) {
            for (a in actions) {
                asked += a
                when (a) {
                    ExploreAction.Connect -> go(s.onConnected(t))
                    ExploreAction.Discover -> go(s.onServices(t, all))
                    is ExploreAction.Read -> go(s.onRead(t, a.char, byteArrayOf(1, 2, 3)))
                    is ExploreAction.Subscribe -> go(s.onSubscribed(t, a.char, true))
                    ExploreAction.Disconnect -> Unit
                }
            }
        }
        go(s.start(t))
        while (s.phase != ExplorePhase.DONE && s.phase != ExplorePhase.FAILED && t < 200_000) {
            t += 1_000
            if (s.phase == ExplorePhase.LISTENING) { s.onNotification(t, rowerData, ByteArray(14)); s.onNotification(t, control, byteArrayOf(1)) }
            go(s.tick(t))
        }
        return asked
    }

    @Test fun itOnlyReadsWhatCanBeReadAndOnlySubscribesToWhatNotifiesAndNeverWrites() {
        val asked = runToTheEnd(session())
        val reads = asked.filterIsInstance<ExploreAction.Read>().map { it.char.uuid }
        val subs = asked.filterIsInstance<ExploreAction.Subscribe>().map { it.char.uuid }
        assertEquals(listOf(name.uuid, feature.uuid), reads)
        assertEquals(listOf(rowerData.uuid, control.uuid), subs)
        // by construction the only actions are these; there is no write among them
        assertTrue(asked.all { it is ExploreAction.Connect || it is ExploreAction.Discover || it is ExploreAction.Read || it is ExploreAction.Subscribe || it is ExploreAction.Disconnect })
        assertEquals(ExploreAction.Disconnect, asked.last())
    }

    @Test fun itLogsTheCharacteristicsTheValuesAndSixtySecondsOfNotifications() {
        val s = session()
        runToTheEnd(s)
        assertEquals(ExplorePhase.DONE, s.phase)
        assertEquals(4, lines.count { it.startsWith("char:") })
        assertTrue("char:${control.uuid}:write+indicate" in lines)
        assertEquals(2, lines.count { it.startsWith("read:") })
        assertEquals(s.notifications, lines.count { it.startsWith("notify:") })
        assertTrue(s.notifications in 110..122, "60 s of two notifications a second: ${s.notifications}")
        assertTrue(lines.last().startsWith("note:done"))
    }

    @Test fun theScreenCountsDownWhileListening() {
        val s = session()
        var t = 0L
        s.start(t)
        s.onConnected(t)
        var actions = s.onServices(t, all)
        while (actions.isNotEmpty()) {
            val a = actions.single()
            actions = when (a) {
                is ExploreAction.Read -> s.onRead(t, a.char, byteArrayOf(0))
                is ExploreAction.Subscribe -> s.onSubscribed(t, a.char, true)
                else -> emptyList()
            }
        }
        assertEquals(ExplorePhase.LISTENING, s.phase)
        assertEquals(60, s.secondsLeft(t))
        assertEquals(30, s.secondsLeft(t + 30_000))
        assertEquals(1, s.secondsLeft(t + 59_001))
    }

    @Test fun aConnectionThatNeverComesEndsInFailureWithADisconnect() {
        val s = session()
        s.start(0)
        assertEquals(emptyList<ExploreAction>(), s.tick(19_000))
        assertEquals(listOf<ExploreAction>(ExploreAction.Disconnect), s.tick(20_000))
        assertEquals(ExplorePhase.FAILED, s.phase)
        assertTrue(s.failure != null)
    }

    @Test fun aStepThatDoesNotAnswerIsSkippedAndTheRestGoesOn() {
        val s = session()
        s.start(0)
        s.onConnected(0)
        val first = s.onServices(0, all).single() as ExploreAction.Read
        assertEquals(name.uuid, first.char.uuid)
        // no answer to the first read: after the step time it is skipped and the next one is asked
        val second = s.tick(8_000).single() as ExploreAction.Read
        assertEquals(feature.uuid, second.char.uuid)
        assertTrue(lines.any { it.startsWith("note:timeout on read") })
        assertEquals(ExplorePhase.READING, s.phase)
    }

    @Test fun aLinkThatIsLostWhileListeningKeepsWhatWasHeardAndEndsAsDone() {
        val s = session()
        var t = 0L
        s.start(t); s.onConnected(t)
        var a = s.onServices(t, listOf(rowerData))
        while (a.isNotEmpty()) a = if (a.single() is ExploreAction.Subscribe) s.onSubscribed(t, (a.single() as ExploreAction.Subscribe).char, true) else emptyList()
        t = 10_000
        s.onNotification(t, rowerData, ByteArray(14))
        s.onDisconnected(t, 8)
        assertEquals(ExplorePhase.DONE, s.phase)
        assertEquals(1, s.notifications)
        // the link was lost before anything was subscribed: failed
        val early = session()
        early.start(0); early.onConnected(0)
        early.onDisconnected(1_000, 133)
        assertEquals(ExplorePhase.FAILED, early.phase)
    }

    @Test fun cancellingEndsSafelyWithADisconnect() {
        val s = session()
        s.start(0)
        assertEquals(listOf<ExploreAction>(ExploreAction.Disconnect), s.cancel(500))
        assertEquals(ExplorePhase.FAILED, s.phase)
        assertEquals(emptyList<ExploreAction>(), s.cancel(600))
        assertFalse(s.failure == null)
    }
}
