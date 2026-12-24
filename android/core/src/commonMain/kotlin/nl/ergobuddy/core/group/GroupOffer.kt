package nl.ergobuddy.core.group

import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.WorkoutTemplate
import nl.ergobuddy.core.workout.library.resolve

/**
 * A library workout as it is offered for a group: what the list, the detail page and the lobby show, all of it without warm-up and cool-down.
 *
 * @property blocks the group version for the starter's targets (the block profile); empty when nothing is left
 * @property shape what the group shares ([GroupWorkout]); its refusal says why the workout cannot be done together
 */
data class GroupOffer(val template: WorkoutTemplate, val blocks: List<Block>, val shape: GroupWorkout) {
    val refusal: GroupRefusal? get() = shape.refusal

    /** Time in the group. For a refused workout with distance blocks only an estimate. */
    val totalSec: Int get() = blocks.sumOf { it.durationSec }
}

/** The library for a group. */
object GroupLibrary {
    /** [context] holds the starter's FTP and heart rate zones. */
    fun offer(template: WorkoutTemplate, context: ResolveContext): GroupOffer {
        val solo = template.resolve(context)
        return GroupOffer(template, solo.groupVersion()?.blocks.orEmpty(), GroupWorkout.of(solo, template.openEnded))
    }

    /** What the list shows: only what can be done together, filtered on the time **in the group**. */
    fun offers(context: ResolveContext, filter: DurationFilter = DurationFilter.ALL): List<GroupOffer> =
        WorkoutLibrary.all.map { offer(it, context) }.filter { it.refusal == null && filter.accepts(it.totalSec) }
}
