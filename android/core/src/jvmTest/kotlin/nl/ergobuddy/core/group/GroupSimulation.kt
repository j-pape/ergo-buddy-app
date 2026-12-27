package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind
import java.util.PriorityQueue
import kotlin.math.ln
import kotlin.random.Random

/**
 * Up to 20 virtual phones and a relay in virtual time. Every phone has its own monotonic clock (boot offset and drift), its own network (delay per
 * direction, jitter, spikes, loss, so also reordering), an audio delay, and can lose its connection. The relay's clock is the reference.
 */
class GroupSimulation(
    private val workout: GroupWorkout,
    private val network: Network,
    seed: Int,
    phoneCount: Int = 20,
    plans: Map<Int, Plan> = emptyMap(),
    /** false = the app does not know the audio delay of the phone and subtracts nothing. */
    private val audioDelayKnown: Boolean = true,
    /** For a game: makes what one phone rows; the result is called every tick of a phone that takes part, with its shared time. */
    private val player: ((index: Int, session: GroupSession) -> (nowMs: Long) -> Unit)? = null,
    /** How long after the start the simulation runs. */
    private val lengthMs: Long = workout.totalMs,
    /**
     * What a lost message of a phone means. The app's connection is a WebSocket, which loses nothing while it is open: what a phone sends only gets
     * lost when the connection breaks, and then the phone connects again. false = it vanishes without a trace.
     */
    private val lossBreaksConnection: Boolean = false,
) {
    /** One-way delays in ms: the base per phone and direction is drawn from [up] / [down], the jitter is exponential on top. */
    data class Network(
        val up: IntRange,
        val down: IntRange,
        val jitterMeanMs: Double,
        val loss: Double,
        val spikeChance: Double = 0.0,
        val spikeMs: IntRange = 200..800,
    ) {
        companion object {
            val LOCAL = Network(up = 3..8, down = 3..8, jitterMeanMs = 3.0, loss = 0.001)
            val MOBILE = Network(up = 30..80, down = 20..50, jitterMeanMs = 25.0, loss = 0.01, spikeChance = 0.01)
            /** Congested uplinks: much slower one way than the other, which no clock method can see. */
            val BAD_MOBILE = Network(up = 40..350, down = 20..60, jitterMeanMs = 60.0, loss = 0.03, spikeChance = 0.03)
        }
    }

    /** What happens to one phone. Times are ms after the scheduled start. */
    data class Plan(
        val joinsAt: Long? = null,
        val leavesAt: Long? = null,
        val removedAt: Long? = null,
        /** No connection in these periods; a range ending at [Long.MAX_VALUE] never returns. */
        val offline: List<LongRange> = emptyList(),
    )

    class Report(
        /** Per block change (start and end included): the largest difference between two phones, in ms. */
        val boundarySpread: List<Double>,
        /** Per spoken number: the largest difference between two phones, in ms. */
        val cueSpread: List<Double>,
        /** Per phone and block change: distance to the reference moment in ms. */
        val boundaryError: List<Double>,
        val shortestNoticeMs: Long,
        val cuesPerPhone: Map<Int, Int>,
        val sessions: Map<Int, GroupSession>,
        val endMs: Long,
        val jumps: Int,
    )

    private inner class Phone(val index: Int, val random: Random, val plan: Plan) {
        val id = MemberId("p$index")
        val boot = random.nextLong(1_000, 100_000_000)
        val drift = (random.nextDouble() * 2 - 1) * 50e-6
        val up = network.up.random(random)
        val down = network.down.random(random)
        val audioDelay = random.nextLong(40, 250)
        val session = GroupSession(id, MemberId("p0"), "Rower $index", workout)
        val client: GroupClient = GroupClient(session, object : GroupTransport {
            override fun send(bytes: ByteArray) = transmit(this@Phone, up, lost = { reconnect(this@Phone) }) { relayReceives(this@Phone, bytes) }
        }, if (audioDelayKnown) audioDelay else 0)
        val rows = player?.invoke(index, session)
        var connected = false
        var reconnecting = false
        var joined = false
        var left = false
        var quality = 0.5 + random.nextDouble() * 0.5
        var status = RowingStatus.IN_TARGET
        var cues = 0
        var nextBoundary = 0
        var nextObserve = 0L

        fun local(trueMs: Long): Long = boot + trueMs + (trueMs * drift).toLong()
        fun trueOf(localMs: Long): Double = (localMs - boot) / (1 + drift)
    }

    private class Event(val at: Long, val order: Long, val run: () -> Unit)

    private val random = Random(seed)
    private val queue = PriorityQueue<Event>(compareBy<Event> { it.at }.thenBy { it.order })
    private var order = 0L
    private var now = 0L
    private val relay = GroupRelay(MemberId("p0"))
    private val phones = (0 until phoneCount).map { Phone(it, Random(random.nextInt()), plans[it] ?: Plan()) }
    private val byId = phones.associateBy { it.id }
    private var startAt: Long? = null

    private val boundaryTimes = HashMap<Int, MutableList<Double>>()
    private val cueTimes = HashMap<Pair<Int, CountWord>, MutableList<Double>>()
    private var shortestNotice = Long.MAX_VALUE

    private fun relayNow(): Long = REFERENCE_OFFSET + now

    private fun at(time: Long, run: () -> Unit) {
        queue.add(Event(time, order++, run))
    }

    private fun reconnect(phone: Phone) {
        // one at a time: what a reconnect sends can get lost as well
        if (!lossBreaksConnection || phone.reconnecting) return
        phone.reconnecting = true
        at(now + RECONNECT_MS) {
            phone.reconnecting = false
            if (phone.connected) connect(phone)
        }
    }

    private fun transmit(phone: Phone, base: Int, lost: () -> Unit = {}, deliver: () -> Unit) {
        if (!phone.connected) return
        if (random.nextDouble() < network.loss) return lost()
        var delay = base + (-network.jitterMeanMs * ln(1 - random.nextDouble())).toLong()
        if (random.nextDouble() < network.spikeChance) delay += network.spikeMs.random(random)
        at(now + delay) { if (phone.connected) deliver() }
    }

    private fun relayReceives(from: Phone, bytes: ByteArray) = forward(relay.receive(from.id, bytes, relayNow()))

    private fun forward(deliveries: List<GroupRelay.Delivery>) = deliveries.forEach { d ->
        val to = byId.getValue(d.to)
        transmit(to, to.down) { to.client.receive(d.from, d.bytes, to.local(now)) }
    }

    private fun connect(phone: Phone) {
        phone.connected = true
        forward(relay.join(phone.id) ?: return)
        if (phone.joined) phone.client.send(phone.session.reconnected(phone.client.sharedAt(phone.local(now))))
    }

    private fun tick(phone: Phone) {
        val local = phone.local(now)
        val cues = phone.client.tick(local)
        val shared = phone.client.sharedAt(local)
        val start = startAt
        if (!phone.joined && phone.client.clockOk && (phone.plan.joinsAt == null || start != null && now >= start - REFERENCE_OFFSET + phone.plan.joinsAt)) {
            phone.joined = true
            phone.client.send(phone.session.join(shared))
        }
        if (phone.joined && !phone.left && now >= phone.nextObserve) {
            phone.nextObserve = now + 1_000
            if (phone.random.nextDouble() < 0.2) {
                phone.status = if (phone.random.nextDouble() < phone.quality) RowingStatus.IN_TARGET else RowingStatus.OFF_TARGET
            }
            phone.session.observe(shared, phone.status)
        }
        if (phone.joined && !phone.left) phone.rows?.invoke(shared)
        cues.forEach { cue ->
            phone.cues++
            shortestNotice = minOf(shortestNotice, cue.playAtLocalMs - local)
            cueTimes.getOrPut(cue.boundaryIndex to cue.word) { ArrayList() }.add(phone.trueOf(cue.playAtLocalMs + phone.audioDelay))
        }
        // the moment this phone changes block: when its shared clock reaches the boundary
        val scheduled = phone.session.startAtMs
        if (scheduled != null && phone.joined && phone.plan.joinsAt == null) {
            while (phone.nextBoundary < workout.boundaries.size && shared >= scheduled + workout.boundaries[phone.nextBoundary]) {
                val moment = phone.trueOf(phone.client.clock.localAt(scheduled + workout.boundaries[phone.nextBoundary]))
                if (phone.connected || phone.plan.offline.isNotEmpty()) boundaryTimes.getOrPut(phone.nextBoundary) { ArrayList() }.add(moment)
                phone.nextBoundary++
            }
        }
        at(now + TICK_MS) { tick(phone) }
    }

    fun run(): Report {
        phones.forEach { phone ->
            at(random.nextLong(0, 1_000)) {
                connect(phone)
                tick(phone)
            }
        }
        val starter = phones.first()
        at(LOBBY_MS) {
            val shared = starter.client.sharedAt(starter.local(now))
            starter.client.send(starter.session.start(shared))
            val start = starter.session.startAtMs!!
            startAt = start
            val trueStart = start - REFERENCE_OFFSET
            phones.forEach { phone ->
                phone.plan.leavesAt?.let { at(trueStart + it) { phone.left = true; phone.client.send(phone.session.leave(phone.client.sharedAt(phone.local(now)))) } }
                phone.plan.removedAt?.let {
                    at(trueStart + it) { starter.client.send(starter.session.remove(phone.id, starter.client.sharedAt(starter.local(now)))) }
                }
                phone.plan.offline.forEach { period ->
                    at(trueStart + period.first) { phone.connected = false }
                    if (period.last != Long.MAX_VALUE) at(trueStart + period.last) { connect(phone) }
                }
            }
        }
        val end = LOBBY_MS + GroupConfig.DEFAULT_START_LEAD_MS + lengthMs + GroupConfig.RESEND_AFTER_END_MS + 10_000
        while (queue.isNotEmpty() && queue.peek().at <= end) {
            val event = queue.poll()
            now = event.at
            event.run()
        }
        now = end
        val trueStart = startAt!! - REFERENCE_OFFSET
        fun spread(values: Collection<List<Double>>) = values.map { it.max() - it.min() }
        return Report(
            boundarySpread = spread(boundaryTimes.toSortedMap().values),
            cueSpread = spread(cueTimes.values),
            boundaryError = boundaryTimes.flatMap { (i, list) -> list.map { kotlin.math.abs(it - (trueStart + workout.boundaries[i])) } },
            shortestNoticeMs = shortestNotice,
            cuesPerPhone = phones.associate { it.index to it.cues },
            sessions = phones.associate { it.index to it.session },
            endMs = REFERENCE_OFFSET + now,
            jumps = phones.sumOf { it.client.clock.jumps },
        )
    }

    companion object {
        const val REFERENCE_OFFSET = 5_000_000L
        private const val TICK_MS = 100L
        private const val RECONNECT_MS = 2_000L
        private const val LOBBY_MS = 15_000L

        /** 90 minutes: a warm-up, thirteen times 4 minutes work and 2 minutes rest, and a cool-down. */
        val NINETY_MINUTES = GroupWorkout(
            listOf(GroupBlock(BlockKind.WARMUP, 600_000, true)) +
                (1..13).flatMap { listOf(GroupBlock(BlockKind.INTERVAL, 240_000, true), GroupBlock(BlockKind.REST, 120_000, false)) } +
                GroupBlock(BlockKind.COOLDOWN, 120_000, true),
        )
    }
}
