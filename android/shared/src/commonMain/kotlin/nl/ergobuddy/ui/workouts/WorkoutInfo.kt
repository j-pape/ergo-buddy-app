package nl.ergobuddy.ui.workouts

import nl.ergobuddy.core.present.targetUnit
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.core.present.formatRange
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.present.unit
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutTemplate
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.core.workout.library.resolveContext

/** A library workout resolved for the user: what the cards and the detail screen show. */
data class WorkoutView(
    val template: WorkoutTemplate, val workout: Workout, val ctx: ResolveContext,
    /** Set for a workout built on the website; its [template] then has a placeholder category. */
    val own: OwnInfo? = null,
) {
    val category: WorkoutCategory? get() = if (own == null) template.category else own.category

    /** Total time; an estimate from the user's FTP for distance workouts ([estimated]). */
    val totalSec: Int get() = workout.totalDurationSec
    val estimated: Boolean get() = workout.isDurationEstimated
    val minutes: Int get() = roundHalfUpInt(totalSec / 60.0)

    /** The target text of the first work block, e.g. `140–150 bpm`; null for the open test block. */
    val mainTargetText: String? get() = mainTargetText(PowerDisplay.WATT)

    /** The same in the unit the rower reads power targets in. */
    fun mainTargetText(display: PowerDisplay): String? =
        workout.blocks.firstOrNull { it.kind == BlockKind.INTERVAL && it.target != null }?.target?.let { t ->
            val unit = targetUnit(t, display)
            // a split is not followed by its unit: the card says "split-doel" already, and "/500m" would break at the slash on a narrow card
            formatRange(t, display) + if (display == PowerDisplay.SPLIT && unit == nl.ergobuddy.core.present.MetricUnit.SEC_PER_500) "" else " ${unit.label}"
        }

    /** Average power target (W) over the blocks that have a power target, weighted by duration; null if there are none. */
    val averagePowerTarget: Int?
        get() {
            val power = workout.blocks.filter { it.target is Target.Power && it.kind != BlockKind.WARMUP && it.kind != BlockKind.COOLDOWN }
            if (power.isEmpty()) return null
            val sum = power.sumOf { b -> (b.target as Target.Power).let { (it.minW + it.maxW) / 2.0 * b.durationSec } }
            return (sum / power.sumOf { it.durationSec }).toInt()
        }
}

fun workoutView(template: WorkoutTemplate, profile: UserProfile, currentYear: Int): WorkoutView {
    val ctx = profile.resolveContext(currentYear)
    return WorkoutView(template, template.resolve(ctx), ctx)
}
