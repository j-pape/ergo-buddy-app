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
    open val minutes: Int get() = ((plan.totalMs + 30_000) / 60_000).toInt().coerceAtLeast(1)

    /**
     * A game that is shown while it goes on: every player sends one figure ([GroupLive]). [lengthMs] when its length is fixed, else it is over when
     * everybody is; [usualMinutes] is what the pairing screen says for such a game.
     */
    sealed class Live(type: String, identity: String, private val lengthMs: Long?, private val usualMinutes: Int) : Game(type, identity) {
        override fun blocks() = listOf(GroupBlock(BlockKind.INTERVAL, lengthMs ?: GroupWorkout.MAX_TOTAL_MS, hasTarget = false))

        override val minutes: Int get() = usualMinutes

        /** What this game may say of a player: nothing beyond the approved sentence about what the others see. */
        open fun allowed(value: Int, score: Int): Pair<Int, Int> = value.coerceIn(0, GroupConfig.MAX_VALUE) to score.coerceIn(0, GroupConfig.MAX_POINTS)
    }

    /** Touwtrekken: the effort in percent of the own FTP, and its average. */
    data object Tug : Live("tug", "tug:1", null, 3) {
        override fun allowed(value: Int, score: Int) = value.coerceIn(0, MAX_PERCENT) to score.coerceIn(0, MAX_PERCENT)
    }

    /** Schatduiken: how deep the submarine sails (0 to 100) and the points. */
    data class Dive(val route: DiveRoute) : Live("dive", "dive:1:${route.id}", route.lengthMs, (route.lengthMs / 60_000).toInt()) {
        override fun allowed(value: Int, score: Int) = value.coerceIn(0, 100) to score.coerceIn(0, GroupConfig.MAX_POINTS)
    }

    /** Bergop: the height in metres, and nothing else. */
    data object Climb : Live("climb", "climb:1", 600_000, 10) {
        override fun allowed(value: Int, score: Int) = value.coerceIn(0, GroupConfig.MAX_VALUE) to 0
    }

    /** Commando: the number of the order reached or fallen on, and nothing else. */
    data object Command : Live("command", "command:2", null, 8) {
        // the order reached, and the number of orders done right (it decides between those who made it to the end)
        override fun allowed(value: Int, score: Int) = value.coerceIn(0, 999) to score.coerceIn(0, 999)
    }

    /** Afvalrace: the effort of the last minute, in percent of the own FTP or in watts as the starter chose. */
    data class Knockout(val measure: KnockoutMeasure) : Live("knockout", "knockout:1:${measure.id}", null, 10) {
        override fun allowed(value: Int, score: Int) = value.coerceIn(0, MAX_EFFORT) to 0
    }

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
        private const val MAX_PERCENT = 999
        private const val MAX_EFFORT = 2_000

        /** The game of a group document; null for a type, course, level, route or measure this app does not know: say so and do not take part. */
        fun of(type: String, course: String? = null, level: String? = null, route: String? = null, measure: String? = null): Game? = when (type) {
            "tug" -> Tug
            "dive" -> route?.let(DiveRoute::of)?.let(::Dive)
            "climb" -> Climb
            "command" -> Command
            "knockout" -> measure?.let(KnockoutMeasure::of)?.let(::Knockout)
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

    /** Everything of the own that others may have missed, after a lost connection: with the numbers it was sent with. */
    fun again(): List<GroupMessage>

    /** What goes out at once when the own player stops; [seq] for what was not sent yet. */
    fun leaving(seq: () -> Long): List<GroupMessage> = again()

    /** The game is played once more: forget what was scored. */
    fun reset()

    fun forget(member: MemberId)
}

/** The two waters of Schatduiken. */
enum class DiveRoute(val id: String, val lengthMs: Long) {
    REEF("reef", 240_000),
    CAVE("cave", 360_000);

    companion object {
        fun of(id: String): DiveRoute? = entries.firstOrNull { it.id == id }
    }
}

/** What an Afvalrace counts, as the starter chose. */
enum class KnockoutMeasure(val id: String) {
    FTP("ftp"),
    WATT("watt");

    companion object {
        fun of(id: String): KnockoutMeasure? = entries.firstOrNull { it.id == id }
    }
}
