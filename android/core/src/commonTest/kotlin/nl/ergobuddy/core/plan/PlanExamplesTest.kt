package nl.ergobuddy.core.plan

import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

private val DAY_NAMES = listOf("ma", "di", "wo", "do", "vr", "za", "zo")

private fun date(epochDay: Long): String = civilDateOf(epochDay * 86_400_000L).let { "${it.day}-${it.month}-${it.year}" }

/** The rower of the examples. */
private const val EXAMPLE_FTP_W = 180

/** A plan as readable text (Dutch, to read through). */
fun describePlan(plan: TrainingPlan): String = buildString {
    for (week in plan.weeks) {
        val catalog = PlanCatalog.forFtp(EXAMPLE_FTP_W).associateBy { it.id }
        val minutes = (week.workouts.sumOf { catalog.getValue(it.workoutId).durationSec } / 60.0).roundToInt()
        val kind = when (week.kind) {
            WeekKind.BUILD -> "opbouw"
            WeekKind.LIGHT -> "rustig"
            WeekKind.TAPER -> "afbouw"
        }
        val items = week.workouts.joinToString("; ") { w ->
            (w.weekday?.let { DAY_NAMES[it - 1] + " " } ?: "") + WorkoutLibrary.byId(w.workoutId)!!.name
        }
        appendLine("| ${week.number} | ${date(week.monday)} | $kind | ${week.load} | $minutes | $items |")
    }
}

class PlanExamplesTest {
    private val monday = daysFromCivil(2027, 1, 4)

    @Test
    fun printExamplePlans() {
        fun request(goal: PlanGoal, weeks: Int, per: Int, max: Int, level: Level, days: List<Int>) =
            PlanRequest(goal, weeks, per, max, level, monday, days)
        val examples = listOf(
            "2000 m sneller, 8 weken, 3x, 45 min, 1-2x per week, ma do za" to request(PlanGoal.FASTER_2K, 8, 3, 45, Level.ONCE_OR_TWICE, listOf(1, 4, 6)),
            "Fitter worden, 8 weken, 3x, 45 min, niet of nauwelijks" to request(PlanGoal.FITTER, 8, 3, 45, Level.HARDLY, emptyList()),
            "FTP verhogen, 8 weken, 4x, 60 min, 3x of vaker, ma di do za" to request(PlanGoal.RAISE_FTP, 8, 4, 60, Level.THREE_OR_MORE, listOf(1, 2, 4, 6)),
            "Afvallen en gezondheid, 12 weken, 3x, 30 min, niet of nauwelijks" to request(PlanGoal.WEIGHT_HEALTH, 12, 3, 30, Level.HARDLY, emptyList()),
            "Wedstrijd 2000 m op za 27-2-2027, 3x, 60 min, 1-2x per week, ma wo za" to
                PlanRequest(PlanGoal.RACE, null, 3, 60, Level.ONCE_OR_TWICE, monday, listOf(1, 3, 6), Race(daysFromCivil(2027, 2, 27), 2000)),
            "2000 m sneller, 4 weken, 5x, 75 min, 3x of vaker" to request(PlanGoal.FASTER_2K, 4, 5, 75, Level.THREE_OR_MORE, emptyList()),
            "FTP verhogen, 8 weken, 3x, 30 min, 1-2x per week" to request(PlanGoal.RAISE_FTP, 8, 3, 30, Level.ONCE_OR_TWICE, emptyList()),
        )
        for ((title, request) in examples) {
            val plan = PlanGenerator(PlanCatalog.forFtp(EXAMPLE_FTP_W)).generate(request)
            println("### $title\n")
            println("| Week | Vanaf | Soort | Belasting | Minuten | Trainingen |\n|---|---|---|---|---|---|")
            println(describePlan(plan))
            assertTrue(plan.weeks.isNotEmpty())
        }
        println("CATALOG")
        PlanCatalog.forFtp(EXAMPLE_FTP_W).forEach { println("${it.id} ${it.stimulus} d${it.difficulty} ${it.durationSec / 60} load ${it.load}") }
    }
}
