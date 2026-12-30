package nl.ergobuddy.core.plan

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.FtpEstimator
import nl.ergobuddy.core.sim.RowingPhysics
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.BlockTemplate
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.WorkoutTemplate

/** What a planned workout trains. [hard] workouts are never planned on two days in a row. */
enum class Stimulus(val hard: Boolean) {
    RECOVERY(false), ENDURANCE(false), THRESHOLD(true), INTERVAL(true), SPRINT(true),
}

/** How the plans see one library workout. */
sealed interface PlanClass {
    /** Planned as an ordinary workout; [difficulty] 1..3 decides from which level and week on; below [minLevel] it is never planned. */
    data class Training(val stimulus: Stimulus, val difficulty: Int, val minLevel: Level = Level.HARDLY) : PlanClass

    /** An all-out or full effort over a distance: never an ordinary weekly workout. */
    data class TimeTrial(val stimulus: Stimulus) : PlanClass

    /** Only planned by the plan for a long-distance race ([LongRacePlanner]); the other plans do not see these. */
    data class LongRace(val stimulus: Stimulus) : PlanClass

    /** Never planned (the FTP tests, decision T7). */
    data object Never : PlanClass
}

/**
 * The intensity class of **every** library workout. A workout without a class is not planned, and a test fails until it has one.
 * The classes follow the intensities: endurance and endurance intervals (up to 83 % of FTP) count as easy,
 * tempo and threshold as threshold, everything above as interval or sprint. The difficulty is our own judgement.
 */
object PlanClasses {
    private fun training(stimulus: Stimulus, difficulty: Int, vararg ids: String) = ids.map { it to PlanClass.Training(stimulus, difficulty) }

    /** Only for rowers who already train three times a week or more: the very hard short intervals. */
    private fun experienced(stimulus: Stimulus, difficulty: Int, vararg ids: String) =
        ids.map { it to PlanClass.Training(stimulus, difficulty, Level.THREE_OR_MORE) }

    val byId: Map<String, PlanClass> = buildList<Pair<String, PlanClass>> {
        addAll(training(Stimulus.RECOVERY, 1, "losroeien-15", "herstelroeien-20"))

        addAll(
            training(
                Stimulus.ENDURANCE, 1, "duur-25", "rustig-duur-30", "duur-30-tempowissels", "techniek-laag-tempo", "tempopiramide", "tempokameel",
                "duur-40-tempowissels", "duur-45", "duurtraining-3x10", "duurinterval-3x6", "duurinterval-2x10", "duurinterval-4x5",
                "rustige-piramide-4-6-4", "slagtempo-ladder-18-22", "duur-30-versnellingen",
            ),
        )
        addAll(
            training(
                Stimulus.ENDURANCE, 2, "duurinterval-5x5", "duurinterval-6x6", "duurinterval-3x15", "duur-2x20", "duur-55-versnellingen",
                "lange-duur-60",
            ),
        )
        addAll(training(Stimulus.ENDURANCE, 3, "duur-70-tempoblokken", "duur-3x20", "lange-duur-75", "lange-duur-90"))

        addAll(training(Stimulus.THRESHOLD, 1, "kennismaking-tempo-3x4", "rustig-tempo-3x5", "tempotraining-4x6"))
        addAll(training(Stimulus.THRESHOLD, 2, "drempel-2x8", "drempel-4x5", "drempel-3x8", "drempel-3x6", "drempel-4x4", "drempel-2x10"))
        addAll(training(Stimulus.THRESHOLD, 3, "drempel-2x15", "drempel-3x12", "drempel-3x15", "afstand-3x2000"))

        addAll(
            training(
                Stimulus.INTERVAL, 2, "pyramide-4x4", "interval-5x2", "interval-8x1", "interval-10x1", "korte-piramide-1-2-3-2-1",
                "2km-voorbereiding",
            ),
        )
        addAll(
            training(
                Stimulus.INTERVAL, 3, "interval-6x3", "interval-5x4", "over-unders-4x5", "over-unders-5x6", "ladder-1-5-1", "afstand-8x500", "afstand-5x1000", "ladder-250-1000",
            ),
        )

        addAll(experienced(Stimulus.INTERVAL, 2, "hiit-15-15", "hiit-20-40-60", "hiit-30-30"))
        addAll(experienced(Stimulus.INTERVAL, 3, "hiit-40-20", "noorse-4x4"))

        addAll(training(Stimulus.SPRINT, 2, "sprint-8x30", "sprint-10x20"))
        addAll(experienced(Stimulus.SPRINT, 3, "tabata-roeien"))

        add("2000m-op-tijd" to PlanClass.TimeTrial(Stimulus.INTERVAL))
        add("afstand-5km" to PlanClass.TimeTrial(Stimulus.THRESHOLD))
        add("afstand-10km" to PlanClass.TimeTrial(Stimulus.THRESHOLD))

        addAll(WorkoutLibrary.longSpellMinutes.map { WorkoutLibrary.longSpellId(it) to PlanClass.LongRace(Stimulus.ENDURANCE) })
        addAll(WorkoutLibrary.strengthWorkouts.map { it.id to PlanClass.LongRace(Stimulus.THRESHOLD) })

        add("ramp-test" to PlanClass.Never)
        add("ftp-test-20" to PlanClass.Never)
        add("ftp-test-8" to PlanClass.Never)
    }.toMap()
}

