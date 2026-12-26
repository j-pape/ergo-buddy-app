package nl.ergobuddy.core.group

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.workout.BlockKind
import kotlin.math.abs
import kotlin.math.exp

/** What the peloton shows right now. All texts are left to the screen; this is only data. */
enum class PelotonMode {
    /** Lobby or counting down: nothing to draw yet. */
    WAITING,
    /** "Samen weg": the start of a block, or a work block too short for a race. */
    TOGETHER,
    /** The live race of this block. */
    RACE,
    /** Warm-up, cool-down or a block without target: the group as a calm row. */
    CALM,
    /** The result of the block that just ended (3 s). */
    BLOCK_RESULT,
    /** Rest: the standing over the whole workout, with a list. */
    REST,
    /** A very short rest: the standing in the line only, no list. */
    SHORT_REST,
    FINAL,
}

enum class Arrow { UP, DOWN }

/** A dot on the line. [position] 0..1; [colorIndex] is stable for the whole group workout. */
data class PelotonDot(
    val id: MemberId,
    val name: String,
    val you: Boolean,
    val colorIndex: Int,
    val position: Double,
    /** The two letters the starter gave; null until they arrived (a neutral dot, [colorIndex] -1). */
    val letters: String?,
    val stale: Boolean,
    val late: Boolean,
    val arrow: Arrow?,
    /** The place this dot stands at in the standing the line shows; null without one (and close together, and in a calm row). */
    val rank: Int? = null,
    /** On a line with places, but without one (just joined, too little data): drawn neutral, so that it does not read as the last place. */
    val unplaced: Boolean = false,
)

/** Somebody who is no longer on the line. */
data class GoneRower(val id: MemberId, val name: String, val letters: String?, val left: Boolean)

/** The label next to the line. */
sealed interface RankLabel {
    /** "Samen weg". */
    data class Together(val count: Int) : RankLabel
    /** "3e van 6"; [total] = the standing over the whole workout (rest). */
    data class Place(val rank: Int, val of: Int, val gap: Gap?, val total: Boolean) : RankLabel
}

/** "3% achter Eva", "voorsprong 4%" or "gelijk met Sanne". */
sealed interface Gap {
    data class Behind(val points: Int, val name: String, val letters: String? = null, val colorIndex: Int = -1) : Gap
    data class Ahead(val points: Int) : Gap
    data class EqualWith(val name: String, val letters: String? = null, val colorIndex: Int = -1) : Gap
}

data class BlockOutcome(val blockNumber: Int, val rank: Int?, val percent: Int, val winners: List<String>, val youWon: Boolean)

sealed interface RestRow {
    data class Person(
        val id: MemberId,
        val name: String,
        val you: Boolean,
        val colorIndex: Int,
        val rank: Int?,
        val percent: Int,
        /** Place before the last block, or null when unchanged or new. */
        val previousRank: Int?,
        val letters: String? = null,
    ) : RestRow

    /** "· · · n anderen" in a large group. */
    data class Others(val count: Int) : RestRow
}

data class FinalRow(
    val id: MemberId,
    val name: String,
    val you: Boolean,
    val colorIndex: Int,
    val rank: Int?,
    /** Null for someone else without a place; the own result is always there. */
    val percent: Int?,
    val late: Boolean,
    val noRank: NoRank?,
    /** Numbers (1-based) of the blocks of 60 s and longer this one won. */
    val wonBlocks: List<Int>,
    val letters: String? = null,
)

/** The own share of the time in target in one work block; [number] counts all blocks from 1. */
data class OwnBlock(val number: Int, val percent: Int, val won: Boolean)

/**
 * @property provisional results of someone who is still connected have not all arrived yet
 */
data class FinalResult(
    val rows: List<FinalRow>,
    val strongestBlock: Int?,
    val strongestPercent: Int?,
    val provisional: Boolean,
    val ownBlocks: List<OwnBlock> = emptyList(),
)

/** Fenna's one line at the end of a work block. */
enum class CoachLine { WON, SECOND, THIRD, DONE }

