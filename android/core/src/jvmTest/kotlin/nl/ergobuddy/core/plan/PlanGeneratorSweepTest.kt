package nl.ergobuddy.core.plan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every combination of answers, with the current library and with a much larger one. JVM only: it is the same common code on every target, and
 * a sample of it runs natively (`PlanGeneratorPropertyTest`). Each plan is made once and used for all checks.
 */
class PlanGeneratorSweepTest {

    private fun check(catalog: List<PlanWorkout>): List<TrainingPlan> {
        val byId = catalog.associateBy { it.id }
        val generator = PlanGenerator(catalog)
        val requests = planRequests().toList()
        assertTrue(requests.size > 5000)
        return requests.mapIndexed { i, request ->
            val plan = generator.generate(request)
            checkPlan(plan, byId)
            if (i % 97 == 0) assertEquals(plan, PlanGenerator(catalog).generate(request), "not deterministic: $request")
            plan
        }
    }

    private fun used(plans: List<TrainingPlan>) = plans.flatMap { p -> p.weeks.flatMap { w -> w.workouts } }.map { it.workoutId }.toSet()

    @Test
    fun everyCombinationWithTheLibrary() {
        check(PlanCatalog.standard)
    }

    @Test
    fun everyCombinationWithAMuchLargerLibraryAlsoUsesTheNewWorkouts() {
        val used = used(check(EXTENDED_CATALOG))
        assertTrue(used.any { it.startsWith("x-hiit") })
        assertTrue(used.any { it.startsWith("x-distance") })
        assertTrue("x-endurance-70" in used)
        assertTrue("x-threshold-25" in used)
    }

    /** Apart from what may never be an ordinary workout, the whole library turns up in plans. */
    @Test
    fun theWholeLibraryIsUsed() {
        val generator = PlanGenerator(PlanCatalog.forFtp(180))
        val used = used(planRequests().filterIndexed { i, _ -> i % 3 == 0 }.map(generator::generate).toList())
        val plannable = PlanCatalog.forFtp(180).filter { !it.timeTrial && it.fits(75) }.map { it.id }.toSet()
        println("never planned: ${plannable - used}")
        assertTrue((plannable - used).size <= 3, "never planned: ${plannable - used}")
    }
}
