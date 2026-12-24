package nl.ergobuddy.core.profile

import nl.ergobuddy.core.workout.HeartRateZones

/** Maximum heart rate in use: the user's own value or the estimate 220 - age ([estimated] = true). */
data class EffectiveMaxHr(val value: Int, val estimated: Boolean)

/** Age in whole years in [currentYear] (by calendar year; the app only knows the birth year). */
fun ageInYears(birthYear: Int, currentYear: Int): Int = (currentYear - birthYear).coerceAtLeast(0)

/** The estimate 220 - age used when no maximum heart rate is known. */
fun estimatedMaxHr(birthYear: Int, currentYear: Int): Int = 220 - ageInYears(birthYear, currentYear)

fun UserProfile.effectiveMaxHr(currentYear: Int): EffectiveMaxHr =
    maxHr?.let { EffectiveMaxHr(it, estimated = false) } ?: EffectiveMaxHr(estimatedMaxHr(birthYear, currentYear), estimated = true)

/**
 * The FTP to use: the profile's own value, else the estimate from sex and weight ([FtpEstimator]).
 * A user who has not tested gets a working number immediately, flagged as estimated.
 */
fun UserProfile.effectiveFtp(): EffectiveFtp =
    ftpW?.let { EffectiveFtp(it, estimated = false) } ?: EffectiveFtp(FtpEstimator.estimate(sex, weightKg), estimated = true)

/** Power zones of this profile (custom bounds if set). */
fun UserProfile.powerZones(): PowerZones = PowerZones(effectiveFtp().value, powerZoneBoundsPct ?: PowerZones.DEFAULT_PERCENTS)

/**
 * Heart rate zones of this profile: custom bounds first, else Karvonen when chosen and a resting heart rate is known, else percent of max.
 * Karvonen without a resting heart rate quietly falls back to percent of max.
 */
fun UserProfile.heartRateZones(currentYear: Int): HeartRateZones {
    val max = effectiveMaxHr(currentYear).value
    hrZoneBounds?.let { return HeartRateZones.fromLowerBounds(max, it) }
    val rest = restHr
    return if (hrZoneMethod == HrZoneMethod.KARVONEN && rest != null) HeartRateZones(max, restHr = rest) else HeartRateZones(max)
}

/** Watts per kilogram at the effective FTP. */
fun UserProfile.ftpWattsPerKg(): Double = effectiveFtp().value / weightKg

/** Which method the heart rate zones of a profile really come from (shown on the zones page). */
enum class ActiveHrMethod { OWN_BOUNDS, KARVONEN, PERCENT_MAX }

/** Own bounds always win; Karvonen when chosen (the default) and a resting heart rate is known; else percent of max. */
fun UserProfile.activeHrMethod(): ActiveHrMethod = when {
    hrZoneBounds != null -> ActiveHrMethod.OWN_BOUNDS
    hrZoneMethod == HrZoneMethod.KARVONEN && restHr != null -> ActiveHrMethod.KARVONEN
    else -> ActiveHrMethod.PERCENT_MAX
}