data class PelotonFrame(
    val mode: PelotonMode,
    val label: RankLabel? = null,
    val dots: List<PelotonDot> = emptyList(),
    /** People who are gone (left or no connection), shown apart from the line. */
    val gone: List<GoneRower> = emptyList(),
    val blockOutcome: BlockOutcome? = null,
    val restRows: List<RestRow> = emptyList(),
    /** The whole standing when [restRows] leaves people out. */
    val everyone: List<RestRow.Person> = emptyList(),
    /** Number of the last block counted in the rest standing. */
    val standingAfterBlock: Int? = null,
    val result: FinalResult? = null,
    /** How many are in the group: not those who left, nor a place that was given up without ever rowing. */
    val rowers: Int = 0,
    /** Set on exactly one frame per work block. */
    val coachLine: CoachLine? = null,
)

/**
 * Turns the state of a [GroupSession] into what the screen draws. It remembers only what makes the picture calm: the slowly moving scale, the arrows
 * and which lines were spoken. Call [frame] a few times per second with a rising time.
 */
class PelotonPresenter(private val session: GroupSession) {
    private var scaleKey: Any? = null
    private var low = 0.0
    private var high = 100.0
    private var lastMs = 0L
    private var lastRanks: Map<MemberId, Int> = emptyMap()
    private val arrows = HashMap<MemberId, Pair<Arrow, Long>>()
    private val spoken = HashSet<Int>()

    private class Entry(val id: MemberId, val value: Double, val rank: Int?, val late: Boolean)

    private class Context(
        val data: RankingData,
        val members: Map<MemberId, Member>,
        val colors: Map<MemberId, Int>,
        val nowMs: Long,
        val gone: Set<MemberId>,
    )

    fun frame(nowMs: Long): PelotonFrame {
        val rowers = session.members(nowMs).count { m ->
            m.leftAtMs == null && (session.connection(m, nowMs) != Connection.GONE || session.rankingData(nowMs)?.tookPart(m.id) == true)
        }
        return draw(nowMs).copy(rowers = rowers)
    }

    /** Whether this member's phone ever said how they were rowing. */
    private fun RankingData.tookPart(id: MemberId): Boolean = scores.any { (key, score) -> key.first == id && score.elapsedMs > 0 }

    private fun draw(nowMs: Long): PelotonFrame {
        val phase = session.phase(nowMs)
        val data = session.rankingData(nowMs)
        if (data == null || phase == GroupPhase.LOBBY || phase == GroupPhase.COUNTDOWN) return PelotonFrame(PelotonMode.WAITING)
        if (phase == GroupPhase.REMOVED || phase == GroupPhase.LEFT || phase == GroupPhase.FULL) return PelotonFrame(PelotonMode.WAITING)
        val members = session.members(nowMs)
        val context = Context(
            data,
            members.associateBy { it.id },
            members.mapNotNull { m -> session.lettersOf(m.id)?.let { m.id to it.slot } }.toMap(),
            nowMs,
            members.filter { it.leftAtMs != null && it.leftAtMs < data.endAtMs || phase == GroupPhase.RUNNING && session.connection(it, nowMs) == Connection.GONE }
                .map { it.id }.toSet(),
        )
        if (phase == GroupPhase.FINISHED) {
            // the last block is a work block: show its result before the final one, like after every other block
            val last = data.workout.blocks.lastIndex
            val since = nowMs - data.endAtMs
            val ranToTheEnd = data.endAtMs == data.startAtMs + data.workout.totalMs
            if (ranToTheEnd && since < GroupConfig.BLOCK_RESULT_MS && data.workout.blocks[last].scored) {
                return outcomeFrame(context, last).copy(coachLine = coachLine(context, null, nowMs - data.startAtMs))
            }
            return finalFrame(context)
        }

        val position = nowMs - data.startAtMs
        val index = data.workout.blockAt(position) ?: return PelotonFrame(PelotonMode.WAITING)
        // nothing heard from anyone who was rowing along: most likely this phone is cut off, and a place among those it knows would not be true
        if (cutOff(context)) return calmFrame(context)
        val inBlock = position - data.workout.startOf(index)
        val coach = coachLine(context, index, position)

        val previous = index - 1
        if (previous >= 0 && data.workout.blocks[previous].scored && inBlock < GroupConfig.BLOCK_RESULT_MS) {
            return outcomeFrame(context, previous).copy(coachLine = coach)
        }
        val block = data.workout.blocks[index]
        val frame = when {
            block.scored -> raceFrame(context, index, inBlock)
            block.kind == BlockKind.REST && lastScoredBefore(data.workout, index) != null -> restFrame(context, index)
            else -> calmFrame(context)
        }
        return frame.copy(coachLine = coach)
    }

