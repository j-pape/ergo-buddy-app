package nl.ergobuddy.core.profile

/** Optional; only used where a formula needs it (the estimated FTP). Null and [UNKNOWN] are treated the same. */
enum class Sex { VROUW, MAN, ONBEKEND }

/**
 * How heart rate zones are derived: plain percentages of the maximum, or Karvonen (heart rate reserve, needs a resting heart rate).
 * Karvonen is the default (decision G8): it applies as soon as a resting heart rate is known, otherwise percent of max is used quietly.
 */
enum class HrZoneMethod { PERCENT_MAX, KARVONEN }

/**
 * The local profile of the user (one per device, no account). Everything except name, birth year, weight and height is optional.
 *
 * @property ftpW the FTP in watts when known (from a test or typed in); null = not determined yet, the app then uses an estimate ([effectiveFtp])
 * @property ftpTestedAt epoch milliseconds of the test that produced [ftpW]; null when typed in or unknown
 * @property powerZoneBoundsPct custom lower bounds of power zones 2 to 6 as percent of FTP; null = defaults 55/75/90/105/120
 * @property hrZoneBounds custom lower bounds in bpm of heart rate zones 2 to 5; null = derived from [hrZoneMethod]
 */
data class UserProfile(
    val name: String,
    val birthYear: Int,
    val sex: Sex? = null,
    val weightKg: Double,
    /** Not asked at the start; null = not filled in. Used in no calculation and never sent to the website. */
    val heightCm: Int?,
    val maxHr: Int? = null,
    val restHr: Int? = null,
    val ftpW: Int? = null,
    val ftpTestedAt: Long? = null,
    val hrZoneMethod: HrZoneMethod = HrZoneMethod.KARVONEN,
    val powerZoneBoundsPct: List<Int>? = null,
    val hrZoneBounds: List<Int>? = null,
    val createdAt: Long = 0,
    val onboardingDone: Boolean = false,
)