/**
 * A workout as the generator sees it, described only by its properties (no ids are known to the generator).
 *
 * @property difficulty 1..3, decides from which level and week on it is planned
 * @property durationSec exact, or for a workout with distance blocks an estimate from the user's FTP
 * @property intensity average intensity of the work blocks as a fraction of FTP
 * @property load see [PlanLoad]
 * @property hiit a high-intensity interval workout; never planned for weight and health
 * @property distance built on distances rather than times
 * @property timeTrial never planned as an ordinary workout
 * @property workSec total time of the work blocks
 * @property trialDistanceM distance of a time trial
 * @property minLevel the least training experience it is planned for
 */
data class PlanWorkout(
    val id: String,
    val stimulus: Stimulus,
    val difficulty: Int,
    val durationSec: Int,
    val load: Int,
    val intensity: Double,
    val hiit: Boolean = false,
    val distance: Boolean = false,
    val timeTrial: Boolean = false,
    val workSec: Int = durationSec / 2,
    val trialDistanceM: Int? = null,
    val minLevel: Level = Level.HARDLY,
) {
    init {
        require(difficulty in 1..3) { "Difficulty is 1..3" }
    }

    /** The time to reserve for it: an estimated duration keeps a margin, because a tired rower is slower than the estimate. */
    val reservedSec: Int get() = if (distance) roundHalfUpInt(durationSec * (1.0 + DISTANCE_TIME_MARGIN)) else durationSec

    /** Whether it fits in [maxMinutes]. */
    fun fits(maxMinutes: Int): Boolean = reservedSec <= maxMinutes * 60

    companion object {
        /** Our own assumption: 10 percent more time is about a quarter less power on a distance block. */
        const val DISTANCE_TIME_MARGIN = 0.10
    }
}

/**
 * The planned load of a workout: the sum over its blocks of `hours x intensity^2 x 100`, where intensity is the target as a fraction of FTP.
 * One hour at FTP is 100. This is the Training Stress Score idea of A. Coggan (Allen and Coggan, "Training and Racing with a Power Meter"),
 * applied per block instead of to normalised power, so short hard intervals count somewhat low. It comes from cycling and is
 * **not validated for rowing**; the app only uses it to compare planned weeks with each other.
 */
object PlanLoad {
    // All intensities below are our own assumptions for blocks without a power target.
    /** Assumed intensity per heart rate zone 1..5. */
    private val ZONE_INTENSITY = listOf(0.50, 0.65, 0.80, 0.92, 1.05)
    const val REST_INTENSITY = 0.40
    const val EASY_INTENSITY = 0.55
    /** A stroke rate as target leaves the power free; these are endurance workouts. */
    const val STROKE_RATE_INTENSITY = 0.65
    const val ALL_OUT_INTENSITY = 1.00

