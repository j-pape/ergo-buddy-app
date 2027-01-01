package nl.ergobuddy.core.knockout

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.voice.KnockoutCue
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import kotlin.math.roundToInt

/** The rules of the Afvalrace (designs/nieuwe-games/afvalrace): every minute the lowest falls, the last two row a final of a minute. */
object KnockoutRules {
    const val MINUTE_MS = 60_000L
    /** At most this many minutes in which somebody falls; then the final. */
    const val MAX_FALL_MINUTES = 9
    /** How long after the minute the decision waits for the figures of the others. */
    const val SETTLE_MS = 2_000L

    /**
     * How many fall at the end of each minute with [players] at the start: one a minute up to 11, more in the first minutes above that, so that
     * after at most nine minutes exactly two are left.
     */
    fun fallsPerMinute(players: Int): List<Int> {
        val falls = (players - 2).coerceAtLeast(0)
        val minutes = minOf(falls, MAX_FALL_MINUTES)
        if (minutes == 0) return emptyList()
        return List(minutes) { falls / minutes + if (it < falls % minutes) 1 else 0 }
    }

    /** The whole race: the minutes with falls and the final. */
    fun minutes(players: Int): Int = fallsPerMinute(players).size + 1
}

/** One rower of the race: [value] = the average effort of the last minute, in percent of the own FTP or in watts. */
data class Racer(val id: String, val value: Int, val gone: Boolean = false)

/** Number [step] (from 0) to fall, at the end of minute [minute] (from 1). */
data class Fall(val step: Int, val id: String, val minute: Int)

/** Who is in the race, and how the falls are decided and shared. */
interface KnockoutField {
    val own: String

    /** Everybody who started, the same order on every phone; [mine] is the own figure now. */
    fun racers(elapsedMs: Long, mine: Int): List<Racer>

    /** The falls decided so far, in order. */
    val falls: List<Fall>

    /** This phone says who falls as number [step]. */
    fun propose(fall: Fall)
}

/** Where the race is for this rower. [minute] from 1; [finale] the last minute; [place] set once they are out or the race is over. */
data class KnockoutView(
    val minute: Int,
    val minutes: Int,
    val leftMs: Long,
    val finale: Boolean,
    val over: Boolean,
    val place: Int?,
    val racers: List<Racer>,
    val falls: List<Fall>,
    /** The one who is lowest now among those still in. */
    val lowest: String?,
    val ownValue: Int,
)

/** The average of a value over the last [windowMs]. */
class Rolling(private val windowMs: Long = KnockoutRules.MINUTE_MS) {
    private class Part(val atMs: Long, val ms: Long, val value: Double)

    private val parts = ArrayDeque<Part>()

    fun add(atMs: Long, ms: Long, value: Double) {
        if (ms > 0) parts.addLast(Part(atMs, ms, value))
        while (parts.isNotEmpty() && parts.first().atMs <= atMs - windowMs) parts.removeFirst()
    }

    val average: Double get() = parts.sumOf { it.value * it.ms }.let { sum -> parts.sumOf { it.ms }.let { if (it == 0L) 0.0 else sum / it } }
}

/**
 * The engine of an Afvalrace for the shared game frame, alone and in a group. The figure that counts is the average of the last minute, in percent
 * of the own FTP or, with [watts], in watts.
 */
class KnockoutRun(private val field: KnockoutField, private val watts: Boolean, private val solo: Boolean) : GameRun {
    private val rolling = Rolling()
    private var lastMs = 0L
    private val lines = ArrayList<KnockoutCue>()
    private var saidFinale = false
    private var saidOut = false
    private var saidWon = false
    private var saidBottom = -1
    private var saidStay = 0

    private var sum = 0.0
    private var summed = 0L
    private var finalSum = 0.0
    private var finalSummed = 0L

    var view = KnockoutView(1, 1, KnockoutRules.MINUTE_MS, false, false, null, emptyList(), emptyList(), null, 0)
        private set

    override val durationMs: Long = (KnockoutRules.MAX_FALL_MINUTES + 2) * KnockoutRules.MINUTE_MS
    override val over: Boolean get() = view.over

    /** The time left of this minute (the lowest falls at its end). */
    override fun timeLeftMs(elapsedMs: Long): Long? = if (view.over) null else view.leftMs
    override val endHoldMs: Long = 4_000

    override fun spoken(voice: VoiceTemplates): List<Utterance> = if (lines.isEmpty()) emptyList() else lines.map(voice::knockout).also { lines.clear() }
    private fun say(cue: KnockoutCue) { lines += cue }

