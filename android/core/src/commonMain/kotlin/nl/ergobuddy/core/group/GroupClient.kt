package nl.ergobuddy.core.group

/**
 * Ties the clock, the session and the countdown of one phone together, so that the app only has to pass bytes, call [tick] often (about ten times per
 * second) and report the rowing. All times in are the own **monotonic** clock (never the wall clock).
 *
 * @param audioDelayMs time between asking the audio system to play and hearing it on this phone
 */
class GroupClient(
    val session: GroupSession,
    private val transport: GroupTransport,
    var audioDelayMs: Long = 0,
) {
    private val sync = ClockSync()
    val clock = SharedClock()
    private val planner = ResyncPlanner()
    private val countdown = CountdownPlanner(session.workout)
    private var pingId = 0L
    private var burstEndedAt: Long? = null

    val clockOk: Boolean get() = sync.isOk && clock.isSet
    val estimate: ClockEstimate? get() = sync.estimate

    fun sharedAt(localMs: Long): Long = clock.sharedAt(localMs)

    fun send(messages: List<GroupMessage>) = messages.forEach { transport.send(GroupCodec.encode(it)) }

    /** Bytes from [from], as the transport reports them, received at [localMs]. */
    fun receive(from: MemberId, bytes: ByteArray, localMs: Long) {
        val message = GroupCodec.decode(bytes) ?: return
        if (message is GroupMessage.Pong) {
            // the relay answers a ping "as the sender"; nobody else can set the clock
            if (from == session.self && message.id <= pingId) sync.add(PingSample(message.t0, message.t1, message.t2, localMs))
            return
        }
        send(session.receive(from, message, clock.sharedAt(localMs)))
    }

    /** Returns the countdown cues that have to be handed to the audio system now. */
    fun tick(localMs: Long): List<PlannedCue> {
        val start = session.startAtMs
        val toNext = start?.let { msToNextBoundary(it, clock.sharedAt(localMs)) }
        if (planner.pingDue(localMs, toNext)) {
            transport.send(GroupCodec.encode(GroupMessage.Ping(++pingId, localMs)))
            if (planner.burstDone) burstEndedAt = localMs
        }
        // the last answers of a burst need a moment to come in
        burstEndedAt?.let {
            if (localMs - it >= BURST_SETTLE_MS) {
                sync.endBurst()
                burstEndedAt = null
            }
        }
        clock.update(localMs, sync.estimate, frozen = start != null && frozenAt(start, clock.sharedAt(localMs)))
        if (!clock.isSet) return emptyList()
        send(session.tick(clock.sharedAt(localMs)))
        val at = session.startAtMs ?: return emptyList()
        return countdown.due(localMs, clock, at, audioDelayMs, session.endAtMs)
    }

    private fun msToNextBoundary(startAtMs: Long, nowMs: Long): Long? =
        session.workout.boundaries.map { startAtMs + it - nowMs }.firstOrNull { it > 0 }

    private fun frozenAt(startAtMs: Long, nowMs: Long): Boolean = session.workout.boundaries.any {
        val boundary = startAtMs + it
        nowMs >= boundary - GroupConfig.FREEZE_BEFORE_MS && nowMs <= boundary + GroupConfig.FREEZE_AFTER_MS
    }

    private companion object {
        const val BURST_SETTLE_MS = 1_500L
    }
}
