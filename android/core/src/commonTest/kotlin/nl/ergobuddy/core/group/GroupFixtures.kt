package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.BlockKind

internal fun id(value: String) = MemberId(value)

internal fun block(kind: BlockKind, seconds: Int, hasTarget: Boolean = kind == BlockKind.INTERVAL) = GroupBlock(kind, seconds * 1000L, hasTarget)

/** Warm-up 60 s, work 240 s, rest 120 s, work 240 s, rest 10 s, short work 30 s. */
internal val testWorkout = GroupWorkout(
    listOf(
        block(BlockKind.WARMUP, 60, true),
        block(BlockKind.INTERVAL, 240),
        block(BlockKind.REST, 120),
        block(BlockKind.INTERVAL, 240),
        block(BlockKind.REST, 10),
        block(BlockKind.INTERVAL, 30),
    ),
)

internal const val START = 100_000L

internal fun score(block: Int, inTarget: Long, usable: Long = 240_000, elapsed: Long = usable, seq: Long = 1, final: Boolean = true) =
    GroupMessage.Score(seq, block, elapsed, usable, inTarget, final)

internal fun data(vararg people: Pair<String, List<GroupMessage.Score>>, joined: Map<String, Long> = emptyMap(), left: Map<String, Long> = emptyMap()) =
    RankingData(
        testWorkout,
        START,
        START + testWorkout.totalMs,
        people.map { Participant(id(it.first), joined[it.first] ?: 0, left[it.first]) },
        people.flatMap { (name, scores) -> scores.map { (id(name) to it.blockIndex) to it } }.toMap(),
    )

/** A group in one room without delays: everything a session sends reaches all others at once. */
internal class Room(vararg names: String, val workout: GroupWorkout = testWorkout) {
    val sessions = names.associate { id(it) to GroupSession(id(it), id(names.first()), it, workout) }
    var now = 1_000L

    fun session(name: String) = sessions.getValue(id(name))

    fun deliver(from: String, messages: List<GroupMessage>) {
        for ((to, session) in sessions) {
            if (to == id(from)) continue
            // through the bytes, so that the tests also cover the codec
            for (m in messages) deliver(session.self.value, session.receive(id(from), GroupCodec.decode(GroupCodec.encode(m))!!, now))
        }
    }

    fun joinAll() = sessions.keys.forEach {
        deliver(it.value, sessions.getValue(it).join(now))
        now += 10
    }

    /** Runs to [until] in steps of 500 ms; [status] says how each one is rowing. */
    fun run(until: Long, status: (String, Long) -> RowingStatus = { _, _ -> RowingStatus.IN_TARGET }, each: (Long) -> Unit = {}) {
        while (now < until) {
            now = minOf(until, now + 500)
            for ((name, session) in sessions) {
                session.observe(now, status(name.value, now))
                deliver(name.value, session.tick(now))
            }
            each(now)
        }
    }
}
