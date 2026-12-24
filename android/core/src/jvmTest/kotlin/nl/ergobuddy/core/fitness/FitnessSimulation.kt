package nl.ergobuddy.core.fitness

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Virtual rowers for studying the thresholds. Deliberately **not** `RowerSimulator`: its heart rate formula is nearly the metric
 * itself. Here every rower has an own, unknown true HR0, daily noise, a seasonal temperature effect, fatigue weeks and holidays, and the app's FTP is
 * off by a few percent. The simulation works on the means of one measured block; extraction from samples is covered by unit tests.
 */
object FitnessSimulation {
    const val HALF_YEAR = 182
    const val YEAR = 364
    const val CHANGE_FROM_DAY = 45
    const val CHANGE_OVER_DAYS = 60

    /** The knobs of the virtual world; the defaults are what the assignment asks for. */
    data class World(
        val noise: ClosedFloatingPointRange<Double> = 0.04..0.08,
        val temperatureAmplitudeC: ClosedFloatingPointRange<Double> = 2.0..6.0,
        val bpmPerDegree: Double = 1.0,
        val fatigueWeekChance: Double = 1.0 / 7,
        val workoutsPerWeek: ClosedFloatingPointRange<Double> = 2.0..4.0,
        /** Share of the workouts that have a block of a suitable shape at all. */
        val suitableShare: ClosedFloatingPointRange<Double> = 0.5..1.0,
    )

    /**
     * The virtual rower and studied variants. Only the defaults are what the app does; the other fields are **not built**.
     *
     * @property takesTest answers "Test plannen" (a test a few days later) instead of "Niet nu"
     * @property baselineMaxAgeDays the baseline may not be older than this
     * @property skipWhenTooWarmC leave out a workout the rower calls much warmer or colder than normal (this many degrees from the year mean,
     *   judged with an error of about 1 degree)
     * @property askAtSuggestionC before showing a suggestion, ask "was it warmer (colder) than at the start?" and drop it when the difference in the
     *   direction that would explain it is at least this many degrees (judged with an error of about 1.5 degrees); then quiet as after "Niet nu"
     */
    data class Variant(
        val takesTest: Boolean = true,
        val baselineMaxAgeDays: Int? = null,
        val skipWhenTooWarmC: Double? = null,
        val askAtSuggestionC: Double? = null,
    )

    data class Outcome(
        val rowers: Int,
        /** Share of rowers with at least one suggestion in the first half year. */
        val anyHalfYear: Double,
        /** Suggestions per rower in a whole year. */
        val perYear: Double,
        /** Share with a suggestion in the direction of the true change within the first half year (0 for unchanged rowers). */
        val found: Double,
        /** Share with a suggestion in another direction within the first half year. */
        val wrongDirection: Double,
        /** Median days from the start of the change to the first suggestion in the right direction. */
        val medianDaysToFind: Int?,
        /** Share of rowers that ever got a comparison, and the measurements per rower in a year. */
        val compared: Double,
        val measurements: Double,
    )

    private fun Random.between(r: ClosedFloatingPointRange<Double>) = r.start + nextDouble() * (r.endInclusive - r.start)

    private fun Random.gauss(): Double {
        var u: Double
        var v: Double
        var s: Double
        do {
            u = nextDouble() * 2 - 1
            v = nextDouble() * 2 - 1
            s = u * u + v * v
        } while (s >= 1 || s == 0.0)
        return u * kotlin.math.sqrt(-2 * kotlin.math.ln(s) / s)
    }

    private class Run {
        var halfYear = false
        var suggestions = 0
        var rightAtDay: Int? = null
        var wrong = false
        var compared = false
        var measurements = 0
    }

    /** [change] is the true relative change of the rower's fitness, reached gradually from day 45 on. */
    fun simulate(
        change: Double,
        rowers: Int,
        seed: Int,
        thresholds: ChangeThresholds = ChangeThresholds(),
        world: World = World(),
        variant: Variant = Variant(),
    ): Outcome {
        val runs = (0 until rowers).map { rower(change, Random(seed * 100_003 + it), thresholds, world, variant) }
        val found = runs.mapNotNull { it.rightAtDay }.sorted()
        return Outcome(
            rowers = rowers,
            anyHalfYear = runs.count { it.halfYear } / rowers.toDouble(),
            perYear = runs.sumOf { it.suggestions } / rowers.toDouble(),
            found = found.size / rowers.toDouble(),
            wrongDirection = runs.count { it.wrong } / rowers.toDouble(),
            medianDaysToFind = found.getOrNull(found.size / 2)?.let { it - CHANGE_FROM_DAY },
            compared = runs.count { it.compared } / rowers.toDouble(),
            measurements = runs.sumOf { it.measurements } / rowers.toDouble(),
        )
    }

