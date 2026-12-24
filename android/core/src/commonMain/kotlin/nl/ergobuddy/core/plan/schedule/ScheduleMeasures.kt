package nl.ergobuddy.core.plan.schedule

import nl.ergobuddy.core.plan.PlanClass
import nl.ergobuddy.core.plan.PlanClasses
import nl.ergobuddy.core.plan.PlanLoad
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.BlockTemplate
import nl.ergobuddy.core.workout.library.WorkoutLibrary

/** What the judge and the planner need to know of one workout: its time, its load, the intensity of its work and whether it counts as hard. */
data class WorkoutFigures(val seconds: Int, val load: Int, val intensity: Double, val hard: Boolean)

object ScheduleMeasures {
    /** The figures of [blocks] at [ftpW], as `PlanLoad` computes them; [hard] for a workout that has no class of its own is decided by the intensity. */
    fun of(blocks: List<BlockTemplate>, ftpW: Int, hard: Boolean? = null): WorkoutFigures {
        val seconds = blocks.map { PlanLoad.seconds(it, ftpW) }
        val load = roundHalfUpInt(blocks.indices.sumOf { i -> seconds[i] / 3600.0 * PlanLoad.intensity(blocks[i]).let { it * it } * 100.0 })
        val work = blocks.indices.filter { blocks[it].kind == BlockKind.INTERVAL || blocks[it].kind == BlockKind.FREE || blocks[it].kind == BlockKind.TEST }
        val workSec = work.sumOf { seconds[it] }
        val intensity = if (workSec == 0) 0.0 else work.sumOf { PlanLoad.intensity(blocks[it]) * seconds[it] } / workSec
        return WorkoutFigures(seconds.sum(), load, intensity, hard ?: (intensity >= ScheduleLimits.HARD_FROM_INTENSITY))
    }

    /** A library workout, hard by its class in the planner (an all-out test counts as hard); null for an id the library does not have. */
    fun library(id: String, ftpW: Int = ScheduleLimits.REFERENCE_FTP): WorkoutFigures? {
        val template = WorkoutLibrary.byId(id) ?: return null
        val hard = when (val cls = PlanClasses.byId[id]) {
            is PlanClass.Training -> cls.stimulus.hard
            is PlanClass.TimeTrial -> cls.stimulus.hard
            is PlanClass.LongRace -> cls.stimulus.hard
            PlanClass.Never, null -> true
        }
        return of(template.blocks, ftpW, hard)
    }
}