    private fun cutOff(context: Context): Boolean {
        val others = context.members.values.filter { it.id != session.self && it.leftAtMs == null && context.data.tookPart(it.id) }
        return others.isNotEmpty() && others.all { session.connection(it, context.nowMs) != Connection.ONLINE }
    }

    private fun name(context: Context, id: MemberId): String = context.members[id]?.name ?: ""

    // a place nobody ever rowed in (joined twice, or left before the start) is not somebody who is gone
    private fun goneRowers(context: Context): List<GoneRower> = context.gone.filter { context.data.tookPart(it) }.sortedBy { context.colors[it] }.map {
        GoneRower(it, name(context, it), session.lettersOf(it)?.letters, context.members[it]?.leftAtMs != null)
    }

    private fun raceFrame(context: Context, index: Int, inBlock: Long): PelotonFrame {
        val data = context.data
        val length = data.workout.lengthOf(index)
        val together = minOf(GroupConfig.TOGETHER_MS, (length * GroupConfig.TOGETHER_MAX_FRACTION).toLong())
        val present = data.participants.filter { it.id !in context.gone }
        if (length < GroupConfig.MIN_RACE_BLOCK_MS || inBlock < together) {
            lastRanks = emptyMap()
            return PelotonFrame(
                PelotonMode.TOGETHER,
                RankLabel.Together(present.size),
                fan(context, present),
                goneRowers(context),
            )
        }
        val shares = present.mapNotNull { p ->
            data.scores[p.id to index]?.takeIf { it.usableMs > 0 }?.let { p.id to it.inTargetMs.toDouble() / it.usableMs }
        }.toMap()
        val average = if (shares.isEmpty()) 0.0 else shares.values.sum() / shares.size
        val blockStart = data.startAtMs + data.workout.startOf(index)
        val rows = present.map { p ->
            val score = data.scores[p.id to index]
            val usable = score?.usableMs ?: 0
            // early on the score is drawn towards the group average; this fades out before twice the "together" time
            val weight = together * (1.0 - (usable - together).toDouble() / together).coerceIn(0.0, 1.0)
            val share = if (usable + weight > 0) ((score?.inTargetMs ?: 0) + average * weight) / (usable + weight) else average
            val joinedLate = p.joinedAtMs > blockStart + Standings.LATE_TOLERANCE_MS
            val tooNew = joinedLate && (score?.elapsedMs ?: 0) < GroupConfig.MIN_LATE_MS
            // the blended share as a ratio, so that the same ranking rule applies
            val scaled = (share * LIVE_SCALE).toLong()
            Standing(p.id, null, scaled, LIVE_SCALE, Standings.late(data, p), if (tooNew) NoRank.JUST_JOINED else null)
        }
        return lineFrame(context, PelotonMode.RACE, Standings.ranked(rows), index, total = false)
    }