    private fun rower(change: Double, random: Random, thresholds: ChangeThresholds, world: World, variant: Variant): Run {
        val maxHr = random.between(165.0..195.0)
        val restHr = random.between(48.0..72.0)
        val thresholdHr = maxHr * random.between(0.85..0.92)
        val trueHr0 = minOf(restHr + random.between(0.0..40.0), 0.62 * maxHr)
        val ftp0 = random.between(120.0..280.0)
        val wattPerBeat = ftp0 / (thresholdHr - trueHr0)
        var appFtp = (ftp0 * (1 + 0.07 * random.gauss()).coerceIn(0.85, 1.15)).toInt()
        val knownResting = if (random.nextDouble() < 0.7) restHr.toInt() else null
        val sigma = random.between(world.noise)
        val amplitude = random.between(world.temperatureAmplitudeC)
        val phase = random.between(0.0..365.0)
        val perWeek = random.between(world.workoutsPerWeek)
        val suitable = random.between(world.suitableShare)
        val tempoShare = random.between(0.3..0.9)
        val normalSpm = random.between(19.0..24.0)
        val fatigue = DoubleArray(YEAR / 7 + 1) { if (random.nextDouble() < world.fatigueWeekChance) random.between(3.0..7.0) else 0.0 }
        val holidayFrom = if (random.nextDouble() < 0.5) random.nextInt(YEAR) else -100
        val holidayDays = random.between(14.0..24.0)

        fun progress(day: Double) = ((day - CHANGE_FROM_DAY) / CHANGE_OVER_DAYS).coerceIn(0.0, 1.0)

        val run = Run()
        var state = TestAdviceState()
        var testDay: Double? = null
        val measurements = mutableListOf<FitnessMeasurement>()
        val temperatures = HashMap<Long, Double>()
        var day = random.between(0.0..3.0)
        while (day < YEAR) {
            val now = (day * FitnessConfig.DAY_MS).toLong()
            val onHoliday = day >= holidayFrom && day < holidayFrom + holidayDays
            val test = testDay
            if (!onHoliday && test != null && day >= test) {
                // this training day is the test: a new FTP (a few percent off) and a new baseline
                appFtp = (ftp0 * (1 + change * progress(day)) * (1 + 0.03 * random.gauss())).toInt()
                state = TestAdvisor.startOver(now)
                testDay = null
            } else if (!onHoliday && random.nextDouble() < suitable) {
                val tempo = random.nextDouble() < tempoShare
                val fraction = if (tempo) random.between(0.78..0.90) else random.between(0.62..0.74)
                val power = appFtp * fraction * (1 + 0.025 * random.gauss())
                val temperature = amplitude * sin(2 * PI * (day + phase) / 365) + 1.0 * random.gauss()
                val k = wattPerBeat * (1 + change * progress(day))
                val heart = trueHr0 + power / k * (1 + sigma * random.gauss()) +
                    world.bpmPerDegree * temperature + fatigue[(day / 7).toInt()]
                val skip = variant.skipWhenTooWarmC?.let { abs(temperature + 1.0 * random.gauss()) > it } ?: false
                if (!skip && FitnessMeasurer.intensityRejection(power, heart, appFtp, maxHr.toInt()) == null) {
                    measurements += FitnessMeasurement(now, "rower", HeartRateSource.STRAP, power, heart, normalSpm + random.gauss(), appFtp)
                    temperatures[now] = temperature
                    run.measurements++
                    val since = variant.baselineMaxAgeDays?.let { maxOf(state.comparisonSinceMs ?: 0L, now - it * FitnessConfig.DAY_MS) }
                        ?: state.comparisonSinceMs
                    val comparison = FitnessComparer.compare(measurements, knownResting, since, thresholds)
                    if (comparison is FitnessComparison.Compared) run.compared = true
                    val verdict = TestAdvisor.suggestion(state, comparison, now)
                    if (verdict != null) {
                        val explained = variant.askAtSuggestionC?.let { limit ->
                            val used = FitnessComparer.comparisonMeasurements(measurements, since, thresholds)
                            val difference = used.takeLast(thresholds.recentCount).map { temperatures.getValue(it.timeMs) }.average() -
                                used.take(thresholds.baselineCount).map { temperatures.getValue(it.timeMs) }.average() + 1.5 * random.gauss()
                            if (verdict == FitnessVerdict.LOWER) difference >= limit else -difference >= limit
                        } ?: false
                        if (explained) {
                            state = TestAdvisor.notNow(state, now)
                        } else {
                            run.suggestions++
                            if (day < HALF_YEAR) {
                                run.halfYear = true
                                if (change != 0.0 && (verdict == FitnessVerdict.BETTER) == change > 0) {
                                    if (run.rightAtDay == null) run.rightAtDay = day.toInt()
                                } else {
                                    run.wrong = true
                                }
                            }
                            if (variant.takesTest) {
                                state = TestAdvisor.planTest(state)
                                testDay = day + 2
                            } else {
                                state = TestAdvisor.notNow(state, now)
                            }
                        }
                    }
                }
            }
            // evenly spread training days with some irregularity
            day += 7 / perWeek * random.between(0.5..1.5)
        }
        return run
    }
}
