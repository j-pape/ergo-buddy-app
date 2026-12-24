package nl.ergobuddy.core.profile

import nl.ergobuddy.core.workout.HeartRateZones
import kotlin.test.Test
import kotlin.test.assertEquals

class HrMethodTest {
    private val base = UserProfile(name = "S", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 172, maxHr = 185)

    @Test
    fun karvonenIsTheDefaultMethodOfNewProfiles() {
        assertEquals(HrZoneMethod.KARVONEN, base.hrZoneMethod)
    }

    @Test
    fun karvonenAppliesOnceTheRestingHeartRateIsKnown() {
        assertEquals(ActiveHrMethod.PERCENT_MAX, base.activeHrMethod(), "no resting heart rate yet: percent of max")
        val withRest = base.copy(restHr = 52)
        assertEquals(ActiveHrMethod.KARVONEN, withRest.activeHrMethod())
        assertEquals(HeartRateZones(185, restHr = 52).lowerBounds, withRest.heartRateZones(2026).lowerBounds)
        assertEquals(HeartRateZones(185).lowerBounds, base.heartRateZones(2026).lowerBounds)
    }

    @Test
    fun ownBoundsAlwaysWin() {
        val own = base.copy(restHr = 52, hrZoneBounds = listOf(120, 140, 155, 170))
        assertEquals(ActiveHrMethod.OWN_BOUNDS, own.activeHrMethod())
        assertEquals(listOf(120, 140, 155, 170), own.heartRateZones(2026).lowerBounds.takeLast(4))
    }

    @Test
    fun anExistingChoiceOfPercentOfMaxIsKept() {
        val chosen = base.copy(restHr = 52, hrZoneMethod = HrZoneMethod.PERCENT_MAX)
        assertEquals(ActiveHrMethod.PERCENT_MAX, chosen.activeHrMethod())
    }
}