    fun of(workout: WorkoutTemplate, ftpW: Int): Int =
        roundHalfUpInt(workout.blocks.sumOf { seconds(it, ftpW) / 3600.0 * intensity(it) * intensity(it) * 100.0 })

    /** Duration of a block; a distance block is estimated as the workout screen does it: from its estimate or the middle of its power target. */
    fun seconds(block: BlockTemplate, ftpW: Int): Int {
        val meters = block.distanceM ?: return block.durationSec
        val fraction = block.estimatePctFtp?.let { it / 100.0 } ?: intensity(block)
        return roundHalfUpInt(meters / RowingPhysics.speedFromPower(ftpW * fraction))
    }

    fun intensity(block: BlockTemplate): Double {
        val target = block.target
            ?: return when (block.kind) {
                BlockKind.REST -> REST_INTENSITY
                BlockKind.TEST, BlockKind.INTERVAL -> ALL_OUT_INTENSITY
                else -> EASY_INTENSITY
            }
        return when (target) {
            is TargetSpec.PowerPctFtp -> (target.minPct + target.maxPct) / 200.0
            is TargetSpec.SplitPctFtp -> (target.minPct + target.maxPct) / 200.0
            is TargetSpec.HeartRateZone -> (ZONE_INTENSITY[target.minZone - 1] + ZONE_INTENSITY[target.maxZone - 1]) / 2.0
            // percent of maximum heart rate as a rough stand-in for the fraction of FTP
            is TargetSpec.HeartRatePctMax -> (target.minPct + target.maxPct) / 200.0
            is TargetSpec.StrokeRate, is TargetSpec.StrokeRateRange -> STROKE_RATE_INTENSITY
            // fixed watts: the ramp test, never planned
            // and fixed splits only occur in own workouts, which are never planned either
            is TargetSpec.PowerWatts, is TargetSpec.Split -> EASY_INTENSITY
        }
    }
}

/**
 * The workouts the generator may plan: the [WorkoutLibrary] with the classes of [PlanClasses]. Running plans are not affected by additions to the
 * library: they store the ids of their workouts and are not generated again (unless the user changes the plan).
 */
object PlanCatalog {
    /**
     * The catalog for a rower with this FTP (own or estimated): only the duration and load of distance workouts depend on it.
     * The app passes the FTP in use.
     */
    fun forFtp(ftpW: Int): List<PlanWorkout> = WorkoutLibrary.all.mapNotNull { describe(it, ftpW) }

    /** Without a known FTP the lowest one is assumed, which gives the longest estimates: nothing turns out too long. */
    val standard: List<PlanWorkout> by lazy { forFtp(FtpEstimator.MIN_W) }

    private fun describe(workout: WorkoutTemplate, ftpW: Int): PlanWorkout? {
        val cls = PlanClasses.byId[workout.id] ?: return null
        val stimulus = when (cls) {
            is PlanClass.Training -> cls.stimulus
            is PlanClass.TimeTrial -> cls.stimulus
            PlanClass.Never, is PlanClass.LongRace -> return null
        }
        val work = workout.blocks.filter { it.kind == BlockKind.INTERVAL || it.kind == BlockKind.FREE || it.kind == BlockKind.TEST }
        val workSec = work.sumOf { PlanLoad.seconds(it, ftpW) }
        val trial = cls is PlanClass.TimeTrial
        return PlanWorkout(
            id = workout.id,
            stimulus = stimulus,
            difficulty = (cls as? PlanClass.Training)?.difficulty ?: 1,
            durationSec = workout.blocks.sumOf { PlanLoad.seconds(it, ftpW) },
            load = PlanLoad.of(workout, ftpW),
            intensity = work.sumOf { PlanLoad.intensity(it) * PlanLoad.seconds(it, ftpW) } / workSec,
            hiit = workout.category.name == "HIIT",
            distance = workout.isDistanceBased,
            timeTrial = trial,
            workSec = workSec,
            minLevel = (cls as? PlanClass.Training)?.minLevel ?: Level.HARDLY,
            trialDistanceM = if (trial) work.sumOf { it.distanceM ?: 0 }.takeIf { it > 0 } else null,
        )
    }
}