    /** A race or rest standing on the line: scale, spacing, names, arrows and label. */
    private fun lineFrame(context: Context, mode: PelotonMode, standings: List<Standing>, key: Any, total: Boolean): PelotonFrame {
        val self = session.self
        val entries = standings.map { Entry(it.id, it.share * 100, it.rank, it.late) }
        moveScale(entries.map { it.value }, mode to key, context.nowMs)
        val ranks = entries.mapNotNull { e -> e.rank?.let { e.id to it } }.toMap()
        ranks.forEach { (id, rank) ->
            val before = lastRanks[id]
            if (before != null && before != rank) arrows[id] = (if (rank < before) Arrow.UP else Arrow.DOWN) to context.nowMs + GroupConfig.ARROW_MS
        }
        lastRanks = ranks

        val ascending = entries.sortedWith(compareBy<Entry> { it.value }.thenByDescending { it.rank ?: Int.MAX_VALUE })
        val positions = spread(ascending.map { ((it.value - low) / (high - low)).coerceIn(0.0, 1.0) })
        val placed = standings.filter { it.rank != null }
        val mine = placed.indexOfFirst { it.id == self }
        val dots = ascending.mapIndexed { i, e -> dot(context, e.id, positions[i], e.late).copy(rank = e.rank, unplaced = e.rank == null) }

        var label: RankLabel? = null
        if (mine >= 0) {
            val me = placed[mine]
            val equal = placed.firstOrNull { it.id != self && it.percent == me.percent }
            val gap = when {
                equal != null -> Gap.EqualWith(name(context, equal.id), session.lettersOf(equal.id)?.letters, context.colors[equal.id] ?: -1)
                mine > 0 -> placed[mine - 1].let { ahead ->
                    Gap.Behind(ahead.percent - me.percent, name(context, ahead.id), session.lettersOf(ahead.id)?.letters, context.colors[ahead.id] ?: -1)
                }
                placed.size > 1 -> Gap.Ahead(me.percent - placed[1].percent)
                else -> null
            }
            label = RankLabel.Place(me.rank!!, placed.size, gap, total)
        }
        return PelotonFrame(mode, label, dots, goneRowers(context))
    }

    private fun dot(context: Context, id: MemberId, position: Double, late: Boolean): PelotonDot {
        val member = context.members[id]
        val arrow = arrows[id]?.takeIf { context.nowMs < it.second }?.first
        return PelotonDot(
            id, member?.name ?: "", id == session.self, context.colors[id] ?: -1, position, session.lettersOf(id)?.letters,
            member != null && session.connection(member, context.nowMs) == Connection.STALE, late, arrow,
        )
    }

    /** Everyone close together in the middle, in joining order, without names. */
    private fun fan(context: Context, people: List<Participant>): List<PelotonDot> {
        val ordered = people.sortedBy { context.colors[it.id] }
        val step = minOf(FAN_STEP, 1.0 / maxOf(1, ordered.size - 1))
        return ordered.mapIndexed { i, p ->
            dot(context, p.id, 0.5 + (i - (ordered.size - 1) / 2.0) * step, late = Standings.late(context.data, p))
        }
    }

    private fun calmFrame(context: Context): PelotonFrame {
        lastRanks = emptyMap()
        val people = context.data.participants.filter { it.id !in context.gone }.sortedBy { context.colors[it.id] }
        val dots = people.mapIndexed { i, p ->
            dot(context, p.id, (i + 0.5) / people.size, late = false)
        }
        return PelotonFrame(PelotonMode.CALM, dots = dots, gone = goneRowers(context))
    }

    private fun lastScoredBefore(workout: GroupWorkout, index: Int): Int? = (index - 1 downTo 0).firstOrNull { workout.blocks[it].scored }

    private fun restFrame(context: Context, index: Int): PelotonFrame {
        val data = context.data
        val after = lastScoredBefore(data.workout, index)!!
        // placed among those who are still there, so that "3e van 5" counts the five on the screen
        fun present(upTo: Int) = Standings.ranked(Standings.overall(data, upTo).filter { it.id !in context.gone })
        val standings = present(after)
        val before = lastScoredBefore(data.workout, after)?.let { b -> present(b).associate { it.id to it.rank } }.orEmpty()
        val short = data.workout.lengthOf(index) <= GroupConfig.SHORT_REST_MS
        val mode = if (short) PelotonMode.SHORT_REST else PelotonMode.REST
        val line = lineFrame(context, mode, standings, after, total = true)
        if (short) {
            val dots = line.dots.map { d ->
                val old = before[d.id]
                val now = standings.firstOrNull { it.id == d.id }?.rank
                d.copy(arrow = if (old == null || now == null || old == now) null else if (now < old) Arrow.UP else Arrow.DOWN)
            }
            return line.copy(dots = dots, standingAfterBlock = after + 1)
        }
        val rows = standings.map { s ->
            RestRow.Person(
                s.id, (name(context, s.id)), s.id == session.self, context.colors[s.id] ?: -1, s.rank, s.percent,
                before[s.id]?.takeIf { it != s.rank }, session.lettersOf(s.id)?.letters,
            )
        }
        return line.copy(restRows = shorten(rows), everyone = rows, standingAfterBlock = after + 1)
    }

