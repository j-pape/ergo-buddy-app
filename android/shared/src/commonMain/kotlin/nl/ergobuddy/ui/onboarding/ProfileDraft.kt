package nl.ergobuddy.ui.onboarding

import nl.ergobuddy.core.profile.FtpEstimator
import nl.ergobuddy.core.profile.ProfileInput
import nl.ergobuddy.core.profile.ProfileLimits
import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.estimatedMaxHr
import nl.ergobuddy.core.workout.HeartRateZones

/** The text fields of the onboarding, kept as text until they are validated (so half-typed numbers are fine). */
data class ProfileDraft(
    val name: String = "",
    val birthYear: String = "",
    val sex: Sex? = null,
    val weightKg: String = "",
    val maxHr: String = "",
    val restHr: String = "",
    /** true = the user knows the FTP and types it; false = "Nog niet", which is where a new user starts (the estimate is used until a test). */
    val ftpKnown: Boolean = false,
    val ftp: String = "",
) {
    private fun String.num(): Double? = ProfileInput.decimal(this)
    private fun String.int(): Int? = ProfileInput.int(this)

    fun birthYearValue(): Int? = birthYear.int()
    fun weightValue(): Double? = weightKg.num()

    fun aboutErrors(currentYear: Int): Set<DraftField> = buildSet {
        // the name is optional: without one the app greets without a name (a group asks for a nickname when it needs one)
        if (ProfileInput.birthYear(birthYear, currentYear) == null) add(DraftField.BIRTH_YEAR)
        if (ProfileInput.weightKg(weightKg) == null) add(DraftField.WEIGHT)
    }

    fun heartErrors(): Set<DraftField> = buildSet {
        if (maxHr.isNotBlank() && ProfileInput.maxHr(maxHr) == null) add(DraftField.MAX_HR)
        if (restHr.isNotBlank() && restHr.int()?.let { it in ProfileLimits.REST_HR } != true) add(DraftField.REST_HR)
        val max = maxHr.int()
        val rest = restHr.int()
        if (max != null && rest != null && rest >= max) add(DraftField.REST_HR)
    }

    fun powerErrors(): Set<DraftField> = buildSet {
        if (ftpKnown && ProfileInput.ftpW(ftp) == null) add(DraftField.FTP)
    }

    /** What has been typed for [field]; empty = the field is missing rather than wrong. */
    fun typed(field: DraftField): String = when (field) {
        DraftField.NAME -> name
        DraftField.BIRTH_YEAR -> birthYear
        DraftField.WEIGHT -> weightKg
        DraftField.MAX_HR -> maxHr
        DraftField.REST_HR -> restHr
        DraftField.FTP -> ftp
    }.trim()

    /** Typed maximum heart rate, else the estimate 220 - age (null while the birth year is not valid). */
    fun effectiveMaxHr(currentYear: Int): Int? = ProfileInput.maxHr(maxHr) ?: birthYearValue()?.let { estimatedMaxHr(it, currentYear) }

    fun maxHrIsEstimate(): Boolean = ProfileInput.maxHr(maxHr) == null

    /** Zones for the live thermometer, or null while there is no usable maximum. */
    fun hrZones(currentYear: Int): HeartRateZones? = effectiveMaxHr(currentYear)?.takeIf { it in ProfileLimits.MAX_HR }?.let { HeartRateZones(it) }

    /** The FTP used for the zone preview: typed, else the estimate from sex and weight. */
    fun previewFtp(): Int? = ProfileInput.ftpW(ftp)?.takeIf { ftpKnown } ?: weightValue()?.let { FtpEstimator.estimate(sex, it) }

    fun toProfile(currentYear: Int, nowMs: Long): UserProfile = UserProfile(
        name = name.trim(),
        birthYear = birthYearValue() ?: currentYear - 40,
        sex = sex,
        weightKg = weightValue() ?: 75.0,
        heightCm = null,
        maxHr = ProfileInput.maxHr(maxHr),
        restHr = restHr.int()?.takeIf { it in ProfileLimits.REST_HR },
        ftpW = if (ftpKnown) ProfileInput.ftpW(ftp) else null,
        ftpTestedAt = null,
        hrZoneMethod = HrZoneMethod.KARVONEN, // the default; it works once a resting heart rate is known
        createdAt = nowMs,
        onboardingDone = true,
    )

    enum class DraftField { NAME, BIRTH_YEAR, WEIGHT, MAX_HR, REST_HR, FTP }
}
