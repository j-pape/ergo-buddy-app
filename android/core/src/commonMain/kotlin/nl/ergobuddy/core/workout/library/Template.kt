package nl.ergobuddy.core.workout.library

import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.roundToMultiple
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateStandIn
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.TargetMetric
import nl.ergobuddy.core.workout.Workout

/** Filters of the workout library (names shown in the designs). */
enum class WorkoutCategory(val label: String) {
    DUUR("Duur"), DREMPEL("Drempel"), INTERVAL("Interval"), HIIT("HIIT"), SPRINT("Sprint"), AFSTAND("Afstand"), HERSTEL("Herstel"), TEST("Test"),
}

/**
 * A target as the library defines it: relative to the user (FTP or heart rate), or in fixed watts. [resolve] turns it into the absolute [Target]
 * the engine understands, before the workout starts. The engine itself never sees a TargetSpec.
 */
sealed interface TargetSpec {
    /** Power as percent of FTP; watts are rounded to 5 W. */
    data class PowerPctFtp(val minPct: Int, val maxPct: Int) : TargetSpec {
        init {
            require(minPct in 1..maxPct) { "Invalid percent range $minPct..$maxPct" }
        }
    }

    /** A split target derived from percent of FTP (higher percent = faster split); the resulting seconds are whole. */
    data class SplitPctFtp(val minPct: Int, val maxPct: Int) : TargetSpec {
        init {
            require(minPct in 1..maxPct) { "Invalid percent range $minPct..$maxPct" }
        }
    }

    /** Heart rate zones [minZone]..[maxZone] (1..5) of the user's zones: from the lower bound of [minZone] to just below the lower bound of the zone above [maxZone]. */
    data class HeartRateZone(val minZone: Int, val maxZone: Int = minZone) : TargetSpec {
        init {
            require(1 <= minZone && minZone <= maxZone && maxZone <= 5) { "Invalid zone range $minZone..$maxZone" }
        }
    }

    /** Heart rate as percent of the (effective) maximum heart rate. */
    data class HeartRatePctMax(val minPct: Int, val maxPct: Int) : TargetSpec {
        init {
            require(minPct in 1..maxPct) { "Invalid percent range $minPct..$maxPct" }
        }
    }

    /** A stroke rate as the main target, with a margin of [margin] strokes per minute; the power is free. */
    data class StrokeRate(val spm: Int, val margin: Int = 1) : TargetSpec {
        init {
            require(spm > margin && margin >= 0) { "Invalid stroke rate $spm±$margin" }
        }
    }

    /** A fixed split per 500 m in whole seconds, the same for everyone (workouts built on the website). */
    data class Split(val fastestSec: Int, val slowestSec: Int) : TargetSpec {
        init {
            require(fastestSec in 1..slowestSec) { "Invalid split range $fastestSec..$slowestSec" }
        }
    }

    /** A stroke rate range as the main target (workouts built on the website; the library uses [StrokeRate]). */
    data class StrokeRateRange(val minSpm: Int, val maxSpm: Int) : TargetSpec {
        init {
            require(minSpm in 1..maxSpm) { "Invalid stroke rate range $minSpm..$maxSpm" }
        }
    }

    /** Fixed watts, independent of FTP (ramp test). */
    data class PowerWatts(val minW: Int, val maxW: Int) : TargetSpec {
        init {
            require(minW in 0..maxW) { "Invalid power range $minW..$maxW" }
        }
    }
}

/**
 * A block of a library workout; the target is a [TargetSpec] (null = none, e.g. rest or the all-out test block). A block lasts either [durationSec]
 * seconds or [distanceM] metres (then [durationSec] is 0). [estimatePctFtp] is the power (percent of FTP) a distance block without a power target
 * is estimated with. [shortCues] marks a block of a fast interval series.
 */
data class BlockTemplate(
    val name: String,
    val kind: BlockKind,
    val durationSec: Int,
    val target: TargetSpec? = null,
    val spmRange: IntRange? = null,
    val distanceM: Int? = null,
    val estimatePctFtp: Int? = null,
    val shortCues: Boolean = false,
) {
    init {
        if (distanceM == null) require(durationSec > 0) { "Block duration must be positive" }
        else require(durationSec == 0 && distanceM > 0) { "A distance block has a distance and no duration" }
    }
}

/** What a workout is mostly about, for the cards in the library. [OPEN] = no target (all-out test). */
enum class PrimaryTarget { POWER, HEART_RATE, SPLIT, STROKE_RATE, OPEN }

/**
 * A workout of the built-in library. [id] is a stable slug (stored in sessions, never change it); [name] and [description] are canonical (Dutch) content; what is shown goes through `ContentNames`.
 * [openEnded] marks a workout whose length is not fixed (the ramp test: its blocks are a nominal picture; the real test is run by the `RampTestRunner`).
 */