    /** A large group: the first three, you and your neighbours. */
    private fun shorten(rows: List<RestRow.Person>): List<RestRow> {
        if (rows.size <= GroupConfig.FULL_LIST_MAX) return rows
        val mine = rows.indexOfFirst { it.you }
        val keep = buildSet {
            addAll(0..2)
            if (mine >= 0) addAll(mine - 1..mine + 1)
        }.filter { it in rows.indices }.sorted()
        val result = ArrayList<RestRow>()
        var last = -1
        for (i in keep) {
            if (i - last > 1) result += RestRow.Others(i - last - 1)
            result += rows[i]
            last = i
        }
        if (last < rows.lastIndex) result += RestRow.Others(rows.lastIndex - last)
        return result
    }

    private fun winners(data: RankingData, index: Int): List<MemberId> =
        if (data.workout.lengthOf(index) < GroupConfig.MIN_RACE_BLOCK_MS) emptyList() else Standings.block(data, index).filter { it.rank == 1 }.map { it.id }

    private fun outcomeFrame(context: Context, index: Int): PelotonFrame {
        val standings = Standings.block(context.data, index)
        val me = standings.firstOrNull { it.id == session.self } ?: return PelotonFrame(PelotonMode.BLOCK_RESULT)
        val won = winners(context.data, index)
        val own = context.data.scores[session.self to index]?.takeIf { it.usableMs > 0 }
        val percent = if (me.noRank == null) me.percent else own?.let { roundHalfUpInt(it.inTargetMs * 100.0 / it.usableMs) } ?: 0
        val outcome = BlockOutcome(index + 1, me.rank, percent, won.map { (name(context, it)) }, session.self in won)
        return PelotonFrame(PelotonMode.BLOCK_RESULT, gone = goneRowers(context), blockOutcome = outcome)
    }

    /** Once per work block of 60 s or longer, as soon as the others' results are in (or after 2 s). The apps do not say it yet: no spoken group lines. */
    private fun coachLine(context: Context, currentIndex: Int?, position: Long): CoachLine? {
        val data = context.data
        val ended = if (currentIndex == null) data.workout.blocks.lastIndex else currentIndex - 1
        val index = (ended downTo 0).firstOrNull { data.workout.blocks[it].scored } ?: return null
        if (index in spoken || data.workout.lengthOf(index) < GroupConfig.MIN_RACE_BLOCK_MS) return null
        val since = position - data.workout.startOf(index + 1)
        if (since < 0 || since > SPEAK_WITHIN_MS) return null
        val complete = data.participants.filter { it.id !in context.gone }.all { data.scores[it.id to index]?.final == true }
        if (!complete && since < GroupConfig.COACH_WAIT_MS) return null
        spoken += index
        val rank = Standings.block(data, index).firstOrNull { it.id == session.self }?.rank ?: return null
        return when (rank) {
            1 -> CoachLine.WON
            2 -> CoachLine.SECOND
            3 -> CoachLine.THIRD
            else -> CoachLine.DONE
        }
    }

