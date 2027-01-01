package nl.ergobuddy.core.energy

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.present.roundHalfUpInt
import kotlin.math.floor

/** A thing to compare an amount of energy with: [whPerUnit] is the (rounded) energy of one piece. The wordings live in the app's resources, keyed by [id]. */
data class EnergyComparison(val id: String, val whPerUnit: Int)

/** The word in front of a number: `bijna 5`, `ruim 4`, `ongeveer 4,5`; [NONE] for an exact or a rounded number. */
enum class AmountPrefix { NONE, ALMOST, MORE_THAN, ABOUT }

/**
 * An amount as it is said: [prefix] and [number] (`4`, `4,5`, `10`). [plural] is false when the number shown is below 2 (`bijna 1 kop`,
 * `ongeveer 1,5 kop`) and true otherwise (`bijna 2 koppen`).
 */
data class WordedAmount(val prefix: AmountPrefix, val number: String, val plural: Boolean)

object EnergyComparisons {
    /** The table, in one place. Rounded guide values (see `docs/energie.md`). */
    val all: List<EnergyComparison> = listOf(
        EnergyComparison("led_uur", 8), // led lamp of 8 W, 1 hour
        EnergyComparison("stofzuigen_min", 10), // vacuuming (600 W), 1 minute
        EnergyComparison("telefoon", 15), // charging a phone
        EnergyComparison("thee", 28), // making a cup of tea
        EnergyComparison("tosti", 65), // making a toasted sandwich
        EnergyComparison("tv_uur", 100), // tv of 100 W, 1 hour
        EnergyComparison("auto_km", 170), // electric car, 1 km
        EnergyComparison("douche_min", 260), // a warm shower, 1 minute
        EnergyComparison("koelkast_dag", 400), // running a fridge for 1 day
        EnergyComparison("was", 600), // a wash
        EnergyComparison("vaatwasser", 800), // one dishwasher run
        EnergyComparison("huishouden_dag", 7000), // the electricity of an average Dutch household for 1 day
    )

    fun byId(id: String?): EnergyComparison? = all.firstOrNull { it.id == id }

    /** Smallest amount that is suitable, and the range that is preferred. */
    const val MIN_AMOUNT = 0.9
    const val MAX_AMOUNT = 50.0
    const val PREFERRED_MIN = 2.0
    const val PREFERRED_MAX = 20.0

    /** The last this many shown comparisons are skipped when choosing. */
    const val RECENT_SKIPPED = 5

    /** Guards the limits against binary rounding: 0.15 of an amount must count as 0.15 however the division comes out. */
    private const val EPSILON = 1e-9

    fun amount(wh: Double, c: EnergyComparison): Double = wh / c.whPerUnit

    /** Comparisons with an amount of 0.9 to 50 (both included). Empty below about 7 Wh. */
    fun suitable(wh: Double): List<EnergyComparison> = if (wh.isNaN() || wh <= 0.0) emptyList() else all.filter {
        val a = amount(wh, it) + EPSILON
        a >= MIN_AMOUNT && a <= MAX_AMOUNT + EPSILON
    }

    private fun preferred(wh: Double, list: List<EnergyComparison>): List<EnergyComparison> =
        list.filter { amount(wh, it) + EPSILON in PREFERRED_MIN..(PREFERRED_MAX + EPSILON) }