data class WorkoutTemplate(
    val id: String,
    val name: String,
    val category: WorkoutCategory,
    val description: String,
    val blocks: List<BlockTemplate>,
    val openEnded: Boolean = false,
) {
    init {
        require(blocks.isNotEmpty()) { "A workout needs at least one block" }
    }

    /** True when the time depends on the rower's power; then only the resolved workout knows how long it takes (an estimate). */
    val isDistanceBased: Boolean get() = blocks.any { it.distanceM != null }

    /** Sum of the time blocks. The whole duration of a workout without distance blocks. */
    val totalDurationSec: Int get() = blocks.sumOf { it.durationSec }

    /** The type of target of the longest target-carrying work (interval or test) time. */
    val primaryTarget: PrimaryTarget
        get() {
            val work = blocks.filter { it.kind == BlockKind.INTERVAL || it.kind == BlockKind.TEST }
            val byType = work.groupBy { b ->
                when (b.target) {
                    is TargetSpec.PowerPctFtp, is TargetSpec.PowerWatts -> PrimaryTarget.POWER
                    is TargetSpec.SplitPctFtp, is TargetSpec.Split -> PrimaryTarget.SPLIT
                    is TargetSpec.HeartRateZone, is TargetSpec.HeartRatePctMax -> PrimaryTarget.HEART_RATE
                    is TargetSpec.StrokeRate, is TargetSpec.StrokeRateRange -> PrimaryTarget.STROKE_RATE
                    null -> PrimaryTarget.OPEN
                }
            }
            // a distance block weighs with a nominal 4 m/s, only to compare
            return byType.maxByOrNull { (_, bs) -> bs.sumOf { it.distanceM?.div(4) ?: it.durationSec } }?.key ?: PrimaryTarget.OPEN
        }
}

/** What resolving needs about the user: the FTP in use (own or estimated) and the heart rate zones. */
data class ResolveContext(val ftp: EffectiveFtp, val hrZones: HeartRateZones)

private const val WATT_STEP = 5

private fun wattsFromPct(ftp: Int, pct: Int): Int = roundToMultiple(ftp * pct / 100.0, WATT_STEP)

/** Turns a relative target into an absolute one. Watts are rounded to 5 W; a range that collapses is widened by one step so min < max. */
fun TargetSpec.resolve(ctx: ResolveContext): Target = when (this) {
    is TargetSpec.PowerPctFtp -> {
        val lo = wattsFromPct(ctx.ftp.value, minPct)
        val hi = maxOf(wattsFromPct(ctx.ftp.value, maxPct), lo + WATT_STEP)
        Target.Power(lo, hi)
    }
    is TargetSpec.PowerWatts -> Target.Power(minW, maxW)
    is TargetSpec.StrokeRate -> Target.StrokeRate(spm - margin, spm + margin)
    is TargetSpec.StrokeRateRange -> Target.StrokeRate(minSpm, maxSpm)
    is TargetSpec.Split -> Target.Split(fastestSec, slowestSec)
    is TargetSpec.SplitPctFtp -> {
        // more power = faster split: the fastest split belongs to maxPct, the slowest to minPct
        // at least one step of watts: with a very low FTP a low percentage would otherwise round to nothing
        val fastest = Pace.splitSec(maxOf(wattsFromPct(ctx.ftp.value, maxPct), WATT_STEP).toDouble()) ?: error("no split for power")
        val slowest = Pace.splitSec(maxOf(wattsFromPct(ctx.ftp.value, minPct), WATT_STEP).toDouble()) ?: error("no split for power")
        Target.Split(fastest, maxOf(slowest, fastest + 1))
    }
    is TargetSpec.HeartRateZone -> {
        val zones = ctx.hrZones
        val lo = zones.lowerBound(minZone)
        val hi = zones.upperBound(maxZone)?.minus(1) ?: zones.maxHr
        Target.HeartRate(lo, maxOf(hi, lo))
    }
    is TargetSpec.HeartRatePctMax -> {
        val max = ctx.hrZones.maxHr
        Target.HeartRate(roundHalfUpInt(max * minPct / 100.0), roundHalfUpInt(max * maxPct / 100.0))
    }
}

fun BlockTemplate.resolve(ctx: ResolveContext): Block {
    val resolved = target?.resolve(ctx)
    val duration = if (distanceM == null) BlockDuration.Time(durationSec)
    else BlockDuration.Distance(distanceM, estimatePctFtp?.let { roundHalfUpInt(ctx.ftp.value * it / 100.0).coerceAtLeast(1) })
    return Block(name, kind, duration, resolved, spmRange, shortCues, HeartRateStandIn.power(target, ctx.ftp.value))
}

/** The absolute workout for this user, ready for the engine. */
fun WorkoutTemplate.resolve(ctx: ResolveContext): Workout = Workout(name, blocks.map { it.resolve(ctx) })

/** The metric a spec ends up as, without resolving (for the cards). */
val TargetSpec.metric: TargetMetric
    get() = when (this) {
        is TargetSpec.PowerPctFtp, is TargetSpec.PowerWatts -> TargetMetric.POWER
        is TargetSpec.SplitPctFtp, is TargetSpec.Split -> TargetMetric.SPLIT
        is TargetSpec.HeartRateZone, is TargetSpec.HeartRatePctMax -> TargetMetric.HEART_RATE
        is TargetSpec.StrokeRate, is TargetSpec.StrokeRateRange -> TargetMetric.STROKE_RATE
    }