    private fun finalFrame(context: Context): PelotonFrame {
        val data = context.data
        val scored = data.workout.blocks.indices.filter { data.workout.blocks[it].scored && data.startAtMs + data.workout.startOf(it) < data.endAtMs }
        val won = scored.map { it to winners(data, it) }
        val ownScores = scored.mapNotNull { data.scores[session.self to it] }
        val ownUsable = ownScores.sumOf { it.usableMs }
        val ownPercent = if (ownUsable > 0) roundHalfUpInt(ownScores.sumOf { it.inTargetMs } * 100.0 / ownUsable) else null
        // nobody is listed who never took part; the own row is always there
        val rows = Standings.overall(data).filter { it.id == session.self || data.tookPart(it.id) }.map { s ->
            val percent = if (s.noRank == null) s.percent else ownPercent.takeIf { s.id == session.self }
            FinalRow(
                s.id, name(context, s.id), s.id == session.self, context.colors[s.id] ?: -1, s.rank, percent, s.late, s.noRank,
                won.filter { s.id in it.second }.map { it.first + 1 }, session.lettersOf(s.id)?.letters,
            )
        }
        val own = scored.mapNotNull { i -> data.scores[session.self to i]?.takeIf { it.usableMs > 0 }?.let { i to it.inTargetMs.toDouble() / it.usableMs } }
        val strongest = (own.filter { data.workout.lengthOf(it.first) >= GroupConfig.MIN_RACE_BLOCK_MS }.ifEmpty { own }).maxByOrNull { it.second }
        val provisional = data.participants.any { p ->
            p.id !in context.gone && (p.leftAtMs == null || p.leftAtMs >= data.endAtMs) && p.joinedAtMs < data.endAtMs &&
                scored.any { data.workout.startOf(it + 1) + data.startAtMs > p.joinedAtMs && data.scores[p.id to it]?.final != true }
        }
        val ownBlocks = own.map { (i, share) -> OwnBlock(i + 1, roundHalfUpInt(share * 100), won.any { it.first == i && session.self in it.second }) }
        val result = FinalResult(rows, strongest?.let { it.first + 1 }, strongest?.let { roundHalfUpInt(it.second * 100) }, provisional, ownBlocks)
        return PelotonFrame(PelotonMode.FINAL, result = result, coachLine = coachLine(context, null, context.nowMs - data.startAtMs))
    }

    /** Follows the scores slowly (time constant 5 s), so that dots do not jerk; a new block or mode starts at its own scale. */
    private fun moveScale(values: List<Double>, key: Any, nowMs: Long) {
        var lo = (values.minOrNull() ?: 0.0) - GroupConfig.SCALE_MARGIN_PCT
        var hi = (values.maxOrNull() ?: 100.0) + GroupConfig.SCALE_MARGIN_PCT
        if (hi - lo < GroupConfig.SCALE_MIN_SPAN_PCT) {
            val middle = (hi + lo) / 2
            lo = middle - GroupConfig.SCALE_MIN_SPAN_PCT / 2
            hi = middle + GroupConfig.SCALE_MIN_SPAN_PCT / 2
        }
        if (hi > 100) {
            lo -= hi - 100
            hi = 100.0
        }
        if (lo < 0) {
            hi -= lo
            lo = 0.0
        }
        if (key != scaleKey) {
            scaleKey = key
            low = lo
            high = hi
        } else {
            val part = 1 - exp(-abs(nowMs - lastMs) / GroupConfig.SCALE_TIME_MS)
            low += (lo - low) * part
            high += (hi - high) * part
        }
        lastMs = nowMs
    }

    /** Pushes positions (ascending) apart to the minimum distance, within 0..1. */
    private fun spread(ascending: List<Double>): List<Double> {
        val n = ascending.size
        if (n < 2) return ascending
        val wanted = if (n <= GroupConfig.MANY_MEMBERS) GroupConfig.SPACING_FEW else GroupConfig.SPACING_MANY
        val gap = minOf(wanted, 1.0 / (n - 1))
        val result = ascending.toMutableList()
        for (i in 1 until n) result[i] = maxOf(result[i], result[i - 1] + gap)
        result[n - 1] = minOf(result[n - 1], 1.0)
        for (i in n - 2 downTo 0) result[i] = minOf(result[i], result[i + 1] - gap)
        return result.map { it.coerceIn(0.0, 1.0) }
    }

    private companion object {
        const val FAN_STEP = 0.028
        const val LIVE_SCALE = 1_000_000L
        /** A line that could not be spoken within this long is dropped. */
        const val SPEAK_WITHIN_MS = 10_000L
    }
}
