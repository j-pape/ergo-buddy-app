package nl.ergobuddy.core.group

import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.workout.BlockKind

/**
 * What a group plays instead of a workout, as its document says it (contracts/group). A game is run as a group like a workout: the same lobby, start,
 * countdown and shared clock; [plan] is its schedule.
 */
sealed class Game(val type: String, private val identity: String) {
    /** The schedule a [GroupSession] follows. Nothing in it is scored against a target; its fingerprint tells the games apart. */
    val plan: GroupWorkout by lazy { GroupWorkout(blocks(), game = identity) }

    protected abstract fun blocks(): List<GroupBlock>

    /** How long the game takes, in whole minutes (rounded, at least 1), from its own schedule: for the pairing screen and anywhere a length is told. */
    val minutes: Int get() = ((plan.totalMs + 30_000) / 60_000).toInt().coerceAtLeast(1)

    data class Race(val course: RaceCourse) : Game("race", "race:${course.id}") {
        // one block without an end of its own: a race is over when everybody is, or when the starter ends it
        override fun blocks() = listOf(GroupBlock(BlockKind.INTERVAL, GroupWorkout.MAX_TOTAL_MS, hasTarget = false))
    }

    /** A game of [rounds] rounds with a rest between them; [live] = points are also shown while a round goes on. */
    sealed class InRounds(type: String, identity: String, val rounds: Int, val roundMs: Long, val restMs: Long, val live: Boolean) : Game(type, identity) {
        override fun blocks() = (0 until rounds).flatMap {
            listOf(GroupBlock(BlockKind.INTERVAL, roundMs, hasTarget = false), GroupBlock(BlockKind.REST, restMs, hasTarget = false))
        }.dropLast(1)

        /** From the start of one round to the start of the next. */
        val periodMs: Long get() = roundMs + restMs
    }

    /**
     * Slingshot: [rounds] rounds of [roundMs] with [restMs] of rest, every stroke of the round counts. The one place of the rules (the owner may tune them);
     * the identity is part of the fingerprint of a group, so that a build with other rules cannot follow a start of this one.
     */
    data object Slingshot : InRounds("slingshot", "slingshot:2", rounds = 5, roundMs = 30_000, restMs = 20_000, live = false) {
        /** The summed watts of a round, or of all rounds together, divided by this in whole metres. */
        const val pointsDivisor = 10

        /** The version of these rules, kept with a stored game: version 1 was 10 rounds of 30 s (the first test builds). */
        const val rulesVersion = 2

        /** A shot: the summed watts of a round, or of all rounds together, divided by [pointsDivisor] in whole metres. */
        fun metres(points: Int): Int = points / pointsDivisor
    }

    /** The rest is longer than in Slingshot: the split and then the stroke rate are drawn in it. */
    data class Bingo(val level: BingoLevel) : InRounds("bingo", "bingo:2:${level.id}", BingoDraw.ROUNDS, roundMs = 120_000, restMs = BINGO_REST_MS, live = true)

    companion object {
        private const val BINGO_REST_MS = 30_000L

        /** The game of a group document; null for a type, course or level this app does not know: say so and do not take part. */
        fun of(type: String, course: String? = null, level: String? = null): Game? = when (type) {
            "race" -> course?.let(RaceCourse::byId)?.let(::Race)
            "slingshot" -> Slingshot
            "bingo" -> level?.let(BingoLevel::of)?.let(::Bingo)
            else -> null
        }
    }
}

/**
 * The part of a game on top of a [GroupSession]: what goes out of the own rowing and what is kept of the others. The session calls it; the app only
 * talks to the game.
 */
internal interface GameLayer {
    /** A message of another member; true when it was news (a sign of life). */
    fun take(from: MemberId, message: GroupMessage): Boolean

    /** What has to go out now; [seq] gives the next sequence number. */
    fun due(nowMs: Long, seq: () -> Long): List<GroupMessage>

    /** Everything of the own that others may have missed, after a lost connection. */
    fun again(seq: () -> Long): List<GroupMessage>

    fun forget(member: MemberId)
}