    override fun update(elapsedMs: Long, effort: Effort) {
        val step = (elapsedMs - lastMs).coerceIn(0, 1_000)
        lastMs = elapsedMs
        val now = if (watts) effort.watts ?: 0.0 else effort.percentOrZero
        rolling.add(elapsedMs, step, now)
        // for the result: the whole race while this rower was in it, and the final
        if (view.place == null && !view.over) {
            sum += now * step
            summed += step
            if (view.finale) { finalSum += now * step; finalSummed += step }
        }
        val mine = rolling.average.roundToInt()
        val racers = field.racers(elapsedMs, mine)
        val players = racers.size
        if (players < 2) {
            view = view.copy(racers = racers, ownValue = mine)
            return
        }
        val perMinute = KnockoutRules.fallsPerMinute(players)
        val minutes = KnockoutRules.minutes(players)
        decide(elapsedMs, racers, perMinute)
        val falls = field.falls
        val out = falls.map { it.id }.toSet()
        val alive = racers.filter { it.id !in out }
        val minute = (elapsedMs / KnockoutRules.MINUTE_MS).toInt() + 1
        val over = falls.size >= players - 1
        val place = falls.firstOrNull { it.id == field.own }?.let { players - it.step } ?: if (over) 1 else null
        val shown = minute.coerceAtMost(minutes)
        val lowest = if (over) null else alive.minByOrNull { it.value }?.id
        view = KnockoutView(
            shown, minutes, (shown * KnockoutRules.MINUTE_MS - elapsedMs).coerceAtLeast(0), shown == minutes, over, place, racers, falls, lowest, mine,
        )
        coach(elapsedMs, falls.size)
    }

    /** At the end of a minute (and a moment for the figures to arrive) the lowest fall; at the end of the final the lower of the two. */
    private fun decide(elapsedMs: Long, racers: List<Racer>, perMinute: List<Int>) {
        var done = 0
        for (minute in 1..perMinute.size + 1) {
            if (elapsedMs < minute * KnockoutRules.MINUTE_MS + KnockoutRules.SETTLE_MS) return
            val falls = field.falls
            val quota = done + if (minute <= perMinute.size) perMinute[minute - 1] else 1
            if (falls.size < quota) {
                val out = falls.map { it.id }.toMutableSet()
                var step = falls.size
                // who is gone is lowest of all
                for (racer in racers.filter { it.id !in out }.sortedWith(compareBy<Racer> { !it.gone }.thenBy { it.value }.thenByDescending { it.id }).take(quota - falls.size)) {
                    field.propose(Fall(step++, racer.id, minute))
                }
                return
            }
            done = quota
        }
    }

    private fun coach(elapsedMs: Long, fallen: Int) {
        val view = view
        if (view.over) {
            if (!saidWon && view.place == 1) { saidWon = true; say(KnockoutCue.WON) }
            return
        }
        if (view.place != null) {
            if (!saidOut) { saidOut = true; say(KnockoutCue.OUT) }
            return
        }
        if (view.finale && !saidFinale) { saidFinale = true; say(KnockoutCue.FINAL) }
        // somebody fell and it was not this rower
        if (fallen > saidStay) { saidStay = fallen; if (!view.finale) say(KnockoutCue.STAY) }
        // the warning: lowest with the end of the minute near, once a minute
        if (view.lowest == field.own && view.leftMs in 1..20_000 && saidBottom != view.minute) { saidBottom = view.minute; say(KnockoutCue.BOTTOM) }
    }

    /** The score is the minutes this rower lasted; a winner lasted them all. */
    override fun outcome(complete: Boolean): GameOutcome {
        val own = view.falls.firstOrNull { it.id == field.own }
        val lasted = own?.minute ?: if (view.over) view.minutes else (lastMs / KnockoutRules.MINUTE_MS).toInt()
        return GameOutcome(
            lasted, complete, 1,
            buildJsonObject {
                put("place", view.place ?: 0)
                put("players", view.racers.size)
                put("minutes", lasted)
                put("watts", watts)
                put("solo", solo)
                put("effort", if (summed == 0L) 0 else (sum / summed).roundToInt())
                put("finale", if (finalSummed == 0L) 0 else (finalSum / finalSummed).roundToInt())
            },
        )
    }

    override fun demoEffortPercent(elapsedMs: Long): Double = 95.0 + 4.0 * (elapsedMs / KnockoutRules.MINUTE_MS)
}

/** Alone: nine rowers of the app, from 70 to 95 percent of the FTP and about 4 percent harder every minute. */
class SoloKnockoutField(private val watts: () -> Int?) : KnockoutField {
    override val own = "you"
    private val decided = ArrayList<Fall>()
    override val falls: List<Fall> get() = decided

    override fun racers(elapsedMs: Long, mine: Int): List<Racer> {
        val minute = (elapsedMs / KnockoutRules.MINUTE_MS).toInt()
        val scale = watts()?.let { it / 100.0 } ?: 1.0
        return listOf(Racer(own, mine)) + (0 until APP_ROWERS).map {
            val percent = 70.0 + 25.0 * it / (APP_ROWERS - 1) + 4.0 * minute
            Racer("app$it", (percent * scale).roundToInt())
        }
    }

    override fun propose(fall: Fall) {
        if (fall.step == decided.size) decided += fall
    }

    companion object {
        const val APP_ROWERS = 9
    }
}
