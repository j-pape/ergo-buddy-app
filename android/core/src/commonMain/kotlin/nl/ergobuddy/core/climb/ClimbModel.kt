package nl.ergobuddy.core.climb

import nl.ergobuddy.core.language.Language

/** A top on the way of Bergop: its [name] and its [metres] above sea level. */
data class Top(val name: String, val metres: Int)

/**
 * The numbers of Bergop (README `designs/nieuwe-games/bergop`): the eleven tops, how high a steady effort gets in ten minutes, how fast the rock climbs at
 * a height, and how steep the slope is.
 *
 * Heights checked on 28 December 2026: Vaalserberg 322,4 m (Wikipedia, "Vaalserberg"); Snowdon 1.085 m (1.084,74 m, Wikipedia "Snowdon"); Ben Nevis 1.345 m
 * (Ordnance Survey 2016: 1.344,527 m, Wikipedia "Ben Nevis"); Mont Ventoux 1.910 m (IGN through Geoportail, Wikipedia "Mont Ventoux": the 1.912 m of the first
 * drawings is an old figure); Olympus, Mytikas 2.917,727 m = 2.918 m (Wikipedia "Mount Olympus"); Teide 3.715 m (IGN, Wikipedia "Teide"; many sources say
 * 3.718 m). Matterhorn 4.478 m, Mont Blanc 4.807 m (French measurement of 14 October 2026), Kilimanjaro 5.895 m, Denali 6.190 m and Mount Everest
 * 8.849 m (8.848,86 m) were checked earlier (see the README).
 */
object ClimbModel {
    val TOPS = listOf(
        Top("Vaalserberg", 322), Top("Snowdon", 1085), Top("Ben Nevis", 1345), Top("Mont Ventoux", 1910), Top("Olympus", 2918), Top("Teide", 3715),
        Top("Matterhorn", 4478), Top("Mont Blanc", 4807), Top("Kilimanjaro", 5895), Top("Denali", 6190), Top("Mount Everest", 8849),
    )

    /**
     * The tops as the screens name them in [language]; English has another first mountain, shown lower than the 322 m where it counts. Only names and
     * the shown heights differ: where a top is reached is the same for everybody ([TOPS]), so that a group and the bests compare.
     */
    fun shownTops(language: Language): List<Top> = when (language) {
        Language.DUTCH -> TOPS
        Language.ENGLISH -> englishTops
    }

    private val englishTops: List<Top> by lazy {
        TOPS.map {
            when (it.name) {
                "Vaalserberg" -> Top("Roseberry Topping", 320)
                "Olympus" -> Top("Mount Olympus", it.metres)
                "Teide" -> Top("Mount Teide", it.metres)
                else -> it
            }
        }
    }

    /** The length of the game. */
    const val DURATION_MS = 600_000L

    /** One push per [CYCLE_S] seconds, of which the first [DRIVE] share is the drive. The strokes of the figure are timed by the game, not by the rower. */
    const val CYCLE_S = 2.4
    const val DRIVE = 0.4

    /** The height after which the climb gets slower: `speed = f(effort) / (1 + h / K)`. */
    const val K = 6000.0

    /** The push of a stroke is this many times the average gain; between strokes the rock rolls back by [ROLLBACK] times it. */
    const val PUSH = 1.35
    const val ROLLBACK = 0.35

    /** Height after ten minutes at an even effort (share of the FTP, 0.5 to 1.5), linear between the points; above 1.5 it goes on straight. */
    private val T = arrayOf(doubleArrayOf(.5, 0.0), doubleArrayOf(.6, 800.0), doubleArrayOf(.75, 1700.0), doubleArrayOf(.9, 3000.0), doubleArrayOf(1.0, 3800.0), doubleArrayOf(1.1, 4500.0), doubleArrayOf(1.2, 5300.0), doubleArrayOf(1.3, 6200.0), doubleArrayOf(1.5, 8849.0))

    fun heightAfterTen(e: Double): Double {
        if (e >= 1.5) return 8849.0 + (e - 1.5) * 13245.0
        if (e <= .5) return 0.0
        for (i in 1 until T.size) if (e <= T[i][0]) {
            val a = T[i - 1][0]; val b = T[i - 1][1]; val c = T[i][0]; val d = T[i][1]
            return b + (d - b) * (e - a) / (c - a)
        }
        return 0.0
    }

    /** Average climbing speed in metres per second at the foot of the mountain for effort [e] (1.0 = the FTP); negative under 50 %: the rock rolls back. */
    fun speedAtFoot(e: Double): Double = if (e >= .5) (heightAfterTen(e) + heightAfterTen(e) * heightAfterTen(e) / (2 * K)) / 600.0 else -(.5 - e) * 30.0

    /** Degrees of the slope at height [h]: 12 at the foot, 40 from 6.000 m. */
    fun slopeDegrees(h: Double): Double = 12.0 + 28.0 * minOf(1.0, h / 6000.0)

    /** The index of the last top at or below [h], -1 for none. */
    fun topsPassed(h: Double): Int { var n = 0; for (t in TOPS) if (h >= t.metres) n++ else break; return n }
}