    /**
     * Picks a comparison. [recent] are the ids shown last, newest first (as many as known: the more, the better "not shown for longest" works). Among
     * the suitable ones the last [RECENT_SKIPPED] shown are skipped, and a preferred amount (2 to 20) wins over another; a random one of what is left is
     * taken with [random] (`random(n)` is in 0 until n). When nothing is left, the suitable one that was not shown for longest (never shown is longest).
     * Null when nothing is suitable: then only the energy is shown. [exclude] is never picked.
     */
    fun choose(wh: Double, recent: List<String>, random: (Int) -> Int, exclude: String? = null): EnergyComparison? {
        val suitable = suitable(wh).filter { it.id != exclude }
        if (suitable.isEmpty()) return null
        val skipped = recent.take(RECENT_SKIPPED).toSet()
        val fresh = suitable.filter { it.id !in skipped }
        if (fresh.isNotEmpty()) {
            val pool = preferred(wh, fresh).ifEmpty { fresh }
            return pool[random(pool.size).coerceIn(0, pool.size - 1)]
        }
        // age = position of the last time it was shown (larger = longer ago); not in the list at all = longest
        fun age(c: EnergyComparison) = recent.indexOf(c.id).let { if (it < 0) Int.MAX_VALUE else it }
        val pool = preferred(wh, suitable).ifEmpty { suitable }
        val oldest = pool.maxOf { age(it) }
        return pool.first { age(it) == oldest }
    }

    /**
     * Another suitable comparison than [current] for "Nog een": [shown] are the ids already shown for this session in this round (newest first),
     * then the recent ones of other sessions. Null when there is no other suitable one (the button is hidden then).
     */
    fun another(wh: Double, current: String?, shown: List<String>, recent: List<String>, random: (Int) -> Int): EnergyComparison? {
        val history = listOfNotNull(current) + shown.filter { it != current } + recent
        return choose(wh, history, random, exclude = current)
    }

    /**
     * The comparison of a period total: derived from the period alone ([periodKey]), so it is the same every time it is opened and needs no storage. The
     * suitable ones are ordered by a hash of the period and the id; the first preferred one wins (else the first suitable one). It changes only when the
     * total no longer fits it.
     */
    fun forPeriod(wh: Double, periodKey: String): EnergyComparison? {
        val suitable = suitable(wh)
        if (suitable.isEmpty()) return null
        val pool = preferred(wh, suitable).ifEmpty { suitable }
        return pool.minByOrNull { fnv1a("$periodKey|${it.id}") }
    }

    /** Says an amount: see [AmountPrefix] and the rules of the spec (below 1: `bijna 1`; 1 to 10 by the decimal; from 10 whole numbers). */
    fun word(amount: Double, language: Language = Language.CANONICAL): WordedAmount {
        val w = worded(amount, language)
        // Dutch says "1,5 uur" with the singular; English has the singular at exactly 1 only ("about 1.5 hours")
        return if (language == Language.ENGLISH) w.copy(plural = w.number != "1") else w
    }

    private fun worded(amount: Double, language: Language): WordedAmount {
        val a = amount + EPSILON
        if (a < 1.0) return WordedAmount(AmountPrefix.ALMOST, "1", false)
        if (a >= 10.0) return WordedAmount(AmountPrefix.NONE, roundHalfUpInt(amount).toString(), true)
        val whole = floor(a).toInt()
        val frac = a - whole
        return when {
            frac < 0.15 -> WordedAmount(AmountPrefix.NONE, whole.toString(), whole >= 2)
            frac < 0.4 -> WordedAmount(AmountPrefix.MORE_THAN, whole.toString(), whole >= 2)
            frac < 0.75 -> WordedAmount(AmountPrefix.ABOUT, "$whole${language.decimalSeparator}5", whole >= 2)
            else -> WordedAmount(AmountPrefix.ALMOST, (whole + 1).toString(), whole + 1 >= 2)
        }
    }
}

/** A stable, platform-independent hash (FNV-1a, 32 bit) for choices that must come out the same on every phone. */
fun fnv1a(text: String): Int {
    var h = -2128831035 // 0x811C9DC5
    for (b in text.encodeToByteArray()) h = (h xor (b.toInt() and 0xFF)) * 16777619
    return h
}

/** A small deterministic random source for a seed (for choices that must be reproducible, like the backfill). `next(n)` is in 0 until n. */
class SeededPick(seed: Int) {
    private var state = seed.toLong() and 0xFFFFFFFFL
    fun next(n: Int): Int {
        state = (state * 1103515245L + 12345L) and 0x7FFFFFFFL
        return ((state shr 8) % n).toInt()
    }
}
